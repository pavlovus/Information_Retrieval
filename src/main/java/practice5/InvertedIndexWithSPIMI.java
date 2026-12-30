/*
Проіндексовано ~100GB англомовного Wikipedia dump (24 GB архів.bz2)
Розмір колекції - ~7 млн статей, ~4.3 млрд токенів
Розмір словника - ~5 млн термінів
При побудові через SPIMI створено 191 блок
Час побудови інвертованого індексу - ~11 годин
 */

package practice5;

import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;
import org.apache.lucene.analysis.en.EnglishAnalyzer;
import practice1.Dictionary.Tokenizer;
import practice1.Dictionary.FileUtil;
import practice2.InvertedIndex.DictionaryEntry;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.*;
import java.util.*;

public class InvertedIndexWithSPIMI {
    private final Map<String, DictionaryEntry> dictionary;
    private final File blockDirectory;
    private final File listFile;
    private final File docTitlesFile;
    private static final long BLOCK_SIZE_LIMIT = 256L * 1024 * 1024; // 256 MB
    private long currentBlockSize = 0;
    private int blockCounter = 0;

    public InvertedIndexWithSPIMI(File startFile, File listFile, File blockDirectory, File docTitlesFile) {
        dictionary = new TreeMap<>();
        this.listFile = listFile;
        this.blockDirectory = blockDirectory;
        this.docTitlesFile = docTitlesFile;
        File[] files = FileUtil.getAll(startFile).toArray(new File[0]);
        buildIndex(files);
    }

    private void buildIndex(File[] files) {
        int docId = 0;
        Map<String, List<Integer>> blockDictionary = new HashMap<>();

        try(DataOutputStream docTitlesOut = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(docTitlesFile)))) {
            for (File file : files) {
                try(InputStream in = extractFromBzip2(file)){

                    docId = parseXMLAndProcess(in, docId, blockDictionary,  docTitlesOut);

                } catch (IOException e) { System.err.println("Error extracting file " + file.getName()); }
                catch (XMLStreamException e) { System.err.println("Error parsing file " + file.getName()); }
            }

            if (!blockDictionary.isEmpty()) flushBlock(blockDictionary);
            try {
                mergeBlocks(blockDirectory, listFile);
            } catch (IOException e) { System.err.println("Error merging blocks");}
        } catch (IOException e) { System.err.println("Error building index"); }
    }

    private InputStream extractFromBzip2(File file) throws IOException {
        return new BZip2CompressorInputStream(new BufferedInputStream(new FileInputStream(file)));
    }

    private int parseXMLAndProcess(InputStream inputStream, int startingDocId,
                                   Map<String, List<Integer>> blockDictionary, DataOutputStream docTitlesOut)
            throws XMLStreamException, IOException {
        System.setProperty("jdk.xml.maxGeneralEntitySizeLimit", "0");
        System.setProperty("jdk.xml.totalEntitySizeLimit", "0");

        XMLInputFactory factory = XMLInputFactory.newInstance();
        XMLStreamReader reader = factory.createXMLStreamReader(inputStream);
        Tokenizer tokenizer = new Tokenizer(new EnglishAnalyzer());

        int docId = startingDocId;
        String currentTitle = null;

        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                String name = reader.getLocalName();
                if ("title".equals(name)) currentTitle = reader.getElementText();
                else if ("text".equals(name)) {
                    docId++;
                    if (currentTitle != null) {
                        docTitlesOut.writeInt(docId);
                        docTitlesOut.writeUTF(currentTitle);
                    }

                    Reader xmlTextReader = new XMLTextReader(reader);

                    Set<String> tokens = tokenizer.tokenizeUnique(xmlTextReader);
                    spimiInvert(tokens, blockDictionary, docId);

                    currentTitle = null;
                }
            }
        }

        reader.close();
        return docId;
    }

    private void spimiInvert(Set<String> tokens, Map<String, List<Integer>> blockDictionary, int docId) {
        for (String token : tokens) {
            System.out.println(token);
            blockDictionary.computeIfAbsent(token, k -> new ArrayList<>()).add(docId);
            currentBlockSize += token.length() * 2L;
            currentBlockSize += 4;

            if (currentBlockSize >= BLOCK_SIZE_LIMIT) flushBlock(blockDictionary);
        }
    }

    private void flushBlock(Map<String, List<Integer>> blockDictionary) {
        List<String> terms = new ArrayList<>(blockDictionary.keySet());
        Collections.sort(terms);

        try(DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(getNewBlockFile())))){
            for (String term : terms) {
                out.writeUTF(term);
                out.writeInt(blockDictionary.get(term).size());
                for (Integer docId : blockDictionary.get(term)) out.writeInt(docId);
            }
        } catch (IOException e) { System.err.println("Error writing block to file "); }

        blockDictionary.clear();
        currentBlockSize = 0;
    }

    private File getNewBlockFile() {
        blockCounter++;
        return new File(blockDirectory, "block_" + blockCounter + ".bin");
    }

    private void mergeBlocks(File blockDirectory, File listFile) throws IOException {
        File[] blockFiles = blockDirectory.listFiles(f -> f.isFile() && f.getName().endsWith(".bin"));
        if (blockFiles == null || blockFiles.length == 0) throw new IllegalStateException("No block files to merge.");
        PriorityQueue<TermToBlock> queue = new PriorityQueue<>(blockFiles.length);
        DataInputStream[] ins = new DataInputStream[blockFiles.length];

        for (int i = 0; i < blockFiles.length; i++) {
            ins[i] = new DataInputStream(new BufferedInputStream(new FileInputStream(blockFiles[i])));

            try {
                String term = ins[i].readUTF();
                int df = ins[i].readInt();
                queue.add(new TermToBlock(term, i, df));
            } catch (EOFException ignored) {}
        }

        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(listFile)))) {
            long offset = 0;

            while (!queue.isEmpty()) {
                TermToBlock current = queue.poll();
                String currentTerm = current.getTerm();
                int blockId = current.getBlockId();
                int totalDf = current.getTermFrequency();
                dictionary.put(currentTerm, new DictionaryEntry(offset, 0));

                for (int i = 0; i < current.getTermFrequency(); i++) {
                    out.writeInt(ins[blockId].readInt());
                    offset += Integer.BYTES;
                }

                try {
                    String nextTerm = ins[blockId].readUTF();
                    int nextDf = ins[blockId].readInt();
                    queue.add(new TermToBlock(nextTerm, blockId, nextDf));
                } catch (EOFException ignored) {}

                while (!queue.isEmpty() && queue.peek().getTerm().equals(currentTerm)) {
                    TermToBlock duplicate = queue.poll();
                    assert duplicate != null;
                    int dupBlockId = duplicate.getBlockId();
                    totalDf += duplicate.getTermFrequency();

                    for (int i = 0; i < duplicate.getTermFrequency(); i++) {
                        out.writeInt(ins[dupBlockId].readInt());
                        offset += Integer.BYTES;
                    }

                    try {
                        String nextTerm = ins[dupBlockId].readUTF();
                        int nextDf = ins[dupBlockId].readInt();
                        queue.add(new TermToBlock(nextTerm, dupBlockId, nextDf));
                    } catch (EOFException ignored) {}
                }

                dictionary.get(currentTerm).documentFrequency = totalDf;
            }
        }

        for (DataInputStream in : ins) if (in != null) in.close();
    }

    public List<Integer> getPostings(String term) {
        DictionaryEntry entry = dictionary.get(term);
        if (entry == null) return Collections.emptyList();

        List<Integer> postings = new ArrayList<>(entry.documentFrequency);

        try (RandomAccessFile raf = new RandomAccessFile(listFile, "r")) {
            raf.seek(entry.offset);

            for (int i = 0; i < entry.documentFrequency; i++) postings.add(raf.readInt());
        } catch (IOException e) { System.err.println("Error reading postings for term " + term); }

        return postings;
    }

    public static class XMLTextReader extends Reader {
        private final XMLStreamReader reader;
        private char[] chunk = new char[0];
        private int chunkPosition = 0;
        private int chunkEnd = 0;
        private boolean finished = false;

        public XMLTextReader(XMLStreamReader reader) { this.reader = reader; }

        @Override
        public int read(char[] charBuf, int off, int len) throws IOException {
            if (len == 0) return 0;
            if (chunkPosition == chunkEnd && !nextChunk()) return -1;

            int toCopy = Math.min(len, chunkEnd - chunkPosition);
            System.arraycopy(chunk, chunkPosition, charBuf, off, toCopy);
            chunkPosition += toCopy;
            return toCopy;
        }

        private boolean nextChunk() throws IOException {
            try {
                while (!finished && reader.hasNext()) {
                    int event = reader.next();
                    if (reader.isCharacters() && reader.getTextLength() > 0) {
                        chunk = reader.getTextCharacters();
                        chunkPosition = reader.getTextStart();
                        chunkEnd = chunkPosition + reader.getTextLength();
                        return true;
                    }

                    if (event == XMLStreamConstants.END_ELEMENT && "text".equals(reader.getLocalName())) finished = true;
                }
            } catch (XMLStreamException e) { throw new IOException("Error reading XML text", e); }

            return false;
        }

        @Override
        public void close() {}
    }

    public static class TermToBlock implements Comparable<TermToBlock> {
        private final String term;
        private final int blockId;
        private final int termFrequency;

        public TermToBlock(String term, int blockId, int termFrequency) {
            this.term = term;
            this.blockId = blockId;
            this.termFrequency = termFrequency;
        }

        @Override
        public int compareTo(TermToBlock o) {
            if(this.term.compareTo(o.term)<0) return -1;
            else if(this.term.compareTo(o.term)>0) return 1;
            else return Integer.compare(this.blockId, o.blockId);
        }

        public String getTerm() { return term; }
        public int getBlockId() { return blockId; }
        public int getTermFrequency() { return termFrequency; }
    }
}
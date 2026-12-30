/*
Проіндексовано ~100GB англомовного Wikipedia dump (24 GB архів.bz2)
Розмір колекції - ~7 млн статей, ~4.3 млрд токенів
Розмір словника - ~5 млн термінів
При побудові через SPIMI створено 191 блок
Час побудови інвертованого індексу - ~11 годин
 */

package io.github.pavlovus.ir.index;

import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;

import io.github.pavlovus.ir.text.DocumentCollection;
import io.github.pavlovus.ir.text.Tokenizer;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.*;
import java.nio.file.Files;
import java.util.*;

public class InvertedIndexWithSPIMI {
    private final Map<String, DictionaryEntry> dictionary;
    private final File blockDirectory;
    private final File listFile;
    private final File docTitlesFile;
    public static final long DEFAULT_BLOCK_SIZE = 256L * 1024 * 1024; // 256 MB
    private long currentBlockSize = 0;
    private final List<File> blocks = new ArrayList<>();
    private final long blockSizeLimit;

    public InvertedIndexWithSPIMI(File startFile, File listFile, File blockDirectory, File docTitlesFile) throws IOException {
        this(startFile, listFile, blockDirectory, docTitlesFile, DEFAULT_BLOCK_SIZE);
    }

    public InvertedIndexWithSPIMI(File startFile, File listFile, File blockDirectory, File docTitlesFile,
               long blockSizeLimit) throws IOException {
        this.blockSizeLimit = blockSizeLimit;
        dictionary = new TreeMap<>();
        this.listFile = listFile;
        this.blockDirectory = blockDirectory;
        this.docTitlesFile = docTitlesFile;
        File[] files = DocumentCollection.listFiles(startFile.toPath()).stream().map(java.nio.file.Path::toFile).toArray(File[]::new);
        buildIndex(files);
    }

    private void buildIndex(File[] files) throws IOException {
        int docId = 0;
        Map<String, List<Integer>> blockDictionary = new HashMap<>();

        try(DataOutputStream docTitlesOut = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(docTitlesFile)))) {
            for (File file : files) {
                try(InputStream in = extractFromBzip2(file)){

                    docId = parseXMLAndProcess(in, docId, blockDictionary,  docTitlesOut);

                } catch (XMLStreamException e) { throw new IOException("Error parsing file " + file.getName(), e); }
            }

            if (!blockDictionary.isEmpty()) flushBlock(blockDictionary);
            mergeBlocks(listFile);
        }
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
        Tokenizer tokenizer = Tokenizer.english();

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

                    Set<String> tokens = new HashSet<>();
                    tokenizer.forEach(xmlTextReader, (term, position) -> tokens.add(term));
                    spimiInvert(tokens, blockDictionary, docId);

                    currentTitle = null;
                }
            }
        }

        reader.close();
        return docId;
    }

    private void spimiInvert(Set<String> tokens, Map<String, List<Integer>> blockDictionary, int docId) throws IOException {
        for (String token : tokens) {
            blockDictionary.computeIfAbsent(token, k -> new ArrayList<>()).add(docId);
            currentBlockSize += token.length() * 2L;
            currentBlockSize += 4;

            if (currentBlockSize >= blockSizeLimit) flushBlock(blockDictionary);
        }
    }

    private void flushBlock(Map<String, List<Integer>> blockDictionary) throws IOException {
        List<String> terms = new ArrayList<>(blockDictionary.keySet());
        Collections.sort(terms);

        try(DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(getNewBlockFile())))){
            for (String term : terms) {
                out.writeUTF(term);
                out.writeInt(blockDictionary.get(term).size());
                for (Integer docId : blockDictionary.get(term)) out.writeInt(docId);
            }
        }

        blockDictionary.clear();
        currentBlockSize = 0;
    }

    private File getNewBlockFile() throws IOException {
        Files.createDirectories(blockDirectory.toPath());
        File block = new File(blockDirectory, "block_" + (blocks.size() + 1) + ".bin");
        blocks.add(block);
        return block;
    }

    private void mergeBlocks(File listFile) throws IOException {
        // Blocks are merged in creation order, which keeps document ids ascending within a term.
        // Only blocks of this run are taken, whatever else the directory contains.
        File[] blockFiles = blocks.toArray(new File[0]);
        PriorityQueue<TermToBlock> queue = new PriorityQueue<>();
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

    public static class DictionaryEntry {
        public long offset;
        public int documentFrequency;
        /** Number of stored postings; exceeds the document frequency when title and body are indexed separately. */
        public int postingsCount;

        public DictionaryEntry(long offset, int documentFrequency) {
            this.offset = offset;
            this.documentFrequency = documentFrequency;
        }
    }
}

/*
Час стискання: 788 мс
Час розтискання: 3 мс
 */
package io.github.pavlovus.ir.compression;

import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;
import io.github.pavlovus.ir.text.DocumentCollection;
import io.github.pavlovus.ir.text.Tokenizer;
import io.github.pavlovus.ir.index.InvertedIndexWithSPIMI.DictionaryEntry;
import io.github.pavlovus.ir.index.InvertedIndexWithSPIMI.TermToBlock;
import io.github.pavlovus.ir.index.InvertedIndexWithSPIMI.XMLTextReader;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.*;
import java.nio.file.Files;
import java.util.*;

public class CompressedInvertedIndex {
    private CompressedDictionary terms;
    private int[] termFrequencies;
    private long[] postingsPointers;

    private final List<Integer> titlesPointers;

    private final File blockDirectory;
    private final File listFile;
    private final File docTitlesFile;
    public static final long DEFAULT_BLOCK_SIZE = 256L * 1024 * 1024; // 256 MB
    private long currentBlockSize;
    private final List<File> blocks = new ArrayList<>();
    private final long blockSizeLimit;

    public CompressedInvertedIndex(File startFile, File listFile, File blockDirectory, File docTitlesFile) throws IOException {
        this(startFile, listFile, blockDirectory, docTitlesFile, DEFAULT_BLOCK_SIZE);
    }

    public CompressedInvertedIndex(File startFile, File listFile, File blockDirectory, File docTitlesFile,
               long blockSizeLimit) throws IOException {
        this.blockSizeLimit = blockSizeLimit;
        this.listFile = listFile;
        this.blockDirectory = blockDirectory;
        this.docTitlesFile = docTitlesFile;
        this.titlesPointers = new ArrayList<>();
        File[] files = DocumentCollection.listFiles(startFile.toPath()).stream().map(java.nio.file.Path::toFile).toArray(File[]::new);
        currentBlockSize = 0;
        compressDictionary(buildIndex(files));
    }

    private void compressDictionary(Map<String, DictionaryEntry> dictionary) {
        terms = CompressedDictionary.of(dictionary.keySet());
        termFrequencies = dictionary.values().stream().mapToInt(entry -> entry.documentFrequency).toArray();
        postingsPointers = dictionary.values().stream().mapToLong(entry -> entry.offset).toArray();
    }

    private List<Integer> getPostings(String term) {
        long start = System.nanoTime();

        int termPointer = terms.indexOf(term);
        if (termPointer < 0) return Collections.emptyList();

        long offset = postingsPointers[termPointer];
        int frequency = termFrequencies[termPointer];
        List<Integer> postings = new ArrayList<>(frequency);

        try (RandomAccessFile raf = new RandomAccessFile(listFile, "r")) {
            raf.seek(offset);

            for (int i = 0; i < frequency; i++) postings.add(readVariableByteAsInt(raf));
        } catch (IOException e) { System.err.println("Error reading postings for term " + term); }

        decodeGaps(postings);

        long end = System.nanoTime();
        System.out.println("Час розтискання: " + (end - start) / 1_000_000 + " мс");

        return postings;
    }

    private void decodeGaps(List<Integer> postings) {
        int sum = 0;

        for (int i = 0; i < postings.size(); i++) {
            int curr = postings.get(i);
            postings.set(i, curr + sum);
            sum += curr;
        }
    }

    private List<String> getTitles (List<Integer> postings) {
        List<String> titles = new ArrayList<>(postings.size());

        try (RandomAccessFile raf = new RandomAccessFile(docTitlesFile, "r")) {
            for (Integer posting : postings) {
                raf.seek(titlesPointers.get(posting - 1));
                titles.add(raf.readUTF());
            }
        } catch (IOException e) { System.err.println("Error reading titles for postings " + postings); }

        return titles;
    }

    protected int readVariableByteAsInt(RandomAccessFile raf) throws IOException {
        int result = 0, shift = 0;

        while (true) {
            int b = raf.read();
            result |= (b & 0x7F) << shift;

            if ((b & 0x80) != 0) return result;
            shift += 7;
        }
    }

    private Map<String, DictionaryEntry> buildIndex(File[] files) throws IOException {
        int docId = 0;
        Map<String, List<Integer>> blockDictionary = new HashMap<>();

        try(DataOutputStream docTitlesOut = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(docTitlesFile)))) {
            for (File file : files) {
                try(InputStream in = extractFromBzip2(file)){

                    docId = parseXMLAndProcess(in, docId, blockDictionary,  docTitlesOut);

                } catch (XMLStreamException e) { throw new IOException("Error parsing file " + file.getName(), e); }
            }

            if (!blockDictionary.isEmpty()) flushBlock(blockDictionary);
            return mergeBlocks(listFile);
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
                        int offset = docTitlesOut.size();
                        titlesPointers.add(offset);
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

    private Map<String, DictionaryEntry> mergeBlocks(File listFile) throws IOException {
        Map<String, DictionaryEntry> dictionary = new TreeMap<>();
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

                int previous = 0;

                for (int i = 0; i < current.getTermFrequency(); i++) {
                    int currentNumber = ins[blockId].readInt();
                    offset += writeIntAsVariableByte(out, currentNumber - previous);
                    previous = currentNumber;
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
                        int currentNumber = ins[dupBlockId].readInt();
                        offset += writeIntAsVariableByte(out, currentNumber - previous);
                        previous = currentNumber;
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

        return dictionary;
    }

    private int writeIntAsVariableByte (DataOutputStream out, int number) throws IOException {
        int countOfBytes = 0;
        while (number > 127) {
            out.writeByte((number & 0x7f));
            countOfBytes++;
            number >>>= 7;
        }

        out.writeByte(number | 0x80);
        countOfBytes++;

        return countOfBytes;
    }

    public List<String> booleanSearch(String query) {
        Tokenizer tokenizer = Tokenizer.english();
        List<Integer> postingsOfResult = search(tokenizer.terms(query));
        return  getTitles(postingsOfResult);
    }

    private List<Integer> search(List<String> tokens) {
        List<List<Integer>> postingLists = tokens.stream().map(this::getPostings)
                .sorted(Comparator.comparingInt(List::size)).toList();

        if (postingLists.isEmpty()) return List.of();

        List<Integer> result = postingLists.get(0);
        for (int i = 1; i < postingLists.size(); i++) {
            Set<Integer> other = new HashSet<>(postingLists.get(i));
            result = result.stream().filter(other::contains).toList();
            if (result.isEmpty()) return List.of();
        }

        return result;
    }
}
/*
Час стискання: 788 мс
Час розтискання: 3 мс
 */
package practice6;

import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;
import org.apache.commons.lang3.StringUtils;
import org.apache.lucene.analysis.en.EnglishAnalyzer;
import practice1.Dictionary;
import practice1.Dictionary.FileUtil;
import practice1.Dictionary.Tokenizer;
import practice2.InvertedIndex.DictionaryEntry;
import practice5.InvertedIndexWithSPIMI.TermToBlock;
import practice5.InvertedIndexWithSPIMI.XMLTextReader;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static practice2.InvertedIndex.and;

public class CompressedInvertedIndex {
    private byte[] terms;
    private int[] termFrequencies;
    private long[] postingsPointers;
    private int[] blocksPointers;

    private final List<Integer> titlesPointers;

    private final File blockDirectory;
    private final File listFile;
    private final File docTitlesFile;
    private static final long BLOCK_SIZE_LIMIT = 256L * 1024 * 1024; // 256 MB
    private long currentBlockSize;
    private int blockCounter;
    private static final byte NUMBER_OF_WORDS_PER_BLOCK = 4;

    public CompressedInvertedIndex(File startFile, File listFile, File blockDirectory, File docTitlesFile) {
        this.listFile = listFile;
        this.blockDirectory = blockDirectory;
        this.docTitlesFile = docTitlesFile;
        this.titlesPointers = new ArrayList<>();
        File[] files = FileUtil.getAll(startFile).toArray(new File[0]);
        currentBlockSize = 0;
        blockCounter = 0;
        compressDictionary(buildIndex(files));
    }

    private void compressDictionary(Map<String, DictionaryEntry> dictionary) {
        long start = System.nanoTime();
        terms = new byte[calculateMaxBufferSize(dictionary)];
        termFrequencies = new int[dictionary.size()];
        postingsPointers = new long[dictionary.size()];
        blocksPointers = new int[(int) Math.ceil((double) dictionary.size() / NUMBER_OF_WORDS_PER_BLOCK)];

        Iterator<Map.Entry<String, DictionaryEntry>> it = dictionary.entrySet().iterator();
        int blockIndex = 0;
        int bytePosition = 0;
        while (it.hasNext()) {
            List<Map.Entry<String, DictionaryEntry>> block = new ArrayList<>(NUMBER_OF_WORDS_PER_BLOCK);

            while (block.size() < NUMBER_OF_WORDS_PER_BLOCK && it.hasNext()) block.add(it.next());

            blocksPointers[blockIndex] = bytePosition;
            bytePosition = processBlock(block, bytePosition, blockIndex++);
        }

        long end = System.nanoTime();
        System.out.println("Час стискання словника: " + (end - start) / 1_000_000 + " мс");
    }

    private int processBlock(List<Map.Entry<String, DictionaryEntry>> block, int bytePosition, int blockIndex) {
        String prefix = StringUtils.getCommonPrefix(block.stream().map(Map.Entry::getKey).toArray(String[]::new));

        byte[] prefixBytes = prefix.getBytes(StandardCharsets.UTF_8);
        terms[bytePosition++] = (byte) prefixBytes.length;
        System.arraycopy(prefixBytes, 0, terms, bytePosition, prefixBytes.length);
        bytePosition += prefixBytes.length;

        for (int i = 0; i < block.size(); i++) {
            Map.Entry<String, DictionaryEntry> entry = block.get(i);
            termFrequencies[blockIndex * NUMBER_OF_WORDS_PER_BLOCK + i] = entry.getValue().documentFrequency;
            postingsPointers[blockIndex * NUMBER_OF_WORDS_PER_BLOCK + i] = entry.getValue().offset;

            byte[] suffixBytes = entry.getKey().substring(prefix.length()).getBytes(StandardCharsets.UTF_8);
            terms[bytePosition++] = (byte) suffixBytes.length;
            System.arraycopy(suffixBytes, 0, terms, bytePosition, suffixBytes.length);
            bytePosition += suffixBytes.length;
        }

        return bytePosition;
    }

    private int calculateMaxBufferSize(Map<String, DictionaryEntry> dictionary) {
        int totalChars = 0;

        for (String term : dictionary.keySet()) totalChars += term.length();

        return totalChars * 2 + dictionary.size() + (int) Math.ceil((double) dictionary.size() / NUMBER_OF_WORDS_PER_BLOCK);
    }

    private List<Integer> getPostings(String term) {
        long start = System.nanoTime();

        int termPointer = binaryTermSearch(term);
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

    private int binaryTermSearch(String term) {
        int lo = 0, hi = blocksPointers.length - 1;
        while (lo < hi) {
            int mid = lo + (hi - lo + 1) / 2;
            if (decodeTerm(blocksPointers[mid], 0).compareTo(term) <= 0) lo = mid;
            else hi = mid - 1;
        }

        for(int i = 0; i < Math.min(NUMBER_OF_WORDS_PER_BLOCK, termFrequencies.length - lo * NUMBER_OF_WORDS_PER_BLOCK); i++)
            if(decodeTerm(blocksPointers[lo], i).equals(term)) return lo * NUMBER_OF_WORDS_PER_BLOCK + i;

        return -1;
    }

    private String decodeTerm(int blocksPointer, int i) {
        if(i >= NUMBER_OF_WORDS_PER_BLOCK) throw new IllegalArgumentException();
        ByteBuffer buf = ByteBuffer.wrap(terms);
        buf.position(blocksPointer);

        byte[] prefixBytes = new byte[buf.get()];
        buf.get(prefixBytes);

        for (int j = 0; j <= i && buf.hasRemaining(); j++){
            byte[] suffixBytes = new byte[buf.get()];
            buf.get(suffixBytes);
            if (j == i) return new String(prefixBytes, StandardCharsets.UTF_8) + new String(suffixBytes, StandardCharsets.UTF_8);
        }

        return "";
    }

    private Map<String, DictionaryEntry> buildIndex(File[] files) {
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
                return mergeBlocks(blockDirectory, listFile);
            } catch (IOException e) { System.err.println("Error merging blocks");}
        } catch (IOException e) { System.err.println("Error building index"); }

        return Map.of();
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
                        int offset = docTitlesOut.size();
                        titlesPointers.add(offset);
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

    private Map<String, DictionaryEntry> mergeBlocks(File blockDirectory, File listFile) throws IOException {
        Map<String, DictionaryEntry> dictionary = new TreeMap<>();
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
        Dictionary.Tokenizer tokenizer = new Tokenizer(new EnglishAnalyzer());
        List<Integer> postingsOfResult = search(tokenizer.tokenize(query));
        return  getTitles(postingsOfResult);
    }

    private List<Integer> search(List<String> tokens) {
        List<List<Integer>> postingLists = tokens.stream().map(this::getPostings)
                .filter(list -> !list.isEmpty()).sorted(Comparator.comparingInt(List::size)).toList();

        if (postingLists.isEmpty()) return List.of();

        List<Integer> result = postingLists.get(0);
        for (int i = 1; i < postingLists.size(); i++) {
            result = and(result, postingLists.get(i));
            if (result.isEmpty()) return List.of();
        }

        return result;
    }
}
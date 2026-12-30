package practice7;

import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;
import org.apache.commons.lang3.StringUtils;
import org.apache.lucene.analysis.en.EnglishAnalyzer;
import practice1.Dictionary;
import practice2.InvertedIndex;
import practice5.InvertedIndexWithSPIMI;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

public class InvertedIndexWithRankedSearch {
    private int totalDocuments;

    private byte[] terms;
    private int[] documentFrequencies;
    private long[] postingsPointers;
    private int[] blocksPointers;

    private final List<Integer> titlesPointers;

    private final File blockDirectory;
    private final File listFile;
    private final File docTitlesFile;
    public static final long DEFAULT_BLOCK_SIZE = 1024L * 1024 * 1024; // 1024 MB
    private long currentBlockSize;
    private final List<File> blocks = new ArrayList<>();
    private final long blockSizeLimit;
    private static final byte NUMBER_OF_WORDS_PER_BLOCK = 4;
    public static final byte ZONE_TITLE = 0b01;
    private static final double TITLE_WEIGHT = 0.7;
    public static final byte ZONE_BODY  = 0b10;
    private static final double BODY_WEIGHT = 0.3;

    public InvertedIndexWithRankedSearch(File startFile, File listFile, File blockDirectory, File docTitlesFile) throws IOException {
        this(startFile, listFile, blockDirectory, docTitlesFile, DEFAULT_BLOCK_SIZE);
    }

    public InvertedIndexWithRankedSearch(File startFile, File listFile, File blockDirectory, File docTitlesFile,
               long blockSizeLimit) throws IOException {
        this.blockSizeLimit = blockSizeLimit;
        this.listFile = listFile;
        this.blockDirectory = blockDirectory;
        this.docTitlesFile = docTitlesFile;
        this.titlesPointers = new ArrayList<>();
        File[] files = Dictionary.FileUtil.getAll(startFile).toArray(new File[0]);
        currentBlockSize = 0;
        compressDictionary(buildIndex(files));
    }

    private void compressDictionary(Map<String, InvertedIndex.DictionaryEntry> dictionary) {
        terms = new byte[calculateMaxBufferSize(dictionary)];
        documentFrequencies = new int[dictionary.size()];
        postingsPointers = new long[dictionary.size()];
        blocksPointers = new int[(int) Math.ceil((double) dictionary.size() / NUMBER_OF_WORDS_PER_BLOCK)];

        Iterator<Map.Entry<String, InvertedIndex.DictionaryEntry>> it = dictionary.entrySet().iterator();
        int blockIndex = 0;
        int bytePosition = 0;
        while (it.hasNext()) {
            List<Map.Entry<String, InvertedIndex.DictionaryEntry>> block = new ArrayList<>(NUMBER_OF_WORDS_PER_BLOCK);

            while (block.size() < NUMBER_OF_WORDS_PER_BLOCK && it.hasNext()) block.add(it.next());

            blocksPointers[blockIndex] = bytePosition;
            bytePosition = processBlock(block, bytePosition, blockIndex++);
        }
    }

    private int processBlock(List<Map.Entry<String, InvertedIndex.DictionaryEntry>> block, int bytePosition,
                             int blockIndex) {
        String prefix = StringUtils.getCommonPrefix(block.stream().map(Map.Entry::getKey).toArray(String[]::new));

        byte[] prefixBytes = prefix.getBytes(StandardCharsets.UTF_8);
        terms[bytePosition++] = (byte) prefixBytes.length;
        System.arraycopy(prefixBytes, 0, terms, bytePosition, prefixBytes.length);
        bytePosition += prefixBytes.length;

        for (int i = 0; i < block.size(); i++) {
            Map.Entry<String, InvertedIndex.DictionaryEntry> entry = block.get(i);
            documentFrequencies[blockIndex * NUMBER_OF_WORDS_PER_BLOCK + i] = entry.getValue().documentFrequency;
            postingsPointers[blockIndex * NUMBER_OF_WORDS_PER_BLOCK + i] = entry.getValue().offset;

            byte[] suffixBytes = entry.getKey().substring(prefix.length()).getBytes(StandardCharsets.UTF_8);
            terms[bytePosition++] = (byte) suffixBytes.length;
            System.arraycopy(suffixBytes, 0, terms, bytePosition, suffixBytes.length);
            bytePosition += suffixBytes.length;
        }

        return bytePosition;
    }

    private int calculateMaxBufferSize(Map<String, InvertedIndex.DictionaryEntry> dictionary) {
        int totalChars = 0;

        for (String term : dictionary.keySet()) totalChars += term.length();

        return totalChars * 2 + dictionary.size() + (int) Math.ceil((double) dictionary.size() / NUMBER_OF_WORDS_PER_BLOCK);
    }

    private Map<DocIdWithZone, Integer> getPostings(String term) {
        int termPointer = binaryTermSearch(term);
        if (termPointer < 0) return Collections.emptyMap();

        long offset = postingsPointers[termPointer];
        int frequency = documentFrequencies[termPointer];
        Map<DocIdWithZone, Integer> postings = new HashMap<>(frequency);

        try (RandomAccessFile raf = new RandomAccessFile(listFile, "r")) {
            raf.seek(offset);
            int previousTitle = 0, previousBody = 0;

            for (int i = 0; i < frequency; i++) {
                byte zone = raf.readByte();
                int gap = readVariableByteAsInt(raf);
                int tf  = readVariableByteAsInt(raf);

                if (zone == ZONE_TITLE){
                    previousTitle += gap;
                    postings.put(new DocIdWithZone(zone, previousTitle), tf);
                }
                else { previousBody  += gap; postings.put(new DocIdWithZone(zone, previousBody),  tf); }
            }
        } catch (IOException e) { System.err.println("Error reading postings for term " + term); }

        return postings;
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

    private String getTitle (int docId) { return getTitles(List.of(docId)).get(0); }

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

        for(int i = 0; i < Math.min(NUMBER_OF_WORDS_PER_BLOCK, documentFrequencies.length - lo * NUMBER_OF_WORDS_PER_BLOCK); i++)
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
            if (j == i)
                return new String(prefixBytes, StandardCharsets.UTF_8) + new String(suffixBytes, StandardCharsets.UTF_8);
        }

        return "";
    }

    private Map<String, InvertedIndex.DictionaryEntry> buildIndex(File[] files) throws IOException {
        int docId = 0;
        Map<String, Map<DocIdWithZone, Integer>> blockDictionary = new HashMap<>();

        try(DataOutputStream docTitlesOut = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(docTitlesFile)))) {
            for (File file : files) {
                try(InputStream in = extractFromBzip2(file)){

                    docId = parseXMLAndProcess(in, docId, blockDictionary,  docTitlesOut);

                } catch (XMLStreamException e) { throw new IOException("Error parsing file " + file.getName(), e); }
            }

            if (!blockDictionary.isEmpty()) flushBlock(blockDictionary);
            Map<String, InvertedIndex.DictionaryEntry> result = mergeBlocks(listFile);
            totalDocuments = docId;
            return result;
        }

    }

    private InputStream extractFromBzip2(File file) throws IOException {
        return new BZip2CompressorInputStream(new BufferedInputStream(new FileInputStream(file)));
    }

    private int parseXMLAndProcess(InputStream inputStream, int startingDocId, Map<String,
            Map<DocIdWithZone, Integer>> blockDictionary, DataOutputStream docTitlesOut) throws XMLStreamException, IOException {
        System.setProperty("jdk.xml.maxGeneralEntitySizeLimit", "0");
        System.setProperty("jdk.xml.totalEntitySizeLimit", "0");

        XMLInputFactory factory = XMLInputFactory.newInstance();
        XMLStreamReader reader = factory.createXMLStreamReader(inputStream);
        Dictionary.Tokenizer tokenizer = new Dictionary.Tokenizer(new EnglishAnalyzer());

        int docId = startingDocId;
        String currentTitle = null;

        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                String name = reader.getLocalName();
                if ("title".equals(name)) {
                    currentTitle = reader.getElementText();
                } else if ("text".equals(name)) {
                    if (currentTitle == null) continue;
                    docId++;
                    int offset = docTitlesOut.size();
                    titlesPointers.add(offset);
                    docTitlesOut.writeUTF(currentTitle);

                    processTokens(tokenizer.tokenize(currentTitle), blockDictionary, docId, ZONE_TITLE);

                    Reader xmlTextReader = new InvertedIndexWithSPIMI.XMLTextReader(reader);

                    processTokens(tokenizer.tokenize(xmlTextReader), blockDictionary, docId, ZONE_BODY);

                    currentTitle = null;
                }
            }
        }

        reader.close();
        return docId;
    }

    private void processTokens(List<String> tokens, Map<String, Map<DocIdWithZone, Integer>> blockDictionary,
                               int docId, byte zone) throws IOException {
        for (String token : tokens) {
            Map<DocIdWithZone, Integer> postingMap = blockDictionary.computeIfAbsent(token, k -> new HashMap<>());
            DocIdWithZone key = new DocIdWithZone(zone, docId);
            postingMap.merge(key, 1, Integer::sum);

            currentBlockSize += token.length() * 2L;
            currentBlockSize += 4;
        }

        // Never flush in the middle of a zone: that would split one posting between two blocks.
        if (currentBlockSize >= blockSizeLimit) flushBlock(blockDictionary);
    }

    private void flushBlock(Map<String, Map<DocIdWithZone, Integer>> blockDictionary) throws IOException {
        List<String> terms = new ArrayList<>(blockDictionary.keySet());
        Collections.sort(terms);

        try(DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(getNewBlockFile())))){
            for (String term : terms) {
                out.writeUTF(term);
                out.writeInt(blockDictionary.get(term).size());
                List<Map.Entry<DocIdWithZone, Integer>> toSort = new ArrayList<>(blockDictionary.get(term).entrySet());
                toSort.sort(Comparator.comparingInt((Map.Entry<DocIdWithZone, Integer> e) -> e.getKey().docId)
                        .thenComparingInt(e -> e.getKey().zone));
                for (Map.Entry<DocIdWithZone, Integer> entry : toSort) {
                    DocIdWithZone key = entry.getKey();
                    out.writeByte(key.zone);
                    out.writeInt(entry.getValue());
                    out.writeInt(key.docId);
                }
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

    private Map<String, InvertedIndex.DictionaryEntry> mergeBlocks(File listFile) throws IOException {
        Map<String, InvertedIndex.DictionaryEntry> dictionary = new TreeMap<>();
        // Blocks are merged in creation order, which keeps document ids ascending within a term.
        // Only blocks of this run are taken, whatever else the directory contains.
        File[] blockFiles = blocks.toArray(new File[0]);
        PriorityQueue<InvertedIndexWithSPIMI.TermToBlock> queue = new PriorityQueue<>();
        DataInputStream[] ins = new DataInputStream[blockFiles.length];

        for (int i = 0; i < blockFiles.length; i++) {
            ins[i] = new DataInputStream(new BufferedInputStream(new FileInputStream(blockFiles[i])));
            try {
                String term = ins[i].readUTF();
                int df = ins[i].readInt();
                queue.add(new InvertedIndexWithSPIMI.TermToBlock(term, i, df));
            } catch (EOFException ignored) {}
        }

        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(listFile)))) {
            long offset = 0;

            while (!queue.isEmpty()) {
                InvertedIndexWithSPIMI.TermToBlock current = queue.poll();
                String currentTerm = current.getTerm();
                int blockId = current.getBlockId();
                int totalDf = current.getTermFrequency();
                dictionary.put(currentTerm, new InvertedIndex.DictionaryEntry(offset, 0));

                List<long[]> allPostings = new ArrayList<>();

                for (int i = 0; i < current.getTermFrequency(); i++) {
                    byte zone = ins[blockId].readByte();
                    int tf = ins[blockId].readInt();
                    int docId = ins[blockId].readInt();
                    allPostings.add(new long[]{zone, docId, tf});
                }

                try {
                    String nextTerm = ins[blockId].readUTF();
                    int nextDf = ins[blockId].readInt();
                    queue.add(new InvertedIndexWithSPIMI.TermToBlock(nextTerm, blockId, nextDf));
                } catch (EOFException ignored) {}

                while (!queue.isEmpty() && queue.peek().getTerm().equals(currentTerm)) {
                    InvertedIndexWithSPIMI.TermToBlock duplicate = queue.poll();
                    int dupBlockId = duplicate.getBlockId();
                    totalDf += duplicate.getTermFrequency();

                    for (int i = 0; i < duplicate.getTermFrequency(); i++) {
                        byte zone = ins[dupBlockId].readByte();
                        int tf = ins[dupBlockId].readInt();
                        int docId = ins[dupBlockId].readInt();
                        allPostings.add(new long[]{zone, docId, tf});
                    }

                    try {
                        String nextTerm = ins[dupBlockId].readUTF();
                        int nextDf = ins[dupBlockId].readInt();
                        queue.add(new InvertedIndexWithSPIMI.TermToBlock(nextTerm, dupBlockId, nextDf));
                    } catch (EOFException ignored) {}
                }

                allPostings.sort(Comparator.comparingLong((long[] a) -> a[1]).thenComparingLong(a -> a[0]));

                int prevTitle = 0, prevBody = 0;
                for (long[] p : allPostings) {
                    byte zone = (byte) p[0];
                    int docId = (int) p[1];
                    int tf = (int) p[2];
                    if (zone == ZONE_TITLE) {
                        offset += writePostingWithZoneAndTf(out, docId - prevTitle, zone, tf);
                        prevTitle = docId;
                    } else {
                        offset += writePostingWithZoneAndTf(out, docId - prevBody, zone, tf);
                        prevBody = docId;
                    }
                }

                dictionary.get(currentTerm).documentFrequency = totalDf;
            }
        }

        for (DataInputStream in : ins) if (in != null) in.close();

        return dictionary;
    }

    private int writePostingWithZoneAndTf(DataOutputStream out, int gap, byte zone, int tf) throws IOException {
        out.writeByte(zone);
        return 1 + writeIntAsVariableByte(out, gap) + writeIntAsVariableByte(out, tf);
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

    public List<StringWithScore> rankedSearch(String query) {
        Dictionary.Tokenizer tokenizer = new Dictionary.Tokenizer(new EnglishAnalyzer());
        List<Map.Entry<Integer, Double>> scoredPostings = search(tokenizer.tokenize(query));
        List<StringWithScore> result = new ArrayList<>(scoredPostings.size());

        for( Map.Entry<Integer, Double> p : scoredPostings )
            result.add(new StringWithScore(getTitle(p.getKey()), p.getValue()));

        return result;
    }

    private List<Map.Entry<Integer, Double>> search(List<String> tokens) {
        Map<Integer, Map<Integer, Integer>> titleMatches = new HashMap<>();
        Map<Integer, Map<Integer, Integer>> bodyMatches  = new HashMap<>();
        int[] termPointers = new int[tokens.size()];

        for (int t = 0; t < tokens.size(); t++){
            termPointers[t] = binaryTermSearch(tokens.get(t));
            Map<DocIdWithZone, Integer> postings = getPostings(tokens.get(t));
            for (DocIdWithZone posting : postings.keySet()) {
                if (posting.zone == ZONE_TITLE) titleMatches.computeIfAbsent(posting.docId, k -> new HashMap<>())
                        .put(t, postings.get(posting));
                else if (posting.zone == ZONE_BODY) bodyMatches.computeIfAbsent(posting.docId, k -> new HashMap<>())
                        .put(t,  postings.get(posting));
            }
        }

        Map<Integer, Double> scores = new HashMap<>();
        int totalTokens = tokens.size();

        Set<Integer> allDocs = new HashSet<>();
        allDocs.addAll(titleMatches.keySet());
        allDocs.addAll(bodyMatches.keySet());

        for (int docId : allDocs) {
            double score = 0.0;
            Map<Integer, Integer> titleHits = titleMatches.getOrDefault(docId, Map.of());
            Map<Integer, Integer> bodyHits  = bodyMatches.getOrDefault(docId, Map.of());

            if (titleHits.size() == totalTokens)
                for (int t = 0; t < totalTokens; t++) {
                    double idf = Math.log((totalDocuments + 1.0) / documentFrequencies[termPointers[t]]);
                    score += titleHits.get(t) * idf * TITLE_WEIGHT;
                }

            if (bodyHits.size() == totalTokens)
                for (int t = 0; t < totalTokens; t++) {
                    double idf = Math.log((totalDocuments + 1.0) / documentFrequencies[termPointers[t]]);
                    score += bodyHits.get(t) * idf * BODY_WEIGHT;
                }

            if (score > 0) scores.put(docId, score);
        }

        return scores.entrySet().stream().sorted(Map.Entry.<Integer, Double>comparingByValue().reversed())
                .limit(10).toList();
    }

    public static class DocIdWithZone {
        public final int docId;
        public final byte zone;

        public DocIdWithZone(byte zone, int docId) {
            this.docId = docId;
            this.zone = zone;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof DocIdWithZone other)) return false;
            return docId == other.docId && zone == other.zone;
        }

        @Override
        public int hashCode() { return Objects.hash(docId, zone); }
    }

    public static class StringWithScore {
        public final String string;
        public final double score;

        public StringWithScore(String string, double score) {
            this.string = string;
            this.score = score;
        }

        @Override
        public String toString() { return "[ Title: " + string + ", Score: " + score + " ]\n"; }
    }
}
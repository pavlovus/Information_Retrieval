package io.github.pavlovus.ir.ranking.pruning;

import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;
import io.github.pavlovus.ir.text.DocumentCollection;
import io.github.pavlovus.ir.text.Tokenizer;
import io.github.pavlovus.ir.index.InvertedIndexWithSPIMI.DictionaryEntry;
import io.github.pavlovus.ir.index.InvertedIndexWithSPIMI;
import io.github.pavlovus.ir.compression.CompressedDictionary;
import io.github.pavlovus.ir.ranking.InvertedIndexWithRankedSearch.DocIdWithZone;
import io.github.pavlovus.ir.ranking.InvertedIndexWithRankedSearch.StringWithScore;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.*;
import java.nio.file.Files;
import java.util.*;

public class InvertedIndexWithClusterPruning {
    private int totalDocuments;

    private CompressedDictionary terms;
    private int[] documentFrequencies;
    private int[] postingsCounts;
    private long[] postingsPointers;

    int[] documentLeaders;
    Map<Integer, SparseVector> leaderVectors;

    private final List<Integer> titlesPointers;

    private final File blockDirectory;
    private final File listFile;
    private final File docTitlesFile;
    public static final long DEFAULT_BLOCK_SIZE = 1024L * 1024 * 1024; // 1024 MB
    private static final long LEADER_SEED = 42; // the same collection always gives the same clusters
    private long currentBlockSize;
    private final List<File> blocks = new ArrayList<>();
    private final long blockSizeLimit;
    public static final byte ZONE_TITLE = 0b01;
    public static final byte ZONE_BODY  = 0b10;

    public InvertedIndexWithClusterPruning(File startFile, File listFile, File blockDirectory, File docTitlesFile) throws IOException {
        this(startFile, listFile, blockDirectory, docTitlesFile, DEFAULT_BLOCK_SIZE);
    }

    public InvertedIndexWithClusterPruning(File startFile, File listFile, File blockDirectory, File docTitlesFile,
               long blockSizeLimit) throws IOException {
        this.blockSizeLimit = blockSizeLimit;
        this.listFile = listFile;
        this.blockDirectory = blockDirectory;
        this.docTitlesFile = docTitlesFile;
        this.titlesPointers = new ArrayList<>();
        File[] files = DocumentCollection.listFiles(startFile.toPath()).stream().map(java.nio.file.Path::toFile).toArray(File[]::new);
        currentBlockSize = 0;
        compressDictionary(buildIndex(files));

        documentLeaders = new int[totalDocuments];
        int[] leaders = selectLeaders(totalDocuments);
        leaderVectors = buildLeaderVectors(leaders);
        clusterizeVectors(leaderVectors, leaders);
    }

    private void compressDictionary(Map<String, DictionaryEntry> dictionary) {
        terms = CompressedDictionary.of(dictionary.keySet());
        documentFrequencies = dictionary.values().stream().mapToInt(entry -> entry.documentFrequency).toArray();
        postingsCounts = dictionary.values().stream().mapToInt(entry -> entry.postingsCount).toArray();
        postingsPointers = dictionary.values().stream().mapToLong(entry -> entry.offset).toArray();
    }

    private Map<DocIdWithZone, Integer> getPostings(int termIdx) {
        long offset = postingsPointers[termIdx];
        int frequency = postingsCounts[termIdx];
        Map<DocIdWithZone, Integer> postings = new HashMap<>(frequency);

        try (RandomAccessFile raf = new RandomAccessFile(listFile, "r")) {
            raf.seek(offset);
            int previousTitle = 0, previousBody = 0;

            for (int i = 0; i < frequency; i++) {
                byte zone = raf.readByte();
                int gap = readVariableByteAsInt(raf);
                int tf  = readVariableByteAsInt(raf);

                if (zone == ZONE_TITLE) {
                    previousTitle += gap;
                    postings.put(new DocIdWithZone(zone, previousTitle), tf);
                } else {
                    previousBody += gap;
                    postings.put(new DocIdWithZone(zone, previousBody), tf);
                }
            }
        } catch (IOException e) { System.err.println("Error reading postings for termIdx " + termIdx); }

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

    private Map<String, DictionaryEntry> buildIndex(File[] files) throws IOException {
        int docId = 0;
        Map<String, Map<DocIdWithZone, Integer>> blockDictionary = new HashMap<>();

        try(DataOutputStream docTitlesOut = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(docTitlesFile)))) {
            for (File file : files) {
                try(InputStream in = extractFromBzip2(file)){

                    docId = parseXMLAndProcess(in, docId, blockDictionary,  docTitlesOut);

                } catch (XMLStreamException e) { throw new IOException("Error parsing file " + file.getName(), e); }
            }

            if (!blockDictionary.isEmpty()) flushBlock(blockDictionary);
            Map<String, DictionaryEntry> result = mergeBlocks(listFile);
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
        Tokenizer tokenizer = Tokenizer.english();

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

                    processTokens(tokenizer.terms(currentTitle), blockDictionary, docId, ZONE_TITLE);

                    Reader xmlTextReader = new InvertedIndexWithSPIMI.XMLTextReader(reader);

                    List<String> bodyTerms = new ArrayList<>();
                    tokenizer.forEach(xmlTextReader, (term, position) -> bodyTerms.add(term));
                    processTokens(bodyTerms, blockDictionary, docId, ZONE_BODY);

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

    private Map<String, DictionaryEntry> mergeBlocks(File listFile) throws IOException {
        Map<String, DictionaryEntry> dictionary = new TreeMap<>();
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
                dictionary.put(currentTerm, new DictionaryEntry(offset, 0));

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
                    assert duplicate != null;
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

                DictionaryEntry entry = dictionary.get(currentTerm);
                entry.postingsCount = totalDf;
                entry.documentFrequency = (int) allPostings.stream().mapToLong(p -> p[1]).distinct().count();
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
        Tokenizer tokenizer = Tokenizer.english();
        List<Map.Entry<Integer, Float>> scoredPostings = search(tokenizer.terms(query));
        List<StringWithScore> result = new ArrayList<>(scoredPostings.size());

        for( Map.Entry<Integer, Float> p : scoredPostings )
            result.add(new StringWithScore(getTitle(p.getKey()), p.getValue()));

        return result;
    }

    private List<Map.Entry<Integer, Float>> search(List<String> tokens) {
        SparseVector queryVector = new SparseVector(tokens);
        int nearestLeader = findTheMostSimilarVector(leaderVectors,
                leaderVectors.keySet().stream().mapToInt(i -> i).toArray(), queryVector);

        if (nearestLeader < 0) return List.of();

        int[] clusterDocIds = getClusterDocIds(nearestLeader);
        Set<Integer> clusterSet = new HashSet<>();
        for (int id : clusterDocIds) clusterSet.add(id);

        Map<Integer, Map<Integer, Float>> weightMaps = new HashMap<>();
        for (int docId : clusterDocIds) weightMaps.put(docId, new TreeMap<>());

        for (int t = 0; t < queryVector.termIndices.length; t++) {
            int termIdx = queryVector.termIndices[t];
            double idf = Math.log((totalDocuments + 1.0) / documentFrequencies[termIdx]);
            Map<DocIdWithZone, Integer> postings = getPostings(termIdx);

            for (Map.Entry<DocIdWithZone, Integer> entry : postings.entrySet()) {
                int docId = entry.getKey().docId;
                if (!clusterSet.contains(docId)) continue;

                float weight = entry.getKey().zone == ZONE_TITLE ? (float)(entry.getValue() * idf * 0.7)
                        : (float)(entry.getValue() * idf * 0.3);
                weightMaps.get(docId).merge(termIdx, weight, Float::sum);
            }
        }

        Map<Integer, Float> scores = new HashMap<>();
        for (int docId : clusterDocIds) {
            SparseVector docVector = new SparseVector(weightMaps.get(docId));
            float score = queryVector.cosineSimilarity(docVector);
            if (score > 0) scores.put(docId, score);
        }

        return scores.entrySet().stream().sorted(Map.Entry.<Integer, Float>comparingByValue().reversed())
                .limit(10).toList();
    }

    private int[] selectLeaders(int totalDocuments) {
        Random random = new Random(LEADER_SEED);
        int numberOfLeaders = (int) Math.sqrt(totalDocuments);
        List<Integer> leaders = new ArrayList<>(numberOfLeaders);

        for (int i = 0; i < numberOfLeaders; i++)
            while (true){
                int randomNumber = random.nextInt(totalDocuments) + 1;
                if (!leaders.contains(randomNumber)) {
                    leaders.add(randomNumber);
                    break;
                }
            }

        return leaders.stream().mapToInt(i -> i).toArray();
    }

    private Map<Integer, SparseVector> buildLeaderVectors(int[] leaders) {
        Set<Integer> leaderSet = new HashSet<>();
        for (int l : leaders) leaderSet.add(l);

        Map<Integer, Map<Integer, Float>> weightMaps = new HashMap<>();
        for (int l : leaders) weightMaps.put(l, new TreeMap<>());

        for (int termIdx = 0; termIdx < documentFrequencies.length; termIdx++) {
            double idf = Math.log((totalDocuments + 1.0) / documentFrequencies[termIdx]);
            Map<DocIdWithZone, Integer> postings = getPostings(termIdx);

            for (Map.Entry<DocIdWithZone, Integer> entry : postings.entrySet()) {
                int docId = entry.getKey().docId;
                if (!leaderSet.contains(docId)) continue;

                float weight;
                if (entry.getKey().zone == ZONE_TITLE) weight = (float)(entry.getValue() * idf * 0.7);
                else weight = (float)(entry.getValue() * idf * 0.3);

                weightMaps.get(docId).merge(termIdx, weight, Float::sum);
            }
        }

        Map<Integer, SparseVector> result = new TreeMap<>();
        for (int l : leaders) result.put(l, new SparseVector(weightMaps.get(l)));
        return result;
    }

    private void clusterizeVectors(Map<Integer, SparseVector> vectors, int[] leaders) {
        Map<Integer, Map<Integer, Float>> weightMaps = new HashMap<>();
        for (int i = 1; i <= totalDocuments; i++) weightMaps.put(i, new TreeMap<>());

        for (int termIdx = 0; termIdx < documentFrequencies.length; termIdx++) {
            double idf = Math.log((totalDocuments + 1.0) / documentFrequencies[termIdx]);
            Map<DocIdWithZone, Integer> postings = getPostings(termIdx);

            for (Map.Entry<DocIdWithZone, Integer> entry : postings.entrySet()) {
                int docId = entry.getKey().docId;
                float weight = entry.getKey().zone == ZONE_TITLE ? (float)(entry.getValue() * idf * 0.7) : (float)(entry.getValue() * idf * 0.3);
                weightMaps.get(docId).merge(termIdx, weight, Float::sum);
            }
        }

        for (int i = 0; i < totalDocuments; i++) {
            SparseVector vector = new SparseVector(weightMaps.get(i + 1));
            documentLeaders[i] = findTheMostSimilarVector(vectors, leaders, vector);
        }
    }

    private int findTheMostSimilarVector(Map<Integer, SparseVector> vectors, int[] leaders, SparseVector vector) {
        float maxSimilarity = 0;
        int maxIndex = -1;
        for (int leader : leaders) {
            float similarity = vector.cosineSimilarity(vectors.get(leader));
            if (similarity > maxSimilarity) {
                maxSimilarity = similarity;
                maxIndex = leader;
            }
        }

        return maxIndex;
    }

    private int[] getClusterDocIds(int leader) {
        List<Integer> result = new ArrayList<>(totalDocuments);
        for (int docId = 0; docId < totalDocuments; docId++)
            if (documentLeaders[docId] == leader) result.add(docId + 1);
        return result.stream().mapToInt(i -> i).toArray();
    }

    private class SparseVector {
        private int[] termIndices;
        private float[] termWeights;
        private float euclideanLength;

        private SparseVector(Map<Integer, Float> weightMap) { weightMapToSparseVector(weightMap); }

        private SparseVector(List<String> tokens) {
            Map<Integer, Float> weightMap = new TreeMap<>();

            for (String token : tokens) {
                int termIdx = terms.indexOf(token);
                if (termIdx < 0) continue;

                double idf = Math.log((totalDocuments + 1.0) / documentFrequencies[termIdx]);
                weightMap.merge(termIdx, (float) idf, Float::sum);
            }

            weightMapToSparseVector(weightMap);
        }

        private void weightMapToSparseVector(Map<Integer, Float> weightMap) {
            termIndices = new int[weightMap.size()];
            termWeights = new float[weightMap.size()];

            int i = 0;
            for (Map.Entry<Integer, Float> entry : weightMap.entrySet()) {
                termIndices[i] = entry.getKey();
                termWeights[i] = entry.getValue();
                i++;
            }

            float length = 0;
            for (float w : termWeights) length += w * w;
            this.euclideanLength = (float) Math.sqrt(length);
        }

        private float cosineSimilarity(SparseVector other) {
            if (this.euclideanLength == 0 || other.euclideanLength == 0) return 0;

            float scalarProduct = 0;
            int i = 0, j = 0;

            while (i < this.termIndices.length && j < other.termIndices.length) {
                if (this.termIndices[i] == other.termIndices[j]) {
                    scalarProduct += this.termWeights[i] * other.termWeights[j];
                    i++; j++;
                } else if (this.termIndices[i] < other.termIndices[j]) i++;
                else j++;
            }

            return scalarProduct / (this.euclideanLength * other.euclideanLength);
        }
    }
}
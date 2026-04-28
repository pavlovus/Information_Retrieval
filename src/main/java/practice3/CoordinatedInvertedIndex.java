package practice3;

import org.apache.lucene.analysis.en.EnglishAnalyzer;
import org.apache.tika.exception.TikaException;
import practice1.Dictionary;
import practice2.InvertedIndex.DictionaryEntry;

import java.io.*;
import java.util.*;

public class CoordinatedInvertedIndex {
    private final Map<String, DictionaryEntry> dictionary;
    private final List<File> files;
    private final File listFile;

    public CoordinatedInvertedIndex(File startFile, File listFile) {
        dictionary = new TreeMap<>();
        this.listFile = listFile;
        files = Dictionary.FileUtil.getAll(startFile);
        buildIndex(files);
    }

    private void buildIndex(List<File> files) {
        List<TermToDocId> terms = new ArrayList<>();
        Dictionary.Tokenizer t = new Dictionary.Tokenizer(new EnglishAnalyzer());
        int docId = 0;

        for (File file : files)
            try {
                Map<String, List<Integer>> tokens = t.tokenizeWithPositons(Dictionary.TextExtractor.extractText(file));
                for (String token : tokens.keySet()) {
                    TermToDocId termToDocId = new TermToDocId(token, docId);

                    for (Integer position : tokens.get(token)) termToDocId.addPositions(position);

                    terms.add(termToDocId);
                }
                docId++;
            } catch (IOException | TikaException e) { System.err.println("Error reading file " + file.getName()); }

        terms.sort(TermToDocId::compareTo);

        try(DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(listFile)))){
            long offset = 0;
            int i = 0;

            while (i < terms.size()) {
                String term = terms.get(i).getTerm();
                dictionary.put(term, new DictionaryEntry(offset, 0));

                while (i < terms.size() && terms.get(i).getTerm().equals(term)) {
                    TermToDocId entry = terms.get(i);

                    out.writeInt(entry.getDocId());
                    offset += Integer.BYTES;

                    out.writeInt(entry.getPostings().size());
                    offset += Integer.BYTES;

                    for (Integer position : entry.getPostings()) {
                        out.writeInt(position);
                        offset += Integer.BYTES;
                    }

                    dictionary.get(term).documentFrequency++;
                    i++;
                }
            }
        } catch (IOException e) { System.err.println("Error writing list to file " + listFile.getName()); }
    }

    public Map<Integer, List<Integer>> getPostings(String term) {
        DictionaryEntry entry = dictionary.get(term);
        if (entry == null) return Collections.emptyMap();

        Map<Integer, List<Integer>> postings = new TreeMap<>();

        try (RandomAccessFile raf = new RandomAccessFile(listFile, "r")) {
            raf.seek(entry.offset);

            for (int i = 0; i < entry.documentFrequency; i++) {
                int docId = raf.readInt();
                int tf  = raf.readInt();

                List<Integer> positions = new ArrayList<>(tf);
                for (int j = 0; j < tf; j++) positions.add(raf.readInt());

                postings.put(docId, positions);
            }
        } catch (IOException e) { System.err.println("Error reading postings for term " + term); }

        return postings;
    }

    public String[] phraseSearch(String query) {
        Dictionary.Tokenizer tokenizer = new Dictionary.Tokenizer(new EnglishAnalyzer());
        List<Integer> intResult = phraseSearch(tokenizer.tokenize(query));
        String[] result  = new String[intResult.size()];

        int idx = 0;
        for (Integer i : intResult) {
            result[idx] = files.get(i).getName();
            idx++;
        }

        return result;
    }

    private List<Integer> phraseSearch(List<String> terms) {
        if(terms.isEmpty()) return Collections.emptyList();
        Map<Integer, List<Integer>> result = getPostings(terms.get(0));

        for (int i = 1; i < terms.size(); i++) {
            String term = terms.get(i);
            Map<Integer, List<Integer>> nextPostings = getPostings(term);
            Map<Integer, List<Integer>> newResult = new TreeMap<>();

            for (Integer key : result.keySet()) {
                if(!nextPostings.containsKey(key)) continue;
                List<Integer> mergedPositions = mergeLists(result.get(key), nextPostings.get(key));
                if(!mergedPositions.isEmpty()) newResult.put(key, mergedPositions);
            }

            result = newResult;
        }

        return result.keySet().stream().toList();
    }

    private List<Integer> mergeLists(List<Integer> first, List<Integer> second) {
        if (first == null || second == null) throw new NullPointerException();
        List<Integer> result = new ArrayList<>(first.size() + second.size());
        int i = 0;
        int j = 0;
        while (i < first.size() && j < second.size()) {
            if (second.get(j) == first.get(i) + 1) {
                result.add(second.get(j));
                i++;
                j++;
            } else if (second.get(j) < first.get(i) + 1) j++;
            else i++;
        }

        return result;
    }

    private List<Integer> mergeLists(List<Integer> first, List<Integer> second, int currDistance) {
        if (first == null || second == null) throw new NullPointerException();
        List<Integer> result = new ArrayList<>(first.size() + second.size());
        int i = 0;
        int j = 0;
        while (i < first.size() && j < second.size()) {
            if (Math.abs(second.get(j) - first.get(i)) <= currDistance) {
                result.add(second.get(j));
                i++;
                j++;
            } else if (second.get(j) < first.get(i)) j++;
            else i++;
        }

        return result;
    }

    public String[] proximitySearch(String query) {
        ProximityQuery pq = parseProximityQuery(query);
        Dictionary.Tokenizer tokenizer = new Dictionary.Tokenizer(new EnglishAnalyzer());
        List<Integer> intResult = proximitySearch(tokenizer.tokenize(pq.getTerms()), pq.getDistances());
        String[] result  = new String[intResult.size()];

        int idx = 0;
        for (Integer i : intResult) {
            result[idx] = files.get(i).getName();
            idx++;
        }

        return result;
    }

    private List<Integer> proximitySearch(List<String> terms, List<Integer> distances) {
        if(terms.isEmpty()) return Collections.emptyList();
        Map<Integer, List<Integer>> result = getPostings(terms.get(0));
        int currDistance = distances.get(0);

        for (int i = 1; i < terms.size(); i++) {
            String term = terms.get(i);
            Map<Integer, List<Integer>> nextPostings = getPostings(term);
            Map<Integer, List<Integer>> newResult = new TreeMap<>();

            for (Integer key : result.keySet()) {
                if(!nextPostings.containsKey(key)) continue;
                List<Integer> mergedPositions = mergeLists(result.get(key), nextPostings.get(key), currDistance);
                if(!mergedPositions.isEmpty()) newResult.put(key, mergedPositions);
            }

            if(i < distances.size()) currDistance = distances.get(i - 1);
            result = newResult;
        }

        return result.keySet().stream().toList();
    }

    public Map<String, DictionaryEntry> getDictionary() { return dictionary; }

    public static class TermToDocId implements Comparable<TermToDocId> {
        private final String term;
        private final int docId;
        private final List<Integer> positions;

        public TermToDocId(String term, int docId) {
            this.term = term;
            this.docId = docId;
            positions = new ArrayList<>();
        }

        public void addPositions(int posting) { positions.add(posting); }

        @Override
        public int compareTo(TermToDocId o) {
            if(this.term.compareTo(o.term)<0) return -1;
            else if(this.term.compareTo(o.term)>0) return 1;
            else return Integer.compare(this.docId, o.docId);
        }

        public List<Integer> getPostings() { return positions; }

        public int getDocId() { return docId; }

        public String getTerm() { return term; }
    }

    public static class ProximityQuery {
        private final String terms;
        private final List<Integer> distances;

        public ProximityQuery(String terms, List<Integer> distances) {
            this.terms = terms;
            this.distances = distances;
        }

        public String getTerms() { return terms; }
        public List<Integer> getDistances() { return distances; }
    }

    public static ProximityQuery parseProximityQuery(String query) {
        String[] parts = query.toLowerCase().trim().split("\\s+");
        StringBuilder termsBuilder = new StringBuilder();
        List<Integer> distances = new ArrayList<>();

        String prevTerm = null;
        int pendingDistance = 1;

        for (String token : parts) {
            if (token.startsWith("/") && token.length() > 1) {
                pendingDistance = Integer.parseInt(token.substring(1));
                continue;
            }

            if (prevTerm == null) {
                prevTerm = token;
                termsBuilder.append(token);
            } else {
                termsBuilder.append(" ").append(token);
                distances.add(pendingDistance);
                prevTerm = token;
                pendingDistance = 1;
            }
        }

        return new ProximityQuery(termsBuilder.toString(), distances);
    }
}
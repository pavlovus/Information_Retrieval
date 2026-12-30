package practice2;

import org.apache.lucene.analysis.en.EnglishAnalyzer;
import org.apache.tika.exception.TikaException;
import practice1.Dictionary;

import java.io.*;
import java.util.*;

public class InvertedIndex {
    private final Map<String, DictionaryEntry> dictionary;
    private final List<File> files;
    private final File listFile;

    public InvertedIndex(File startFile, File listFile) {
        dictionary = new TreeMap<>();
        this.listFile = listFile;
        files = Dictionary.FileUtil.getAll(startFile);
        buildIndex(files);
    }

    private void buildIndex(List<File> files) {
        List<StringToId> terms = new ArrayList<>();
        Dictionary.Tokenizer t = new Dictionary.Tokenizer(new EnglishAnalyzer());
        int docId = 0;

        for (File file : files)
            try {
                Set<String> tokens = t.tokenizeUnique(Dictionary.TextExtractor.extractText(file));
                for (String token : tokens) terms.add(new StringToId(token, docId));
                docId++;
            } catch (IOException | TikaException e) { System.err.println("Error reading file " + file.getName()); }

        terms.sort(StringToId::compareTo);

        try(DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(listFile)))){
            long offset = 0;
            int i = 0;

            while (i < terms.size()) {
                String term = terms.get(i).getTerm();
                dictionary.put(term, new DictionaryEntry(offset, 0));

                while (i < terms.size() && terms.get(i).getTerm().equals(term)) {
                    out.writeInt(terms.get(i).getDocId());
                    offset += Integer.BYTES;
                    dictionary.get(term).documentFrequency++;
                    i++;
                }
            }
        } catch (IOException e) { System.err.println("Error writing list to file " + listFile.getName()); }
    }

    private List<Integer> getPostings(String term) {
        DictionaryEntry entry = dictionary.get(term);
        if (entry == null) return Collections.emptyList();

        List<Integer> postings = new ArrayList<>(entry.documentFrequency);

        try (RandomAccessFile raf = new RandomAccessFile(listFile, "r")) {
            raf.seek(entry.offset);

            for (int i = 0; i < entry.documentFrequency; i++) postings.add(raf.readInt());
        } catch (IOException e) { System.err.println("Error reading postings for term " + term); }

        return postings;
    }

    public static List<Integer> and(List<Integer> a, List<Integer> b) {
        if (a.size() > b.size()) {
            List<Integer> temp = a;
            a = b;
            b = temp;
        }

        List<Integer> result = new ArrayList<>();
        int i= 0;
        int j = 0;

        while (i < a.size() && j < b.size()){
            int k = a.get(i);
            int l = b.get(j);

            if(k == l){
                result.add(k);
                i++; j++;
            } else if(k < l) i++;
            else j++;
        }

        return result;
    }

    public static List<Integer> or(List<Integer> a, List<Integer> b) {
        List<Integer> result = new ArrayList<>(a.size() + b.size());
        int i= 0, j= 0;

        while (i < a.size() || j < b.size()) {
            if(j == b.size() || ( i < a.size() && a.get(i) < b.get(j))) result.add(a.get(i++));
            else if (i == a.size() || a.get(i) > b.get(j)) result.add(b.get(j++));
            else {
                result.add(a.get(i++));
                j++;
            }
        }

        return result;
    }

    private List<Integer> not(List<Integer> a) {
        List<Integer> result = new ArrayList<>(files.size() - a.size());
        int i = 0;

        for(int j = 0; j < files.size(); j++)
            if(i < a.size() && a.get(i) == j) i++;
            else result.add(j);

        return result;
    }

    private List<Integer> search(String query) {
        String[] tokens = query.toLowerCase().trim().split("\\s+");
        List<Integer> result = null;
        String pendingOp = "and";

        for (int i = 0; i < tokens.length; i++) {
            String token = tokens[i];

            if ("and".equals(token) || "or".equals(token)) {
                pendingOp = token;
                continue;
            }

            boolean negate = false;
            if ("not".equals(token) && i + 1 < tokens.length) {
                negate = true;
                i++;
                token = tokens[i];
                pendingOp = "and";
            }

            List<Integer> current = getPostings(token);
            if (negate) current = not(current);

            if (result == null) result = current;
            else if ("and".equals(pendingOp)) result= and(current, result);
            else result  = or(current, result);
        }

        return result == null ? List.of() : result;
    }

    public String[] booleanSearch(String query) {
        List<Integer> intResult = search(query);
        String[] result  = new String[intResult.size()];

        int idx = 0;
        for (Integer i : intResult) {
            result[idx] = files.get(i).getName();
            idx++;
        }

        return result;
    }

    public Map<String, DictionaryEntry> getDictionary() { return dictionary; }

    public static class StringToId implements Comparable<StringToId> {
        private final String term;
        private final int docId;

        public StringToId(String term, int docId) {
            this.term = term;
            this.docId = docId;
        }

        @Override
        public int compareTo(StringToId o) {
            if(this.term.compareTo(o.term)<0) return -1;
            else if(this.term.compareTo(o.term)>0) return 1;
            else return Integer.compare(this.docId, o.docId);
        }

        public int getDocId() { return docId; }

        public String getTerm() { return term; }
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
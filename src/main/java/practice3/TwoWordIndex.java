package practice3;

import org.apache.lucene.analysis.en.EnglishAnalyzer;
import org.apache.tika.exception.TikaException;
import practice1.Dictionary;
import practice2.InvertedIndex.DictionaryEntry;
import practice2.InvertedIndex.StringToId;

import java.io.*;
import java.util.*;

import static practice2.InvertedIndex.and;

public class TwoWordIndex {
    private final Map<String, DictionaryEntry> dictionary;
    private final List<File> files;
    private final File listFile;

    public TwoWordIndex(File startFile, File listFile) {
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
                List<String> tokens = t.tokenize(Dictionary.TextExtractor.extractText(file));
                Set<String> uniqueBigrams = new HashSet<>();

                for (int i = 0; i < tokens.size() - 1; i++) uniqueBigrams.add(tokens.get(i) + " " + tokens.get(i + 1));

                for (String bigram : uniqueBigrams) terms.add(new StringToId(bigram, docId));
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
        if(terms.isEmpty() || terms.size() == 1) return Collections.emptyList();
        List<Integer> result = getPostings(terms.get(0) + " " + terms.get(1));
        for(int i = 1; i < terms.size() - 1; i++){
            List<Integer> temp = getPostings(terms.get(i) + " " + terms.get(i + 1));
            result = and(result, temp);
        }

        return result;
    }
}
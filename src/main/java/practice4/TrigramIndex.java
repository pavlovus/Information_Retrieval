package practice4;

import practice2.InvertedIndex.DictionaryEntry;
import practice2.InvertedIndex.StringToId;

import java.io.*;
import java.util.*;

import static practice2.InvertedIndex.and;

public class TrigramIndex {
    private final Map<String, DictionaryEntry> trigramDictionary;
    private final List<String> idToTerm;
    private final File listFile;

    public TrigramIndex(Set<String> vocabulary, File listFile) {
        trigramDictionary = new TreeMap<>();
        this.listFile = listFile;
        idToTerm = new ArrayList<>(vocabulary.size());
        buildTrigramIndex(vocabulary);
    }

    private void buildTrigramIndex(Set<String> vocabulary) {
        List<StringToId> grams = new ArrayList<>();
        int termID = 0;
        for (String term : vocabulary) {
            assert idToTerm != null;
            idToTerm.add(term);
            term = "  ".concat(term).concat("  ");
            int currentTermId = termID++;

            Set<String> uniqueGrams = new HashSet<>();

            for (int i = 0; i <= term.length() - 3; i++) uniqueGrams.add(term.substring(i, i + 3));

            for (String trigram : uniqueGrams) grams.add(new StringToId(trigram, currentTermId));
        }

        grams.sort(StringToId::compareTo);

        try(DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(listFile)))){
            long offset = 0;
            int i = 0;

            while (i < grams.size()) {
                String term = grams.get(i).getTerm();
                trigramDictionary.put(term, new DictionaryEntry(offset, 0));

                while (i < grams.size() && grams.get(i).getTerm().equals(term)) {
                    out.writeInt(grams.get(i).getDocId());
                    offset += Integer.BYTES;
                    trigramDictionary.get(term).documentFrequency++;
                    i++;
                }
            }
        } catch (IOException e) { System.err.println("Error writing list of trigram to file " + listFile.getName()); }
    }

    private List<Integer> getPostingsOfTrigram(String trigram) {
        DictionaryEntry entry = trigramDictionary.get(trigram);
        if (entry == null) return Collections.emptyList();

        List<Integer> postings = new ArrayList<>(entry.documentFrequency);

        try (RandomAccessFile raf = new RandomAccessFile(listFile, "r")) {
            raf.seek(entry.offset);

            for (int i = 0; i < entry.documentFrequency; i++) postings.add(raf.readInt());
        } catch (IOException e) { System.err.println("Error reading postings for trigram " + trigram); }

        return postings;
    }

    public List<String> search(String query) {
        if (query == null) throw new IllegalArgumentException("Argument to search() is null");
        if(query.contains("*")) {
            List<String> result = new ArrayList<>();
            List<Integer> possibleResults = searchForTrigrams(query);
            for (Integer possibleResult : possibleResults) {
                String term = idToTerm.get(possibleResult);
                if(postfilter(query, term))  result.add(term);
            }
            return result;
        }
        return List.of(query);
    }

    private List<Integer> searchForTrigrams(String query) {
        List<List<Integer>> postingsLists = new ArrayList<>();

        for (String trigram : getAllTrigrams(query)) {
            List<Integer> current = getPostingsOfTrigram(trigram);
            if (current.isEmpty()) return Collections.emptyList();
            postingsLists.add(current);
        }

        if(!postingsLists.isEmpty()){
            postingsLists.sort(Comparator.comparingInt(List::size));
            List<Integer> result = new ArrayList<>(postingsLists.get(0));

            for (int i = 1; i < postingsLists.size(); i++) {
                result = and(result, postingsLists.get(i));
                if (result.isEmpty()) return result;
            }

            return result;
        }

        return Collections.emptyList();
    }

    private List<String> getAllTrigrams(String query) {
        List<String> result = new ArrayList<>();
        String[] parts = query.split("\\*");

        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (part.isEmpty()) continue;
            if (i == 0 && !query.startsWith("*")) part = "  " + part;
            if (i == parts.length - 1 && !query.endsWith("*")) part = part + "  ";
            if (part.length() < 3) continue;

            for (int j = 0; j <= part.length() - 3; j++) result.add(part.substring(j, j + 3));
        }

        return result;
    }

    private boolean postfilter(String query, String term) { return term.matches(query.replace("*", ".*")); }
}
package practice1;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.en.EnglishAnalyzer;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.tika.Tika;
import org.apache.tika.exception.TikaException;

import java.io.*;
import java.util.*;

public class Dictionary {
    private final TreeSet<String> dictionary;
    private double sizeOfCollection;
    private int numOfWords;
    private final List<File> files;

    public Dictionary(File startFile) {
        dictionary = new TreeSet<>();
        sizeOfCollection = 0;
        numOfWords = 0;

        files = FileUtil.getAll(startFile);

        for (File file : files) {
            long size = file.length();
            sizeOfCollection += size / 1000.0;
            numOfWords += tokenizeDocument(file);
        }
    }

    private int tokenizeDocument(File file) {
        int count = 0;

        try {
            List<String> tokens = tokenizeEnglish(TextExtractor.extractText(file));

            for (String token : tokens) {
                dictionary.add(token);
                count++;
            }
        } catch (IOException | TikaException e) { System.out.println("Error reading file " + file.getName()); }

        return  count;
    }

    private List<String> tokenizeEnglish(String s) {
        Tokenizer tokenizer = new Tokenizer(new EnglishAnalyzer());
        return tokenizer.tokenize(s);
    }

    public void saveDictionaryToTextFile(File file) {
        try(BufferedWriter bw = new BufferedWriter(new FileWriter(file))) {
            for (String word : dictionary) {
                bw.write(word);
                bw.newLine();
            }
        } catch (IOException e) { System.out.println("Error writing to file " + file.getName()); }
    }

    public TreeSet<String> getDictionary() { return dictionary; }
    public double getSizeOfCollection() { return sizeOfCollection; }
    public int getNumOfWords() { return numOfWords; }
    public int getSizeOfDictionary() { return dictionary.size(); }
    public int getNumOfDocs() { return files.size(); }
    public List<File> getFiles() { return files; }

    public static class TextExtractor {
        private static final Tika tika = new Tika();

        public static String extractText(File file) throws IOException, TikaException { return tika.parseToString(file); }
    }

    public static class FileUtil {
        public static List<File> getAll(File file) {
            List<File> files = new ArrayList<>();

            if(file.exists())
                if(file.isDirectory()) {
                    File[] innerFiles = file.listFiles();
                    if(innerFiles != null) for(File innerFile : innerFiles) files.addAll(FileUtil.getAll(innerFile));
                } else if (file.isFile()) files.add(file);

            return files;
        }
    }

    public static class Tokenizer {
        private final Analyzer analyzer;

        public Tokenizer(Analyzer analyzer) {
            this.analyzer = analyzer;
        }

        public List<String> tokenize(String text) {
            List<String> tokens = new ArrayList<>();

            try (TokenStream tokenStream = analyzer.tokenStream("field", new StringReader(text))) {
                CharTermAttribute attr = tokenStream.addAttribute(CharTermAttribute.class);
                tokenStream.reset();
                while (tokenStream.incrementToken()) tokens.add(attr.toString());
                tokenStream.end();
            } catch (IOException e) { System.out.println("Error of tokenization"); }

            return tokens;
        }

        public List<String> tokenize(Reader reader) {
            List<String> tokens = new ArrayList<>();

            try (TokenStream tokenStream = analyzer.tokenStream("field", reader)) {
                CharTermAttribute attr = tokenStream.addAttribute(CharTermAttribute.class);
                tokenStream.reset();
                while (tokenStream.incrementToken()) tokens.add(attr.toString());
                tokenStream.end();
            } catch (IOException e) { System.out.println("Error of tokenization"); }

            return tokens;
        }

        public Set<String> tokenizeUnique(String text) {
            Set<String> tokens = new HashSet<>();

            try (TokenStream tokenStream = analyzer.tokenStream("field", new StringReader(text))) {
                CharTermAttribute attr = tokenStream.addAttribute(CharTermAttribute.class);
                tokenStream.reset();
                while (tokenStream.incrementToken()) tokens.add(attr.toString());
                tokenStream.end();
            } catch (IOException e) { System.out.println("Error of tokenization"); }

            return tokens;
        }

        public Set<String> tokenizeUnique(Reader reader) {
            Set<String> tokens = new HashSet<>();

            try (TokenStream tokenStream = analyzer.tokenStream("field", reader)) {
                CharTermAttribute attr = tokenStream.addAttribute(CharTermAttribute.class);
                tokenStream.reset();
                while (tokenStream.incrementToken()) tokens.add(attr.toString());
                tokenStream.end();
            } catch (IOException e) { System.out.println("Error of tokenization"); }

            return tokens;
        }

        public Map<String, List<Integer>> tokenizeWithPositons(String text) {
            Map<String, List<Integer>> tokens = new HashMap<>();

            try (TokenStream tokenStream = analyzer.tokenStream("field", new StringReader(text))) {
                CharTermAttribute termAttr = tokenStream.addAttribute(CharTermAttribute.class);
                tokenStream.reset();

                int position = 0;
                while (tokenStream.incrementToken()) {
                    String term = termAttr.toString();
                    tokens.computeIfAbsent(term, k -> new ArrayList<>()).add(position);
                    position++;
                }
                tokenStream.end();
            } catch (IOException e) { System.out.println("Error of tokenization"); }

            return tokens;
        }
    }
}
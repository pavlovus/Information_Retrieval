package io.github.pavlovus.ir.text;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.en.EnglishAnalyzer;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.apache.lucene.analysis.tokenattributes.PositionIncrementAttribute;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns text into index terms: splits it into words, lowercases, removes stop words and stems.
 * Documents and queries must go through the same tokenizer, otherwise their terms do not match.
 */
public final class Tokenizer {
    /** A term and its position. Removed stop words leave holes, so distances match the original text. */
    public record Token(String term, int position) {}

    @FunctionalInterface
    public interface TokenConsumer {
        void accept(String term, int position);
    }

    private final Analyzer analyzer;

    public Tokenizer(Analyzer analyzer) { this.analyzer = analyzer; }

    public static Tokenizer english() { return new Tokenizer(new EnglishAnalyzer()); }

    /** Streams tokens without keeping the whole text in memory. */
    public void forEach(Reader reader, TokenConsumer consumer) throws IOException {
        try (TokenStream stream = analyzer.tokenStream("text", reader)) {
            CharTermAttribute term = stream.addAttribute(CharTermAttribute.class);
            PositionIncrementAttribute increment = stream.addAttribute(PositionIncrementAttribute.class);

            stream.reset();
            int position = -1;
            while (stream.incrementToken()) {
                position += increment.getPositionIncrement();
                consumer.accept(term.toString(), position);
            }
            stream.end();
        }
    }

    public List<Token> tokenize(String text) {
        List<Token> tokens = new ArrayList<>();
        try {
            forEach(new StringReader(text), (term, position) -> tokens.add(new Token(term, position)));
        } catch (IOException e) { throw new UncheckedIOException("Reading from memory cannot fail", e); }
        return tokens;
    }

    public List<String> terms(String text) { return tokenize(text).stream().map(Token::term).toList(); }

    /** Ascending positions of every distinct term. */
    public Map<String, List<Integer>> positions(String text) {
        Map<String, List<Integer>> positions = new LinkedHashMap<>();
        for (Token token : tokenize(text))
            positions.computeIfAbsent(token.term(), t -> new ArrayList<>()).add(token.position());
        return positions;
    }
}

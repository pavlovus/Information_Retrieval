package io.github.pavlovus.ir.positional;

import io.github.pavlovus.ir.text.Tokenizer;

import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

/** Phrase and proximity search over any source of positional postings. */
public final class PhraseMatcher {
    /** Joins positions of the {@code index}-th query term with positions that matched the terms before it. */
    private interface PositionJoin {
        int[] join(int index, int[] previous, int[] next);
    }

    private final Tokenizer tokenizer;
    private final Function<String, PositionalPostings> index;

    public PhraseMatcher(Tokenizer tokenizer, Function<String, PositionalPostings> index) {
        this.tokenizer = tokenizer;
        this.index = index;
    }

    /** Documents with exactly this phrase; stop words match any word in their place. */
    public int[] phrase(String phrase) {
        List<Tokenizer.Token> tokens = tokenizer.tokenize(phrase);
        return match(tokens.stream().map(Tokenizer.Token::term).toList(), (i, previous, next) ->
                PositionMatcher.following(previous, next, tokens.get(i).position() - tokens.get(i - 1).position()));
    }

    /** Documents with the words close to each other, see {@link ProximityQuery}. */
    public int[] proximity(String query) {
        ProximityQuery parsed = ProximityQuery.parse(query, tokenizer);
        return match(parsed.terms(), (i, previous, next) ->
                PositionMatcher.near(previous, next, parsed.distances().get(i - 1)));
    }

    private int[] match(List<String> terms, PositionJoin join) {
        if (terms.isEmpty()) return new int[0];

        PositionalPostings matches = index.apply(terms.get(0));
        for (int i = 1; i < terms.size() && matches.docIds().length > 0; i++)
            matches = intersect(i, matches, index.apply(terms.get(i)), join);
        return matches.docIds();
    }

    private static PositionalPostings intersect(int index, PositionalPostings a, PositionalPostings b, PositionJoin join) {
        int capacity = Math.min(a.docIds().length, b.docIds().length);
        int[] docIds = new int[capacity];
        int[][] positions = new int[capacity][];
        int size = 0;
        for (int i = 0, j = 0; i < a.docIds().length && j < b.docIds().length; ) {
            int difference = Integer.compare(a.docIds()[i], b.docIds()[j]);
            if (difference < 0) i++;
            else if (difference > 0) j++;
            else {
                int[] joined = join.join(index, a.positions()[i], b.positions()[j++]);
                if (joined.length > 0) {
                    docIds[size] = a.docIds()[i];
                    positions[size++] = joined;
                }
                i++;
            }
        }
        return new PositionalPostings(Arrays.copyOf(docIds, size), Arrays.copyOf(positions, size));
    }
}

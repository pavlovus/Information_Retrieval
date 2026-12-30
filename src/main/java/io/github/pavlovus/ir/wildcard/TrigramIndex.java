package io.github.pavlovus.ir.wildcard;

import io.github.pavlovus.ir.bool.PostingLists;
import io.github.pavlovus.ir.compression.ByteArray;
import io.github.pavlovus.ir.compression.CompressedDictionary;
import io.github.pavlovus.ir.compression.VByte;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.IntStream;

/**
 * Inverted index from trigrams to terms. The most compact of the wildcard indexes: terms stay in the compressed
 * dictionary and postings are gap-encoded. Trigrams only narrow the search, every candidate is then checked.
 */
public final class TrigramIndex implements WildcardIndex {
    private static final int GRAM_LENGTH = 3;
    private static final String PADDING = "  ";

    private static final class Postings {
        private final ByteArray gaps = new ByteArray(4);
        private int count = 0;
        private int lastTermId = 0;
    }

    private final CompressedDictionary vocabulary;
    private final Map<String, Postings> grams = new TreeMap<>();

    public TrigramIndex(CompressedDictionary vocabulary) {
        this.vocabulary = vocabulary;

        int termId = 0;
        for (String term : vocabulary) {
            for (String gram : new HashSet<>(split(PADDING + term + PADDING))) {
                Postings postings = grams.computeIfAbsent(gram, g -> new Postings());
                VByte.write(postings.gaps, termId - postings.lastTermId);
                postings.lastTermId = termId;
                postings.count++;
            }
            termId++;
        }
    }

    @Override
    public List<String> search(String query) {
        WildcardPattern pattern = new WildcardPattern(query);
        if (pattern.isLiteral()) return vocabulary.indexOf(query) >= 0 ? List.of(query) : List.of();
        return candidates(pattern).mapToObj(vocabulary::term).filter(pattern::matches).toList();
    }

    private IntStream candidates(WildcardPattern pattern) {
        List<Postings> postings = new ArrayList<>();
        for (String gram : patternGrams(pattern)) {
            Postings found = grams.get(gram);
            if (found == null) return IntStream.empty();
            postings.add(found);
        }
        // Pieces shorter than a trigram cannot narrow the search
        if (postings.isEmpty()) return IntStream.range(0, vocabulary.size());

        postings.sort((a, b) -> Integer.compare(a.count, b.count));
        int[] result = decode(postings.get(0));
        for (Postings next : postings.subList(1, postings.size())) result = PostingLists.and(result, decode(next));
        return Arrays.stream(result);
    }

    private static Set<String> patternGrams(WildcardPattern pattern) {
        List<String> parts = pattern.parts();
        Set<String> result = new HashSet<>();
        for (int i = 0; i < parts.size(); i++) {
            String part = parts.get(i);
            if (part.isEmpty()) continue;
            if (i == 0) part = PADDING + part;
            if (i == parts.size() - 1) part = part + PADDING;
            result.addAll(split(part));
        }
        return result;
    }

    private static List<String> split(String text) {
        List<String> result = new ArrayList<>();
        for (int i = 0; i + GRAM_LENGTH <= text.length(); i++) result.add(text.substring(i, i + GRAM_LENGTH));
        return result;
    }

    private static int[] decode(Postings postings) {
        ByteBuffer in = postings.gaps.view();
        int[] termIds = new int[postings.count];
        for (int i = 0, termId = 0; i < termIds.length; i++) termIds[i] = termId += VByte.read(in);
        return termIds;
    }
}

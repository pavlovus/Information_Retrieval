package io.github.pavlovus.ir.wildcard;

import io.github.pavlovus.ir.bool.PostingLists;
import io.github.pavlovus.ir.compression.ByteArray;
import io.github.pavlovus.ir.compression.CompressedDictionary;
import io.github.pavlovus.ir.compression.VByte;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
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

    /** Postings of one trigram while the index is being built. */
    private static final class Postings {
        private final ByteArray gaps = new ByteArray(4);
        private int count = 0;
        private int lastTermId = 0;
    }

    private final CompressedDictionary vocabulary;
    private final CompressedDictionary grams;
    private final int[] counts;
    private final int[] offsets;
    private final ByteBuffer postings;

    public TrigramIndex(CompressedDictionary vocabulary) {
        Map<String, Postings> index = new TreeMap<>();
        int termId = 0;
        for (String term : vocabulary) {
            for (String gram : new HashSet<>(split(PADDING + term + PADDING))) {
                Postings gramPostings = index.computeIfAbsent(gram, g -> new Postings());
                VByte.write(gramPostings.gaps, termId - gramPostings.lastTermId);
                gramPostings.lastTermId = termId;
                gramPostings.count++;
            }
            termId++;
        }

        this.vocabulary = vocabulary;
        grams = CompressedDictionary.of(index.keySet());
        counts = index.values().stream().mapToInt(gramPostings -> gramPostings.count).toArray();
        offsets = new int[counts.length];
        ByteArray bytes = new ByteArray(1024);
        int gramId = 0;
        for (Postings gramPostings : index.values()) {
            offsets[gramId++] = bytes.size();
            bytes.append(gramPostings.gaps);
        }
        postings = bytes.view();
    }

    private TrigramIndex(CompressedDictionary vocabulary, DataInput in) throws IOException {
        this.vocabulary = vocabulary;
        grams = CompressedDictionary.readFrom(in);
        counts = new int[grams.size()];
        offsets = new int[grams.size()];
        for (int i = 0; i < counts.length; i++) counts[i] = in.readInt();
        for (int i = 0; i < offsets.length; i++) offsets[i] = in.readInt();
        byte[] bytes = new byte[in.readInt()];
        in.readFully(bytes);
        postings = ByteBuffer.wrap(bytes);
    }

    /** Saves trigrams without the vocabulary they refer to. */
    public void writeTo(DataOutput out) throws IOException {
        grams.writeTo(out);
        for (int count : counts) out.writeInt(count);
        for (int offset : offsets) out.writeInt(offset);
        byte[] bytes = new byte[postings.capacity()];
        postings.duplicate().get(bytes);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    /** @param vocabulary the same terms the index was built from */
    public static TrigramIndex readFrom(DataInput in, CompressedDictionary vocabulary) throws IOException {
        return new TrigramIndex(vocabulary, in);
    }

    @Override
    public List<String> search(String query) {
        WildcardPattern pattern = new WildcardPattern(query);
        if (pattern.isLiteral()) return vocabulary.indexOf(query) >= 0 ? List.of(query) : List.of();
        return candidates(pattern).mapToObj(vocabulary::term).filter(pattern::matches).toList();
    }

    private IntStream candidates(WildcardPattern pattern) {
        List<Integer> gramIds = new ArrayList<>();
        for (String gram : patternGrams(pattern)) {
            int gramId = grams.indexOf(gram);
            if (gramId < 0) return IntStream.empty();
            gramIds.add(gramId);
        }
        // Pieces shorter than a trigram cannot narrow the search
        if (gramIds.isEmpty()) return IntStream.range(0, vocabulary.size());

        gramIds.sort(Comparator.comparingInt(gramId -> counts[gramId]));
        int[] result = termIds(gramIds.get(0));
        for (int gramId : gramIds.subList(1, gramIds.size())) result = PostingLists.and(result, termIds(gramId));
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

    private int[] termIds(int gramId) {
        ByteBuffer in = postings.duplicate().position(offsets[gramId]);
        int[] termIds = new int[counts[gramId]];
        for (int i = 0, termId = 0; i < termIds.length; i++) termIds[i] = termId += VByte.read(in);
        return termIds;
    }
}

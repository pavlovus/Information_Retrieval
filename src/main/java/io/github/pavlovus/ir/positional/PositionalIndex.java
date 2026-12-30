package io.github.pavlovus.ir.positional;

import io.github.pavlovus.ir.text.DocumentCollection;
import io.github.pavlovus.ir.text.Tokenizer;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.IntFunction;

/** Inverted index with term positions, which answers phrase and proximity queries exactly. */
public final class PositionalIndex {
    private record Posting(int docId, List<Integer> positions) {}

    private record Entry(long offset, int documentFrequency) {}

    private final Map<String, Entry> dictionary = new HashMap<>();
    private final DocumentCollection collection;
    private final Tokenizer tokenizer;
    private final Path postingsFile;

    public PositionalIndex(DocumentCollection collection, Tokenizer tokenizer, Path postingsFile) throws IOException {
        this.collection = collection;
        this.tokenizer = tokenizer;
        this.postingsFile = postingsFile;

        SortedMap<String, List<Posting>> postings = new TreeMap<>();
        for (int docId = 0; docId < collection.size(); docId++)
            for (var entry : tokenizer.positions(collection.documents().get(docId).text()).entrySet())
                postings.computeIfAbsent(entry.getKey(), t -> new ArrayList<>()).add(new Posting(docId, entry.getValue()));
        write(postings);
    }

    private void write(SortedMap<String, List<Posting>> index) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(postingsFile)))) {
            long offset = 0;
            for (Map.Entry<String, List<Posting>> entry : index.entrySet()) {
                dictionary.put(entry.getKey(), new Entry(offset, entry.getValue().size()));
                for (Posting posting : entry.getValue()) {
                    out.writeInt(posting.docId());
                    out.writeInt(posting.positions().size());
                    for (int position : posting.positions()) out.writeInt(position);
                    offset += (2L + posting.positions().size()) * Integer.BYTES;
                }
            }
        }
    }

    /** Positions of the term by document id. */
    SortedMap<Integer, int[]> postings(String term) {
        SortedMap<Integer, int[]> postings = new TreeMap<>();
        Entry entry = dictionary.get(term);
        if (entry == null) return postings;

        try (FileChannel channel = FileChannel.open(postingsFile)) {
            InputStream stream = Channels.newInputStream(channel.position(entry.offset()));
            DataInputStream in = new DataInputStream(new BufferedInputStream(stream));
            for (int i = 0; i < entry.documentFrequency(); i++) {
                int docId = in.readInt();
                int[] positions = new int[in.readInt()];
                for (int j = 0; j < positions.length; j++) positions[j] = in.readInt();
                postings.put(docId, positions);
            }
        } catch (IOException e) { throw new UncheckedIOException("Cannot read postings of '" + term + "'", e); }
        return postings;
    }

    /** Names of the documents with exactly this phrase; stop words match any word in their place. */
    public List<String> phraseSearch(String phrase) {
        List<Tokenizer.Token> tokens = tokenizer.tokenize(phrase);
        return search(tokens.stream().map(Tokenizer.Token::term).toList(), i -> (previous, next) ->
                PositionMatcher.following(previous, next, tokens.get(i).position() - tokens.get(i - 1).position()));
    }

    /** Names of the documents with the words close to each other, see {@link ProximityQuery}. */
    public List<String> proximitySearch(String query) {
        ProximityQuery parsed = ProximityQuery.parse(query, tokenizer);
        return search(parsed.terms(), i -> (previous, next) ->
                PositionMatcher.near(previous, next, parsed.distances().get(i - 1)));
    }

    private interface PositionJoin {
        int[] join(int[] previous, int[] next);
    }

    private List<String> search(List<String> terms, IntFunction<PositionJoin> joins) {
        if (terms.isEmpty()) return List.of();

        SortedMap<Integer, int[]> matches = postings(terms.get(0));
        for (int i = 1; i < terms.size() && !matches.isEmpty(); i++) {
            SortedMap<Integer, int[]> next = postings(terms.get(i));
            SortedMap<Integer, int[]> joined = new TreeMap<>();
            for (Map.Entry<Integer, int[]> match : matches.entrySet()) {
                int[] nextPositions = next.get(match.getKey());
                if (nextPositions == null) continue;
                int[] positions = joins.apply(i).join(match.getValue(), nextPositions);
                if (positions.length > 0) joined.put(match.getKey(), positions);
            }
            matches = joined;
        }
        return matches.keySet().stream().map(collection::name).toList();
    }
}

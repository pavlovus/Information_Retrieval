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
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/** Inverted index with term positions, which answers phrase and proximity queries exactly. */
public final class PositionalIndex {
    private record Posting(int docId, List<Integer> positions) {}

    private record Entry(long offset, int documentFrequency) {}

    private final Map<String, Entry> dictionary = new HashMap<>();
    private final DocumentCollection collection;
    private final PhraseMatcher matcher;
    private final Path postingsFile;

    public PositionalIndex(DocumentCollection collection, Tokenizer tokenizer, Path postingsFile) throws IOException {
        this.collection = collection;
        this.postingsFile = postingsFile;
        this.matcher = new PhraseMatcher(tokenizer, this::postings);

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

    private PositionalPostings postings(String term) {
        Entry entry = dictionary.get(term);
        if (entry == null) return PositionalPostings.EMPTY;

        int[] docIds = new int[entry.documentFrequency()];
        int[][] positions = new int[entry.documentFrequency()][];
        try (FileChannel channel = FileChannel.open(postingsFile)) {
            InputStream stream = Channels.newInputStream(channel.position(entry.offset()));
            DataInputStream in = new DataInputStream(new BufferedInputStream(stream));
            for (int i = 0; i < docIds.length; i++) {
                docIds[i] = in.readInt();
                positions[i] = new int[in.readInt()];
                for (int j = 0; j < positions[i].length; j++) positions[i][j] = in.readInt();
            }
        } catch (IOException e) { throw new UncheckedIOException("Cannot read postings of '" + term + "'", e); }
        return new PositionalPostings(docIds, positions);
    }

    /** Names of the documents with the phrase, see {@link PhraseMatcher#phrase}. */
    public List<String> phraseSearch(String phrase) { return names(matcher.phrase(phrase)); }

    /** Names of the documents with the words close to each other, see {@link ProximityQuery}. */
    public List<String> proximitySearch(String query) { return names(matcher.proximity(query)); }

    private List<String> names(int[] docIds) { return Arrays.stream(docIds).mapToObj(collection::name).toList(); }
}

package io.github.pavlovus.ir.bool;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Sort-based index construction: all (term, document) pairs are sorted in memory, postings go to a file
 * and the dictionary with offsets stays in memory.
 */
public final class SortedPostingsFile {
    public record TermPosting(String term, int docId) implements Comparable<TermPosting> {
        private static final Comparator<TermPosting> ORDER =
                Comparator.comparing(TermPosting::term).thenComparingInt(TermPosting::docId);

        @Override
        public int compareTo(TermPosting other) { return ORDER.compare(this, other); }
    }

    private record Entry(long offset, int documentFrequency) {}

    private final SortedMap<String, Entry> dictionary = new TreeMap<>();
    private final Path file;

    public SortedPostingsFile(Collection<TermPosting> pairs, Path file) throws IOException {
        this.file = file;

        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(file)))) {
            long offset = 0;
            for (TermPosting pair : new TreeSet<>(pairs)) {
                out.writeInt(pair.docId());
                Entry entry = dictionary.getOrDefault(pair.term(), new Entry(offset, 0));
                dictionary.put(pair.term(), new Entry(entry.offset(), entry.documentFrequency() + 1));
                offset += Integer.BYTES;
            }
        }
    }

    public SortedSet<String> terms() { return Collections.unmodifiableSortedSet((SortedSet<String>) dictionary.keySet()); }

    /** Ascending ids of the documents with the term. */
    public int[] postings(String term) {
        Entry entry = dictionary.get(term);
        if (entry == null) return new int[0];

        byte[] bytes = new byte[entry.documentFrequency() * Integer.BYTES];
        try (RandomAccessFile in = new RandomAccessFile(file.toFile(), "r")) {
            in.seek(entry.offset());
            in.readFully(bytes);
        } catch (IOException e) { throw new UncheckedIOException("Cannot read postings of '" + term + "'", e); }

        int[] postings = new int[entry.documentFrequency()];
        ByteBuffer.wrap(bytes).asIntBuffer().get(postings);
        return postings;
    }
}

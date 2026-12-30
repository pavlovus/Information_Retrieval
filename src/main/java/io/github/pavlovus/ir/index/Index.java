package io.github.pavlovus.ir.index;

import io.github.pavlovus.ir.compression.CompressedDictionary;
import io.github.pavlovus.ir.compression.VByte;
import io.github.pavlovus.ir.positional.PositionalPostings;
import io.github.pavlovus.ir.wildcard.TrigramIndex;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Index opened for reading. The dictionary and numbers about documents are in memory, while postings, positions
 * and titles are read from disk on demand. Safe for concurrent use.
 */
public final class Index implements Closeable {
    private final Path directory;
    private final CompressedDictionary terms;
    private final int[] documentFrequencies;
    private final long[] postingsOffsets;
    private final long[] positionsOffsets;

    private final int[] titleLengths;
    private final int[] bodyLengths;
    private final float[] norms;
    private final long[] titleOffsets;

    private final FileChannel postings;
    private final FileChannel positions;
    private final FileChannel titles;

    private Index(Path directory) throws IOException {
        this.directory = directory;
        try (DataInputStream in = input(directory.resolve(IndexFormat.DICTIONARY))) {
            if (in.readInt() != IndexFormat.MAGIC) throw new IOException("Not an index: " + directory);
            int version = in.readInt();
            if (version != IndexFormat.VERSION)
                throw new IOException("Index version " + version + " is not supported, build the index again");
            terms = CompressedDictionary.readFrom(in);
            documentFrequencies = readInts(in, terms.size());
            postingsOffsets = readLongs(in, terms.size() + 1);
            positionsOffsets = readLongs(in, terms.size() + 1);
        }
        try (DataInputStream in = input(directory.resolve(IndexFormat.DOCUMENTS))) {
            int documentCount = in.readInt();
            titleLengths = readInts(in, documentCount);
            bodyLengths = readInts(in, documentCount);
            norms = new float[documentCount];
            for (int i = 0; i < documentCount; i++) norms[i] = in.readFloat();
            titleOffsets = readLongs(in, documentCount + 1);
        }
        postings = FileChannel.open(directory.resolve(IndexFormat.POSTINGS));
        positions = FileChannel.open(directory.resolve(IndexFormat.POSITIONS));
        titles = FileChannel.open(directory.resolve(IndexFormat.TITLES));
    }

    public static Index open(Path directory) throws IOException {
        if (!exists(directory)) throw new IOException("No complete index in " + directory);
        return new Index(directory);
    }

    public static boolean exists(Path directory) { return Files.exists(IndexFormat.completionMarker(directory)); }

    /** Place for clusters of the index. Rebuilding the index deletes them. */
    public static Path clustersFile(Path directory) { return directory.resolve(IndexFormat.CLUSTERS); }

    /** Trigrams of {@link #terms()}, loaded from disk on every call. */
    public TrigramIndex readTrigrams() throws IOException {
        try (DataInputStream in = input(directory.resolve(IndexFormat.TRIGRAMS))) { return TrigramIndex.readFrom(in, terms); }
    }

    public int documentCount() { return titleLengths.length; }

    public CompressedDictionary terms() { return terms; }

    /** Number of documents with the term, 0 for an unknown one. */
    public int documentFrequency(String term) {
        int termId = terms.indexOf(term);
        return termId < 0 ? 0 : documentFrequencies[termId];
    }

    public Postings postings(String term) {
        int termId = terms.indexOf(term);
        return termId < 0 ? Postings.EMPTY : postings(termId);
    }

    /** Postings by the ordinal of the term in {@link #terms()}. */
    public Postings postings(int termId) {
        return Postings.decode(read(postings, postingsOffsets[termId], postingsOffsets[termId + 1]),
                documentFrequencies[termId]);
    }

    public PositionalPostings positionalPostings(String term) {
        int termId = terms.indexOf(term);
        if (termId < 0) return PositionalPostings.EMPTY;

        Postings entries = postings(termId);
        ByteBuffer in = read(positions, positionsOffsets[termId], positionsOffsets[termId + 1]);
        int[][] result = new int[entries.size()][];
        for (int i = 0; i < result.length; i++) {
            result[i] = new int[entries.titleFrequencies()[i] + entries.bodyFrequencies()[i]];
            for (int j = 0, position = 0; j < result[i].length; j++) result[i][j] = position += VByte.read(in);
        }
        return new PositionalPostings(entries.docIds(), result);
    }

    public String title(int docId) {
        return StandardCharsets.UTF_8.decode(read(titles, titleOffsets[docId], titleOffsets[docId + 1])).toString();
    }

    /** Number of terms in the title, stop words excluded. */
    public int titleLength(int docId) { return titleLengths[docId]; }

    /** Number of terms in the body, stop words excluded. */
    public int bodyLength(int docId) { return bodyLengths[docId]; }

    /** Euclidean length of the document vector with {@link TermWeighting} weights. */
    public float norm(int docId) { return norms[docId]; }

    public long tokenCount() {
        return Arrays.stream(titleLengths).asLongStream().sum() + Arrays.stream(bodyLengths).asLongStream().sum();
    }

    /** Number of (term, document) pairs. */
    public long postingCount() { return Arrays.stream(documentFrequencies).asLongStream().sum(); }

    public long postingsSizeInBytes() { return postingsOffsets[terms.size()]; }

    public long positionsSizeInBytes() { return positionsOffsets[terms.size()]; }

    @Override
    public void close() throws IOException {
        postings.close();
        positions.close();
        titles.close();
    }

    private static ByteBuffer read(FileChannel channel, long from, long to) {
        ByteBuffer buffer = ByteBuffer.allocate(Math.toIntExact(to - from));
        try {
            while (buffer.hasRemaining())
                if (channel.read(buffer, from + buffer.position()) < 0) throw new EOFException("Index file is truncated");
        } catch (IOException e) { throw new UncheckedIOException("Cannot read the index", e); }
        return buffer.flip();
    }

    private static DataInputStream input(Path file) throws IOException {
        return new DataInputStream(new BufferedInputStream(Files.newInputStream(file), 1 << 16));
    }

    private static int[] readInts(DataInputStream in, int count) throws IOException {
        int[] values = new int[count];
        for (int i = 0; i < count; i++) values[i] = in.readInt();
        return values;
    }

    private static long[] readLongs(DataInputStream in, int count) throws IOException {
        long[] values = new long[count];
        for (int i = 0; i < count; i++) values[i] = in.readLong();
        return values;
    }
}

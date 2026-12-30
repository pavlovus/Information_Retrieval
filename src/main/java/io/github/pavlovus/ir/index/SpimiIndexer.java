package io.github.pavlovus.ir.index;

import io.github.pavlovus.ir.compression.ByteArray;
import io.github.pavlovus.ir.compression.CompressedDictionary;
import io.github.pavlovus.ir.text.DocumentSource;
import io.github.pavlovus.ir.text.Tokenizer;
import io.github.pavlovus.ir.wildcard.TrigramIndex;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.LongStream;

/**
 * Builds an index of any size in bounded memory. Documents are collected in a {@link SpimiBlock}, full blocks go
 * to disk, and {@link BlockMerger} joins them into the final files described in {@link IndexFormat}.
 */
public final class SpimiIndexer {
    public static final long DEFAULT_BLOCK_SIZE = 256L << 20;

    private static final Logger LOG = LoggerFactory.getLogger(SpimiIndexer.class);
    private static final int PROGRESS_STEP = 50_000;

    private final Path directory;
    private final Tokenizer tokenizer;
    private final long blockSize;

    private final List<Path> blocks = new ArrayList<>();
    private final IntStream.Builder titleLengths = IntStream.builder();
    private final IntStream.Builder bodyLengths = IntStream.builder();
    private final LongStream.Builder titleOffsets = LongStream.builder().add(0);
    private SpimiBlock block = new SpimiBlock();
    private Path blockDirectory;
    private int documentCount = 0;
    private long titlesSize = 0;

    private SpimiIndexer(Path directory, Tokenizer tokenizer, long blockSize) {
        this.directory = directory;
        this.tokenizer = tokenizer;
        this.blockSize = blockSize;
    }

    public static void build(DocumentSource source, Path directory) throws IOException {
        build(source, directory, Integer.MAX_VALUE, DEFAULT_BLOCK_SIZE);
    }

    /**
     * Creates an index in the directory, replacing the previous one.
     *
     * @param limit     largest number of documents to index
     * @param blockSize approximate memory for a block, in bytes
     * @throws IOException if the source or the directory fails; no usable index is left then
     */
    public static void build(DocumentSource source, Path directory, int limit, long blockSize) throws IOException {
        new SpimiIndexer(directory, Tokenizer.english(), blockSize).run(source, limit);
    }

    private void run(DocumentSource source, int limit) throws IOException {
        Files.createDirectories(directory);
        Files.deleteIfExists(IndexFormat.completionMarker(directory));
        Files.deleteIfExists(Index.clustersFile(directory));
        blockDirectory = Files.createTempDirectory(directory, "blocks");
        try {
            try (DataOutputStream titles = output(IndexFormat.TITLES)) {
                source.read(limit, (title, body) -> addDocument(title, body, titles));
            }
            if (!block.isEmpty()) flushBlock();
            LOG.info("Read {} documents, merging {} block(s)", documentCount, blocks.size());
            merge();
        } finally {
            for (Path file : blocks) Files.deleteIfExists(file);
            Files.deleteIfExists(blockDirectory);
        }
    }

    private void addDocument(String title, Reader body, DataOutputStream titles) throws IOException {
        int docId = documentCount;
        int[] length = {0};
        int[] lastPosition = {-1};
        tokenizer.forEach(new StringReader(title), (term, position) -> {
            block.add(term, docId, true, position);
            lastPosition[0] = position;
            length[0]++;
        });
        titleLengths.add(length[0]);

        int bodyStart = lastPosition[0] + IndexFormat.ZONE_GAP;
        length[0] = 0;
        tokenizer.forEach(body, (term, position) -> {
            block.add(term, docId, false, bodyStart + position);
            length[0]++;
        });
        bodyLengths.add(length[0]);

        byte[] titleBytes = title.getBytes(StandardCharsets.UTF_8);
        titles.write(titleBytes);
        titleOffsets.add(titlesSize += titleBytes.length);
        documentCount++;

        // Checked between documents only, so blocks never share a document
        if (block.sizeInBytes() >= blockSize) flushBlock();
        if (documentCount % PROGRESS_STEP == 0) LOG.info("Read {} documents", documentCount);
    }

    private void flushBlock() throws IOException {
        Path file = blockDirectory.resolve("block-" + blocks.size() + ".bin");
        blocks.add(file);
        block.writeTo(file);
        block = new SpimiBlock();
    }

    private void merge() throws IOException {
        CompressedDictionary.Builder terms = new CompressedDictionary.Builder();
        IntStream.Builder documentFrequencies = IntStream.builder();
        LongStream.Builder postingsOffsets = LongStream.builder().add(0);
        LongStream.Builder positionsOffsets = LongStream.builder().add(0);
        double[] squaredNorms = new double[documentCount];
        long[] offsets = {0, 0};

        try (DataOutputStream postings = output(IndexFormat.POSTINGS);
             DataOutputStream positions = output(IndexFormat.POSITIONS)) {
            BlockMerger.merge(blocks, (term, documentFrequency, entryBytes, positionBytes) -> {
                terms.add(term);
                documentFrequencies.add(documentFrequency);
                entryBytes.writeTo(postings);
                postingsOffsets.add(offsets[0] += entryBytes.size());
                positionBytes.writeTo(positions);
                positionsOffsets.add(offsets[1] += positionBytes.size());
                addToNorms(squaredNorms, entryBytes, documentFrequency);
            });
        }

        CompressedDictionary dictionary = terms.build();
        writeDocuments(squaredNorms);
        try (DataOutputStream out = output(IndexFormat.TRIGRAMS)) { new TrigramIndex(dictionary).writeTo(out); }
        writeDictionary(dictionary, documentFrequencies.build().toArray(), postingsOffsets.build().toArray(),
                positionsOffsets.build().toArray());
    }

    private void addToNorms(double[] squaredNorms, ByteArray entries, int documentFrequency) {
        Postings postings = Postings.decode(entries.view(), documentFrequency);
        for (int i = 0; i < postings.size(); i++) {
            double weight = TermWeighting.weight(postings.titleFrequencies()[i], postings.bodyFrequencies()[i],
                    documentFrequency, documentCount);
            squaredNorms[postings.docIds()[i]] += weight * weight;
        }
    }

    private void writeDocuments(double[] squaredNorms) throws IOException {
        try (DataOutputStream out = output(IndexFormat.DOCUMENTS)) {
            out.writeInt(documentCount);
            for (int length : titleLengths.build().toArray()) out.writeInt(length);
            for (int length : bodyLengths.build().toArray()) out.writeInt(length);
            for (double squaredNorm : squaredNorms) out.writeFloat((float) Math.sqrt(squaredNorm));
            for (long offset : titleOffsets.build().toArray()) out.writeLong(offset);
        }
    }

    private void writeDictionary(CompressedDictionary terms, int[] documentFrequencies, long[] postingsOffsets,
                                 long[] positionsOffsets) throws IOException {
        Path temporary = blockDirectory.resolve(IndexFormat.DICTIONARY);
        blocks.add(temporary); // cleaned up with the blocks if writing fails
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(temporary)))) {
            out.writeInt(IndexFormat.MAGIC);
            out.writeInt(IndexFormat.VERSION);
            terms.writeTo(out);
            for (int documentFrequency : documentFrequencies) out.writeInt(documentFrequency);
            for (long offset : postingsOffsets) out.writeLong(offset);
            for (long offset : positionsOffsets) out.writeLong(offset);
        }
        Files.move(temporary, IndexFormat.completionMarker(directory));
    }

    private DataOutputStream output(String name) throws IOException {
        return new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(directory.resolve(name)), 1 << 16));
    }
}

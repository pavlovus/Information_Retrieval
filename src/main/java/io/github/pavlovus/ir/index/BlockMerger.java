package io.github.pavlovus.ir.index;

import io.github.pavlovus.ir.compression.ByteArray;
import io.github.pavlovus.ir.compression.VByte;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

/**
 * K-way merge of sorted blocks. Every block covers its own range of documents, so postings of a term are joined
 * by copying bytes in the order of blocks; only the first gap of each piece has to be encoded again.
 */
final class BlockMerger {
    @FunctionalInterface
    interface TermConsumer {
        void accept(String term, int documentFrequency, ByteArray entries, ByteArray positions) throws IOException;
    }

    private static final class BlockReader implements Closeable {
        private final int order;
        private final DataInputStream in;
        private String term;

        private BlockReader(int order, Path file) throws IOException {
            this.order = order;
            in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file), 1 << 16));
        }

        private boolean nextTerm() throws IOException {
            try {
                term = in.readUTF();
                return true;
            } catch (EOFException e) { return false; }
        }

        private void copyBytes(ByteArray target) throws IOException {
            byte[] bytes = new byte[in.readInt()];
            in.readFully(bytes);
            target.append(bytes, 0, bytes.length);
        }

        private String term() { return term; }

        private int order() { return order; }

        @Override
        public void close() throws IOException { in.close(); }
    }

    private BlockMerger() {}

    /**
     * Passes merged terms to the consumer in ascending order.
     *
     * @param blocks files in the order of creation
     */
    static void merge(List<Path> blocks, TermConsumer consumer) throws IOException {
        List<BlockReader> readers = new ArrayList<>();
        try {
            PriorityQueue<BlockReader> queue =
                    new PriorityQueue<>(Comparator.comparing(BlockReader::term).thenComparingInt(BlockReader::order));
            for (Path block : blocks) {
                BlockReader reader = new BlockReader(readers.size(), block);
                readers.add(reader);
                if (reader.nextTerm()) queue.add(reader);
            }
            while (!queue.isEmpty()) mergeNextTerm(queue, consumer);
        } finally {
            for (BlockReader reader : readers) reader.close();
        }
    }

    private static void mergeNextTerm(PriorityQueue<BlockReader> queue, TermConsumer consumer) throws IOException {
        String term = queue.element().term();
        ByteArray entries = new ByteArray(64);
        ByteArray positions = new ByteArray(64);
        int documentFrequency = 0;
        int lastDocId = 0;

        while (!queue.isEmpty() && queue.element().term().equals(term)) {
            BlockReader block = queue.remove();
            documentFrequency += block.in.readInt();
            VByte.write(entries, block.in.readInt() - lastDocId);
            lastDocId = block.in.readInt();
            block.copyBytes(entries);
            block.copyBytes(positions);
            if (block.nextTerm()) queue.add(block);
        }
        consumer.accept(term, documentFrequency, entries, positions);
    }
}

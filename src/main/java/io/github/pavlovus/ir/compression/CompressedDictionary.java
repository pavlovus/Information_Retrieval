package io.github.pavlovus.ir.compression;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;

/**
 * Sorted set of terms kept as one byte string with front coding. Terms are grouped in blocks of
 * {@value #BLOCK_SIZE}; a block stores the common prefix once, followed by the suffixes:
 *
 * <pre>
 *   automata, automate, automatic, automation  =>  7|automat 1|a 1|e 2|ic 3|ion
 * </pre>
 *
 * Only a pointer per block is kept, so lookup is a binary search over blocks and a scan inside one.
 * A term is identified by its ordinal in the sorted order.
 */
public final class CompressedDictionary implements Iterable<String> {
    static final int BLOCK_SIZE = 4;

    private final ByteBuffer terms;
    private final int[] blockPointers;
    private final int size;

    private CompressedDictionary(ByteBuffer terms, int[] blockPointers, int size) {
        this.terms = terms;
        this.blockPointers = blockPointers;
        this.size = size;
    }

    public static CompressedDictionary of(Iterable<String> sortedTerms) {
        Builder builder = new Builder();
        for (String term : sortedTerms) builder.add(term);
        return builder.build();
    }

    public int size() { return size; }

    public int sizeInBytes() { return terms.capacity() + blockPointers.length * Integer.BYTES; }

    /** Ordinal of the term or -1 if it is absent. */
    public int indexOf(String term) {
        if (size == 0) return -1;

        int low = 0, high = blockPointers.length - 1;
        while (low < high) {
            int middle = (low + high + 1) >>> 1;
            if (term(middle * BLOCK_SIZE).compareTo(term) <= 0) low = middle;
            else high = middle - 1;
        }

        String[] block = decodeBlock(low);
        for (int i = 0; i < block.length; i++) if (block[i].equals(term)) return low * BLOCK_SIZE + i;
        return -1;
    }

    public String term(int index) {
        if (index < 0 || index >= size) throw new IndexOutOfBoundsException("No term " + index + " of " + size);

        ByteBuffer in = terms.duplicate().position(blockPointers[index / BLOCK_SIZE]);
        byte[] prefix = readBytes(in, new byte[0]);
        for (int skip = index % BLOCK_SIZE; skip > 0; skip--) {
            int length = VByte.read(in);
            in.position(in.position() + length);
        }
        return new String(readBytes(in, prefix), StandardCharsets.UTF_8);
    }

    private String[] decodeBlock(int block) {
        ByteBuffer in = terms.duplicate().position(blockPointers[block]);
        byte[] prefix = readBytes(in, new byte[0]);
        String[] result = new String[Math.min(BLOCK_SIZE, size - block * BLOCK_SIZE)];
        for (int i = 0; i < result.length; i++) result[i] = new String(readBytes(in, prefix), StandardCharsets.UTF_8);
        return result;
    }

    private static byte[] readBytes(ByteBuffer in, byte[] prefix) {
        int length = VByte.read(in);
        byte[] result = Arrays.copyOf(prefix, prefix.length + length);
        in.get(result, prefix.length, length);
        return result;
    }

    @Override
    public Iterator<String> iterator() {
        return new Iterator<>() {
            private int next = 0;
            private String[] block;

            @Override
            public boolean hasNext() { return next < size; }

            @Override
            public String next() {
                if (!hasNext()) throw new NoSuchElementException();
                if (next % BLOCK_SIZE == 0) block = decodeBlock(next / BLOCK_SIZE);
                return block[next++ % BLOCK_SIZE];
            }
        };
    }

    public void writeTo(DataOutput out) throws IOException {
        out.writeInt(size);
        for (int pointer : blockPointers) out.writeInt(pointer);
        byte[] bytes = new byte[terms.capacity()];
        terms.duplicate().rewind().get(bytes);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    public static CompressedDictionary readFrom(DataInput in) throws IOException {
        int size = in.readInt();
        int[] blockPointers = new int[blockCount(size)];
        for (int i = 0; i < blockPointers.length; i++) blockPointers[i] = in.readInt();
        byte[] bytes = new byte[in.readInt()];
        in.readFully(bytes);
        return new CompressedDictionary(ByteBuffer.wrap(bytes).asReadOnlyBuffer(), blockPointers, size);
    }

    private static int blockCount(int size) { return (size + BLOCK_SIZE - 1) / BLOCK_SIZE; }

    /** Accepts terms one by one in ascending order, so the caller never has to hold all of them. */
    public static final class Builder {
        private final ByteArray terms = new ByteArray(1024);
        private final List<byte[]> block = new ArrayList<>(BLOCK_SIZE);
        private int[] blockPointers = new int[16];
        private int size = 0;
        private String previous;

        public void add(String term) {
            if (previous != null && previous.compareTo(term) >= 0)
                throw new IllegalArgumentException("Terms must be unique and sorted: " + previous + ", " + term);

            previous = term;
            block.add(term.getBytes(StandardCharsets.UTF_8));
            size++;
            if (block.size() == BLOCK_SIZE) flushBlock();
        }

        private void flushBlock() {
            int index = blockCount(size) - 1;
            if (index == blockPointers.length) blockPointers = Arrays.copyOf(blockPointers, index * 2);
            blockPointers[index] = terms.size();

            // The prefix is measured in bytes, not chars: it may split a character, never a term.
            byte[] first = block.get(0);
            int prefixLength = first.length;
            for (byte[] term : block) {
                int mismatch = Arrays.mismatch(first, 0, prefixLength, term, 0, Math.min(prefixLength, term.length));
                if (mismatch >= 0) prefixLength = mismatch;
            }

            VByte.write(terms, prefixLength);
            terms.append(first, 0, prefixLength);
            for (byte[] term : block) {
                VByte.write(terms, term.length - prefixLength);
                terms.append(term, prefixLength, term.length - prefixLength);
            }
            block.clear();
        }

        public CompressedDictionary build() {
            if (!block.isEmpty()) flushBlock();
            return new CompressedDictionary(terms.view(), Arrays.copyOf(blockPointers, blockCount(size)), size);
        }
    }
}

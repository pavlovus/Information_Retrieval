package io.github.pavlovus.ir.compression;

import java.io.DataOutput;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;

/** Growable byte array: compact in-memory storage for encoded postings and terms. */
public final class ByteArray {
    private byte[] bytes;
    private int size;

    public ByteArray(int initialCapacity) { bytes = new byte[Math.max(initialCapacity, 1)]; }

    public void append(byte value) {
        ensureCapacity(1);
        bytes[size++] = value;
    }

    public void append(byte[] source, int offset, int length) {
        ensureCapacity(length);
        System.arraycopy(source, offset, bytes, size, length);
        size += length;
    }

    public void append(ByteArray source) { append(source.bytes, 0, source.size); }

    private void ensureCapacity(int extra) {
        int required = Math.addExact(size, extra);
        if (required > bytes.length) {
            long grown = Math.max(required, bytes.length + (bytes.length >> 1) + 1L);
            bytes = Arrays.copyOf(bytes, (int) Math.min(grown, Integer.MAX_VALUE - 8));
        }
    }

    public int size() { return size; }

    public int capacity() { return bytes.length; }

    /** Read-only view of the content; not affected by later appends. */
    public ByteBuffer view() { return ByteBuffer.wrap(bytes, 0, size).slice().asReadOnlyBuffer(); }

    public void writeTo(DataOutput out) throws IOException { out.write(bytes, 0, size); }
}

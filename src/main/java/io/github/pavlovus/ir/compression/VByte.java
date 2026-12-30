package io.github.pavlovus.ir.compression;

import java.nio.ByteBuffer;

/**
 * Variable byte code for non-negative integers: seven bits per byte, least significant group first,
 * the high bit marks the last byte.
 */
public final class VByte {
    private static final int LAST_BYTE_FLAG = 0x80;
    private static final int PAYLOAD_MASK = 0x7F;

    private VByte() {}

    public static void write(ByteArray out, int value) {
        if (value < 0) throw new IllegalArgumentException("Cannot encode negative value " + value);

        while (value > PAYLOAD_MASK) {
            out.append((byte) (value & PAYLOAD_MASK));
            value >>>= 7;
        }
        out.append((byte) (value | LAST_BYTE_FLAG));
    }

    public static int read(ByteBuffer in) {
        int result = 0;
        for (int shift = 0; ; shift += 7) {
            byte current = in.get();
            result |= (current & PAYLOAD_MASK) << shift;
            if ((current & LAST_BYTE_FLAG) != 0) return result;
        }
    }
}

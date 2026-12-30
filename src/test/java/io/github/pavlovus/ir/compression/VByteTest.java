package io.github.pavlovus.ir.compression;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class VByteTest {
    @ParameterizedTest
    @CsvSource({"0,1", "1,1", "127,1", "128,2", "16383,2", "16384,3", "2147483647,5"})
    void roundTripsWithExpectedLength(int value, int expectedBytes) {
        ByteArray out = new ByteArray(1);
        VByte.write(out, value);

        assertEquals(expectedBytes, out.size());
        assertEquals(value, VByte.read(out.view()));
    }

    @Test
    void readsConsecutiveValues() {
        ByteArray out = new ByteArray(1);
        for (int i = 0; i < 100_000; i += 7) VByte.write(out, i);

        ByteBuffer in = out.view();
        for (int i = 0; i < 100_000; i += 7) assertEquals(i, VByte.read(in));
        assertFalse(in.hasRemaining());
    }

    @Test
    void rejectsNegativeValues() {
        assertThrows(IllegalArgumentException.class, () -> VByte.write(new ByteArray(1), -1));
    }
}

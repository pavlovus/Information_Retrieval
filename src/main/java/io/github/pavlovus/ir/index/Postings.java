package io.github.pavlovus.ir.index;

import io.github.pavlovus.ir.compression.VByte;

import java.nio.ByteBuffer;

/** Decoded postings of a term as parallel arrays; {@code docIds} are ascending. */
public record Postings(int[] docIds, int[] titleFrequencies, int[] bodyFrequencies) {
    static final Postings EMPTY = new Postings(new int[0], new int[0], new int[0]);

    static Postings decode(ByteBuffer in, int documentFrequency) {
        int[] docIds = new int[documentFrequency];
        int[] titleFrequencies = new int[documentFrequency];
        int[] bodyFrequencies = new int[documentFrequency];
        for (int i = 0, docId = 0; i < documentFrequency; i++) {
            docIds[i] = docId += VByte.read(in);
            titleFrequencies[i] = VByte.read(in);
            bodyFrequencies[i] = VByte.read(in);
        }
        return new Postings(docIds, titleFrequencies, bodyFrequencies);
    }

    public int size() { return docIds.length; }
}

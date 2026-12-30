package io.github.pavlovus.ir.index;

import io.github.pavlovus.ir.compression.ByteArray;
import io.github.pavlovus.ir.compression.VByte;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * Part of the index that fits in memory (single-pass in-memory indexing). Postings are appended to a buffer
 * of their term and are compressed at once; terms are sorted only when the block is written to disk.
 */
final class SpimiBlock {
    /** Rough cost of the objects behind a term: map entry, string, postings and their arrays. */
    private static final int TERM_OVERHEAD = 250;

    /**
     * Postings of one term. {@code entries} has {@code gap, title tf, body tf} of every document, except that
     * the first document id is kept apart: when blocks are merged it becomes a gap from the previous block.
     * {@code positions} has gaps between the positions, starting anew for every document.
     */
    private static final class TermPostings {
        private final ByteArray entries = new ByteArray(8);
        private final ByteArray positions = new ByteArray(8);
        private int documentFrequency = 0;
        private int firstDocId = 0;
        private int docId = -1;
        private int titleFrequency = 0;
        private int bodyFrequency = 0;
        private int lastPosition = 0;

        private void add(int newDocId, boolean inTitle, int position) {
            if (newDocId != docId) startDocument(newDocId);
            if (inTitle) titleFrequency++;
            else bodyFrequency++;
            VByte.write(positions, position - lastPosition);
            lastPosition = position;
        }

        private void startDocument(int newDocId) {
            if (documentFrequency == 0) firstDocId = newDocId;
            else {
                writeFrequencies();
                VByte.write(entries, newDocId - docId);
            }
            documentFrequency++;
            docId = newDocId;
            lastPosition = 0;
        }

        private void writeFrequencies() {
            VByte.write(entries, titleFrequency);
            VByte.write(entries, bodyFrequency);
            titleFrequency = 0;
            bodyFrequency = 0;
        }

        private int capacity() { return entries.capacity() + positions.capacity(); }
    }

    private final Map<String, TermPostings> postings = new HashMap<>();
    private long sizeInBytes = 0;

    /** Documents and positions within a document must come in ascending order. */
    void add(String term, int docId, boolean inTitle, int position) {
        TermPostings termPostings = postings.get(term);
        if (termPostings == null) {
            termPostings = new TermPostings();
            postings.put(term, termPostings);
            sizeInBytes += TERM_OVERHEAD + 2L * term.length() + termPostings.capacity();
        }

        int before = termPostings.capacity();
        termPostings.add(docId, inTitle, position);
        sizeInBytes += termPostings.capacity() - before;
    }

    boolean isEmpty() { return postings.isEmpty(); }

    long sizeInBytes() { return sizeInBytes; }

    /** Writes the sorted block. It must not be used afterwards. */
    void writeTo(Path file) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(file), 1 << 16))) {
            for (Map.Entry<String, TermPostings> entry : new TreeMap<>(postings).entrySet()) {
                TermPostings term = entry.getValue();
                term.writeFrequencies();

                out.writeUTF(entry.getKey());
                out.writeInt(term.documentFrequency);
                out.writeInt(term.firstDocId);
                out.writeInt(term.docId);
                out.writeInt(term.entries.size());
                term.entries.writeTo(out);
                out.writeInt(term.positions.size());
                term.positions.writeTo(out);
            }
        }
    }
}

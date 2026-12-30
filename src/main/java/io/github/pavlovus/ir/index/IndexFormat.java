package io.github.pavlovus.ir.index;

import java.nio.file.Path;

/**
 * Files of an index directory:
 *
 * <pre>
 *   dictionary.bin  header, front-coded terms, document frequencies, offsets into the two files below
 *   postings.bin    per term: (document gap, title tf, body tf) for every document, VByte
 *   positions.bin   per term: gaps between positions in every document, VByte
 *   documents.bin   per document: title and body length, vector norm, end of the title
 *   titles.bin      titles one after another, UTF-8
 *   trigrams.bin    trigrams of the terms for wildcard search
 *   clusters.bin    optional, clusters for approximate search
 * </pre>
 */
final class IndexFormat {
    static final int MAGIC = 0x49524958; // "IRIX"
    static final int VERSION = 1;

    static final String DICTIONARY = "dictionary.bin";
    static final String POSTINGS = "postings.bin";
    static final String POSITIONS = "positions.bin";
    static final String DOCUMENTS = "documents.bin";
    static final String TITLES = "titles.bin";
    static final String TRIGRAMS = "trigrams.bin";
    static final String CLUSTERS = "clusters.bin";

    /** Distance between the last title position and the first body one: phrases must not cross the border. */
    static final int ZONE_GAP = 100;

    private IndexFormat() {}

    /** The dictionary is written last, so its presence means that the index is complete. */
    static Path completionMarker(Path directory) { return directory.resolve(DICTIONARY); }
}

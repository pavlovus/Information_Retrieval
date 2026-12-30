package io.github.pavlovus.ir.text;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.SortedSet;
import java.util.TreeSet;

/** Sorted set of distinct terms of a collection with basic statistics. */
public final class Dictionary {
    private final SortedSet<String> terms = new TreeSet<>();
    private final long tokenCount;

    public Dictionary(DocumentCollection collection, Tokenizer tokenizer) {
        long count = 0;
        for (DocumentCollection.Document document : collection.documents())
            for (Tokenizer.Token token : tokenizer.tokenize(document.text())) {
                terms.add(token.term());
                count++;
            }
        tokenCount = count;
    }

    public SortedSet<String> terms() { return Collections.unmodifiableSortedSet(terms); }

    public int size() { return terms.size(); }

    /** Number of term occurrences in the collection, stop words excluded. */
    public long tokenCount() { return tokenCount; }

    public void save(Path file) throws IOException { Files.write(file, terms); }
}

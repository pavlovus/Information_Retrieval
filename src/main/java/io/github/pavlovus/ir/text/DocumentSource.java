package io.github.pavlovus.ir.text;

import java.io.IOException;
import java.io.Reader;

/** Stream of documents to index. Bodies are read lazily, so a source may be far larger than memory. */
public interface DocumentSource {
    @FunctionalInterface
    interface DocumentConsumer {
        /** The body must be read before the method returns. */
        void accept(String title, Reader body) throws IOException;
    }

    /** Passes at most {@code limit} documents to the consumer. */
    void read(int limit, DocumentConsumer consumer) throws IOException;
}

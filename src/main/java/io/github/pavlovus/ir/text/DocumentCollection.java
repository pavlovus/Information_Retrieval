package io.github.pavlovus.ir.text;

import org.apache.tika.Tika;
import org.apache.tika.exception.TikaException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Text files (txt, fb2, epub, html, ...) of a directory tree. The id of a document is its position
 * in {@link #documents()}; files that cannot be read get no id, so ids and names never diverge.
 */
public final class DocumentCollection {
    public record Document(String name, String text) {}

    private static final Logger LOG = LoggerFactory.getLogger(DocumentCollection.class);

    private final List<Document> documents;

    public DocumentCollection(List<Document> documents) { this.documents = List.copyOf(documents); }

    public static DocumentCollection read(Path root) throws IOException {
        List<Document> documents = new ArrayList<>();
        for (Path file : listFiles(root))
            try {
                documents.add(new Document(file.getFileName().toString(), extractText(file)));
            } catch (IOException | TikaException e) { LOG.warn("Skipping unreadable file {}: {}", file, e.toString()); }
        return new DocumentCollection(documents);
    }

    /** Regular files under the root in a stable order; hidden files are ignored. */
    public static List<Path> listFiles(Path root) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(Files::isRegularFile)
                    .filter(file -> !file.getFileName().toString().startsWith("."))
                    .sorted().toList();
        }
    }

    public static String extractText(Path file) throws IOException, TikaException {
        Tika tika = new Tika();
        tika.setMaxStringLength(-1); // the default silently cuts everything after 100 000 characters
        return tika.parseToString(file);
    }

    public List<Document> documents() { return documents; }

    public int size() { return documents.size(); }

    public String name(int docId) { return documents.get(docId).name(); }
}

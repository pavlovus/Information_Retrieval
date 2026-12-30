package io.github.pavlovus.ir.text;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Small collection kept in memory. The id of a document is its position in {@link #documents()};
 * files that cannot be read get no id, so ids and names never diverge.
 */
public final class DocumentCollection {
    public record Document(String name, String text) {}

    private final List<Document> documents;

    public DocumentCollection(List<Document> documents) { this.documents = List.copyOf(documents); }

    public static DocumentCollection read(Path root) throws IOException {
        List<Document> documents = new ArrayList<>();
        new FileSource(root).read(Integer.MAX_VALUE, (name, body) -> {
            StringWriter text = new StringWriter();
            body.transferTo(text);
            documents.add(new Document(name, text.toString()));
        });
        return new DocumentCollection(documents);
    }

    public List<Document> documents() { return documents; }

    public int size() { return documents.size(); }

    public String name(int docId) { return documents.get(docId).name(); }
}

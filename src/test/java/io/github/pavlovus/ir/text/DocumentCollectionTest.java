package io.github.pavlovus.ir.text;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocumentCollectionTest {
    @TempDir
    Path dir;

    @Test
    void readsNestedFilesInStableOrder() throws IOException {
        Files.createDirectory(dir.resolve("nested"));
        Files.writeString(dir.resolve("b.txt"), "second");
        Files.writeString(dir.resolve("nested/c.txt"), "third");
        Files.writeString(dir.resolve("a.txt"), "first");
        Files.writeString(dir.resolve(".hidden"), "ignored");

        DocumentCollection collection = DocumentCollection.read(dir);

        assertEquals(List.of("a.txt", "b.txt", "c.txt"),
                collection.documents().stream().map(DocumentCollection.Document::name).toList());
    }

    @Test
    void unreadableFileDoesNotShiftDocumentIds() throws IOException {
        Files.writeString(dir.resolve("a.txt"), "alpha");
        writeZip(dir.resolve("b.epub"), "mimetype", "application/epub+zip", "META-INF/container.xml", "<broken");
        Files.write(dir.resolve("b.pdf"), "%PDF-1.4 broken".getBytes(StandardCharsets.US_ASCII));
        Files.writeString(dir.resolve("c.txt"), "gamma");

        DocumentCollection collection = DocumentCollection.read(dir);

        int last = collection.size() - 1;
        assertEquals("c.txt", collection.name(last));
        assertTrue(collection.documents().get(last).text().contains("gamma"));
        assertTrue(collection.documents().stream().noneMatch(document -> document.name().equals("b.pdf")));
    }

    @Test
    void doesNotCutLongBooks() throws IOException {
        Files.writeString(dir.resolve("book.txt"), "word ".repeat(50_000) + "epilogue");

        assertTrue(DocumentCollection.read(dir).documents().get(0).text().contains("epilogue"));
    }

    @Test
    void extractsFb2AndEpub() throws IOException {
        Files.writeString(dir.resolve("book.fb2"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0">
                <body><section><p>Harpooneer Queequeg</p></section></body></FictionBook>""");
        writeZip(dir.resolve("book.epub"), "mimetype", "application/epub+zip",
                "META-INF/container.xml", """
                        <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles>
                        <rootfile full-path="content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
                "content.opf", """
                        <package xmlns="http://www.idpf.org/2007/opf" version="2.0"><metadata/><manifest>
                        <item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/></manifest>
                        <spine><itemref idref="c1"/></spine></package>""",
                "c1.xhtml", "<html xmlns=\"http://www.w3.org/1999/xhtml\"><body><p>Captain Ahab</p></body></html>");

        List<DocumentCollection.Document> documents = DocumentCollection.read(dir).documents();

        assertEquals(2, documents.size());
        assertTrue(documents.get(0).text().contains("Captain Ahab"));
        assertTrue(documents.get(1).text().contains("Harpooneer Queequeg"));
    }

    private static void writeZip(Path file, String... namesAndContents) throws IOException {
        try (OutputStream out = Files.newOutputStream(file); ZipOutputStream zip = new ZipOutputStream(out)) {
            for (int i = 0; i < namesAndContents.length; i += 2) {
                zip.putNextEntry(new ZipEntry(namesAndContents[i]));
                zip.write(namesAndContents[i + 1].getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
    }
}

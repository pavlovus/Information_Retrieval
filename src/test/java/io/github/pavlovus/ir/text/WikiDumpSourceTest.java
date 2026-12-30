package io.github.pavlovus.ir.text;

import io.github.pavlovus.ir.testkit.WikiDumps;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamReader;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static io.github.pavlovus.ir.testkit.WikiDumps.page;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WikiDumpSourceTest {
    @TempDir
    Path dir;

    @ParameterizedTest
    @ValueSource(ints = {1, 7, 512, 100_000})
    void returnsWholeTextWhateverTheBufferSize(int bufferSize) throws Exception {
        String text = IntStream.range(0, 20_000).mapToObj(i -> "w" + i).collect(Collectors.joining(" "));

        assertEquals(text, readElement(text, bufferSize));
    }

    @Test
    void decodesEntitiesAndCdata() throws Exception {
        assertEquals("a & b <ref> c", readElement("a &amp; b &lt;ref&gt;<![CDATA[ c]]>", 3));
    }

    @Test
    void readsArticlesOfAllFilesUpToTheLimit() throws IOException {
        Path first = WikiDumps.write(dir.resolve("1.xml.bz2"), page("A", "a & b"), page("B", ""));
        Path second = WikiDumps.write(dir.resolve("2.xml.bz2"), page("C", "c"));

        assertEquals(List.of("A=a & b", "B=", "C=c"), read(new WikiDumpSource(List.of(first, second)), 10));
        assertEquals(List.of("A=a & b", "B="), read(new WikiDumpSource(List.of(first, second)), 2));
    }

    @Test
    void readsMultistreamArchives() throws IOException {
        Path half1 = WikiDumps.compress(dir.resolve("1"), "<mediawiki><page><title>A</title><text>first ");
        Path half2 = WikiDumps.compress(dir.resolve("2"), "second</text></page></mediawiki>");
        Path file = Files.write(dir.resolve("multistream.bz2"), Files.readAllBytes(half1));
        Files.write(file, Files.readAllBytes(half2), StandardOpenOption.APPEND);

        assertEquals(List.of("A=first second"), read(new WikiDumpSource(List.of(file)), 10));
    }

    @Test
    void skipsRedirectsAndServicePages() throws IOException {
        Path file = Files.writeString(dir.resolve("dump.xml"), """
                <mediawiki>
                <page><title>Template:X</title><ns>10</ns><revision><text>x</text></revision></page>
                <page><title>Old</title><ns>0</ns><redirect title="New"/><revision><text>#REDIRECT</text></revision></page>
                <page><title>New</title><ns>0</ns><revision><text>new</text></revision></page>
                </mediawiki>""");

        assertEquals(List.of("New=new"), read(new WikiDumpSource(List.of(file)), 10));
    }

    @Test
    void doesNotDependOnConsumerReadingTheWholeBody() throws IOException {
        Path file = WikiDumps.write(dir.resolve("dump.bz2"), page("A", "unread"), page("B", "b"));
        List<String> titles = new ArrayList<>();

        new WikiDumpSource(List.of(file)).read(10, (title, body) -> titles.add(title));

        assertEquals(List.of("A", "B"), titles);
    }

    @Test
    void reportsBrokenFiles() throws IOException {
        Path notArchive = Files.writeString(dir.resolve("broken.bz2"), "not an archive");
        Path truncated = Files.writeString(dir.resolve("truncated.xml"), "<mediawiki><page><title>A</title><text>a");

        assertThrows(IOException.class, () -> read(new WikiDumpSource(List.of(notArchive)), 10));
        assertThrows(IOException.class, () -> read(new WikiDumpSource(List.of(truncated)), 10));
    }

    private static List<String> read(DocumentSource source, int limit) throws IOException {
        List<String> documents = new ArrayList<>();
        source.read(limit, (title, body) -> {
            StringWriter text = new StringWriter();
            body.transferTo(text);
            documents.add(title + "=" + text);
        });
        return documents;
    }

    private static String readElement(String content, int bufferSize) throws Exception {
        XMLStreamReader xml = XMLInputFactory.newDefaultFactory()
                .createXMLStreamReader(new StringReader("<text>" + content + "</text>"));
        xml.next();
        StringBuilder result = new StringBuilder();
        char[] buffer = new char[bufferSize];
        try (WikiDumpSource.ElementTextReader reader = new WikiDumpSource.ElementTextReader(xml)) {
            for (int read; (read = reader.read(buffer, 0, buffer.length)) != -1; ) result.append(buffer, 0, read);
        }
        return result.toString();
    }
}

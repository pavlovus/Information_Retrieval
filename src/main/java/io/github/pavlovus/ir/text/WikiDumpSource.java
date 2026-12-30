package io.github.pavlovus.ir.text;

import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Articles of MediaWiki XML dumps, {@code .xml} or {@code .xml.bz2}. A dump is parsed as a stream, so memory use
 * does not depend on its size. Redirects and service pages (templates, categories, ...) are skipped.
 */
public final class WikiDumpSource implements DocumentSource {
    private static final String ARTICLE_NAMESPACE = "0";

    private final List<Path> files;

    public WikiDumpSource(List<Path> files) { this.files = List.copyOf(files); }

    public static boolean isWikiDump(Path file) {
        String name = file.getFileName().toString();
        return name.endsWith(".xml") || name.endsWith(".bz2") || name.contains(".xml-p");
    }

    @Override
    public void read(int limit, DocumentConsumer consumer) throws IOException {
        int count = 0;
        for (Path file : files) {
            if (count == limit) return;
            try (InputStream in = open(file)) {
                count += readDump(in, limit - count, consumer);
            } catch (XMLStreamException e) { throw new IOException("Malformed dump " + file, e); }
        }
    }

    private static InputStream open(Path file) throws IOException {
        InputStream in = new BufferedInputStream(Files.newInputStream(file), 1 << 16);
        if (!file.getFileName().toString().endsWith(".bz2")) return in;
        try {
            // Multistream dumps are concatenated archives: without the flag only the first one is read
            return new BZip2CompressorInputStream(in, true);
        } catch (IOException e) {
            in.close();
            throw new IOException("Not a bzip2 archive: " + file, e);
        }
    }

    private static int readDump(InputStream in, int limit, DocumentConsumer consumer)
            throws XMLStreamException, IOException {
        XMLStreamReader xml = newFactory().createXMLStreamReader(in);
        int count = 0;
        String title = null;
        boolean article = false;

        while (count < limit && xml.hasNext()) {
            if (xml.next() != XMLStreamConstants.START_ELEMENT) continue;
            switch (xml.getLocalName()) {
                case "page" -> {
                    title = null;
                    article = true;
                }
                case "title" -> title = xml.getElementText();
                case "ns" -> article &= ARTICLE_NAMESPACE.equals(xml.getElementText());
                case "redirect" -> article = false;
                case "text" -> {
                    if (!article || title == null) continue;
                    consumer.accept(title, new ElementTextReader(xml));
                    count++;
                }
                default -> { }
            }
        }
        return count;
    }

    private static XMLInputFactory newFactory() {
        XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        // The JDK limits the total size of a document, and dumps are far above the limit
        factory.setProperty("http://www.oracle.com/xml/jaxp/properties/totalEntitySizeLimit", "0");
        factory.setProperty("http://www.oracle.com/xml/jaxp/properties/maxGeneralEntitySizeLimit", "0");
        return factory;
    }

    /** Text of the current element, without loading it as a whole. */
    static final class ElementTextReader extends Reader {
        private final XMLStreamReader xml;
        private char[] chunk = new char[0];
        private int position = 0;
        private int end = 0;
        private boolean finished = false;

        ElementTextReader(XMLStreamReader xml) { this.xml = xml; }

        @Override
        public int read(char[] buffer, int offset, int length) throws IOException {
            if (length == 0) return 0;
            if (position == end && !nextChunk()) return -1;

            int copied = Math.min(length, end - position);
            System.arraycopy(chunk, position, buffer, offset, copied);
            position += copied;
            return copied;
        }

        private boolean nextChunk() throws IOException {
            try {
                while (!finished && xml.hasNext()) {
                    int event = xml.next();
                    if (event == XMLStreamConstants.END_ELEMENT) finished = true;
                    else if (xml.isCharacters() && xml.getTextLength() > 0) {
                        chunk = xml.getTextCharacters();
                        position = xml.getTextStart();
                        end = position + xml.getTextLength();
                        return true;
                    }
                }
            } catch (XMLStreamException e) { throw new IOException("Malformed article text", e); }
            return false;
        }

        @Override
        public void close() {}
    }
}

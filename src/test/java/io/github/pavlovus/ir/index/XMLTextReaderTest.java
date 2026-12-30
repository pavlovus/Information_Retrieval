package io.github.pavlovus.ir.index;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamReader;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class XMLTextReaderTest {
    @ParameterizedTest
    @ValueSource(ints = {1, 7, 512, 100_000})
    void returnsWholeTextWhateverTheBufferSize(int bufferSize) throws Exception {
        String text = IntStream.range(0, 20_000).mapToObj(i -> "w" + i).collect(Collectors.joining(" "));

        assertEquals(text, readAll(text, bufferSize));
    }

    @Test
    void decodesEntitiesAndCdata() throws Exception {
        assertEquals("a & b <ref> c", readAll("a &amp; b &lt;ref&gt;<![CDATA[ c]]>", 3));
    }

    private static String readAll(String xmlText, int bufferSize) throws Exception {
        XMLStreamReader xml = XMLInputFactory.newInstance()
                .createXMLStreamReader(new StringReader("<text>" + xmlText + "</text>"));
        xml.next();
        return drain(new InvertedIndexWithSPIMI.XMLTextReader(xml), bufferSize);
    }

    private static String drain(Reader reader, int bufferSize) throws IOException {
        StringBuilder result = new StringBuilder();
        char[] buffer = new char[bufferSize];
        for (int read; (read = reader.read(buffer, 0, buffer.length)) != -1; ) result.append(buffer, 0, read);
        return result.toString();
    }
}

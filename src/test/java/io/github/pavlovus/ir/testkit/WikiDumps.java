package io.github.pavlovus.ir.testkit;

import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Writes tiny MediaWiki dumps so that tests do not depend on downloaded data. */
public final class WikiDumps {
    public record Page(String title, String text) {}

    private WikiDumps() {}

    public static Page page(String title, String text) { return new Page(title, text); }

    public static Path write(Path file, Page... pages) throws IOException {
        StringBuilder xml = new StringBuilder("<mediawiki>\n");
        for (Page page : pages)
            xml.append("<page><title>").append(escape(page.title())).append("</title><ns>0</ns><revision><text>")
                    .append(escape(page.text())).append("</text></revision></page>\n");
        return compress(file, xml.append("</mediawiki>").toString());
    }

    public static Path compress(Path file, String content) throws IOException {
        try (OutputStream out = new BZip2CompressorOutputStream(Files.newOutputStream(file))) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        }
        return file;
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}

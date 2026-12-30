package io.github.pavlovus.ir.text;

import org.apache.tika.Tika;
import org.apache.tika.exception.TikaException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/** Text files (txt, html, pdf, fb2, epub) of a directory tree. Files without readable text are skipped with a warning. */
public final class FileSource implements DocumentSource {
    private static final Logger LOG = LoggerFactory.getLogger(FileSource.class);

    private final List<Path> files;
    private final Tika tika = new Tika();

    public FileSource(Path root) throws IOException {
        files = listFiles(root);
        tika.setMaxStringLength(-1); // the default silently cuts everything after 100 000 characters
    }

    /** Regular files under the root in a stable order; hidden files are ignored. */
    public static List<Path> listFiles(Path root) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(Files::isRegularFile)
                    .filter(file -> !file.getFileName().toString().startsWith("."))
                    .sorted().toList();
        }
    }

    @Override
    public void read(int limit, DocumentConsumer consumer) throws IOException {
        int count = 0;
        for (Path file : files) {
            if (count == limit) return;

            String text;
            try {
                text = tika.parseToString(file);
            } catch (IOException | TikaException e) {
                LOG.warn("Skipping unreadable file {}: {}", file, e.toString());
                continue;
            }
            if (text.isBlank()) {
                LOG.warn("Skipping {}: no text found, the format may be unsupported", file);
                continue;
            }
            consumer.accept(file.getFileName().toString(), new StringReader(text));
            count++;
        }
    }
}

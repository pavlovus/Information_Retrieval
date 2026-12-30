package io.github.pavlovus.ir.testkit;

import io.github.pavlovus.ir.index.Index;
import io.github.pavlovus.ir.index.SpimiIndexer;
import io.github.pavlovus.ir.text.DocumentSource;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

/** Test documents that live in memory. */
public final class Documents {
    public record Doc(String title, String body) {}

    private Documents() {}

    public static Doc doc(String title, String body) { return new Doc(title, body); }

    public static DocumentSource source(List<Doc> documents) {
        return (limit, consumer) -> {
            for (Doc document : documents.subList(0, Math.min(limit, documents.size())))
                consumer.accept(document.title(), new StringReader(document.body()));
        };
    }

    public static Index index(Path directory, Doc... documents) throws IOException {
        return index(directory, List.of(documents), SpimiIndexer.DEFAULT_BLOCK_SIZE);
    }

    public static Index index(Path directory, List<Doc> documents, long blockSize) throws IOException {
        SpimiIndexer.build(source(documents), directory, Integer.MAX_VALUE, blockSize);
        return Index.open(directory);
    }

    /** Documents of random words with a skewed distribution: small numbers are frequent, large ones are rare. */
    public static List<Doc> random(int count, int maxLength, int vocabulary, long seed) {
        Random random = new Random(seed);
        return IntStream.range(0, count).mapToObj(i ->
                doc(words(random, 1 + random.nextInt(3), vocabulary), words(random, random.nextInt(maxLength + 1), vocabulary)))
                .toList();
    }

    public static String words(Random random, int count, int vocabulary) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < count; i++) text.append(word(random, vocabulary)).append(' ');
        return text.toString().trim();
    }

    public static String word(Random random, int vocabulary) {
        return "w" + (int) (vocabulary * Math.pow(random.nextDouble(), 3)) + "q";
    }
}

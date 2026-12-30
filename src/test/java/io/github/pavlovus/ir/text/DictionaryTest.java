package io.github.pavlovus.ir.text;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DictionaryTest {
    @Test
    void collectsDistinctSortedTerms(@TempDir Path dir) throws IOException {
        Dictionary dictionary = new Dictionary(new DocumentCollection(List.of(
                new DocumentCollection.Document("1", "zebra apple"), new DocumentCollection.Document("2", "the apples"))),
                Tokenizer.english());
        dictionary.save(dir.resolve("terms.txt"));

        assertEquals(List.of("appl", "zebra"), List.copyOf(dictionary.terms()));
        assertEquals(2, dictionary.size());
        assertEquals(3, dictionary.tokenCount());
        assertEquals(List.of("appl", "zebra"), Files.readAllLines(dir.resolve("terms.txt")));
    }
}

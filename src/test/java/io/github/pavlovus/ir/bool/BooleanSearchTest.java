package io.github.pavlovus.ir.bool;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import io.github.pavlovus.ir.text.DocumentCollection;
import io.github.pavlovus.ir.text.DocumentCollection.Document;
import io.github.pavlovus.ir.text.Tokenizer;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Runs every query on both the inverted index and the incidence matrix: they must agree. */
class BooleanSearchTest {
    private InvertedIndex index;
    private TermDocumentMatrix matrix;

    @BeforeEach
    void setUp(@TempDir Path dir) throws IOException {
        DocumentCollection collection = new DocumentCollection(List.of(
                new Document("0", "The runner was running"),
                new Document("1", "alpha beta gamma"),
                new Document("2", "alpha gamma"),
                new Document("3", "delta state-of-the-art")));
        index = new InvertedIndex(collection, Tokenizer.english(), dir.resolve("postings.bin"));
        matrix = new TermDocumentMatrix(collection, Tokenizer.english());
    }

    @ParameterizedTest
    @CsvSource({
            "alpha, 1 2",
            "RUNS, 0",
            "alpha beta, 1",
            "alpha AND NOT beta, 2",
            "NOT alpha, 0 3",
            "NOT NOT alpha, 1 2",
            "beta OR NOT alpha, 0 1 3",
            "delta OR alpha AND beta, 1 3",
            "alpha AND beta OR delta, 1 3",
            "(delta OR alpha) AND gamma, 1 2",
            "NOT (alpha OR delta), 0",
            "alpha and unknownword, ''",
            "alpha or unknownword, 1 2",
            "the AND alpha, 1 2",
            "NOT the alpha, 1 2",
            "state-of-the-art, 3",
            "the, ''",
            "'', ''"})
    void evaluatesQueries(String query, String expected) {
        assertEquals(expected, String.join(" ", index.search(query)));
        assertEquals(expected, String.join(" ", matrix.search(query)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"alpha AND", "OR alpha", "(alpha", "alpha)", "()", "NOT", "alpha AND OR beta"})
    void rejectsMalformedQueries(String query) {
        assertThrows(IllegalArgumentException.class, () -> index.search(query));
    }

    @Test
    void combinesPostingLists() {
        int[] a = {0, 2, 4}, b = {1, 2, 5}, empty = {};

        assertArrayEquals(new int[]{2}, PostingLists.and(a, b));
        assertArrayEquals(new int[]{0, 1, 2, 4, 5}, PostingLists.or(a, b));
        assertArrayEquals(new int[]{1, 3, 5}, PostingLists.not(a, 6));
        assertArrayEquals(empty, PostingLists.and(a, empty));
        assertArrayEquals(a, PostingLists.or(empty, a));
    }
}

package io.github.pavlovus.ir.positional;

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

class PhraseSearchTest {
    private PositionalIndex positional;
    private BiwordIndex biword;

    @BeforeEach
    void setUp(@TempDir Path dir) throws IOException {
        DocumentCollection collection = new DocumentCollection(List.of(
                new Document("0", "The Merry Wives of Windsor"),
                new Document("1", "merry people, wives and Windsor"),
                new Document("2", "alpha x1 x2 x3 x4 beta gamma"),
                new Document("3", "red green, then green blue")));
        positional = new PositionalIndex(collection, Tokenizer.english(), dir.resolve("positional.bin"));
        biword = new BiwordIndex(collection, Tokenizer.english(), dir.resolve("biword.bin"));
    }

    @ParameterizedTest
    @CsvSource({
            "merry wives, 0",
            "wives of windsor, 0 1",
            "wives windsor, ''",
            "windsor, 0 1",
            "red green blue, ''",
            "merry unknownword, ''",
            "the, ''"})
    void findsExactPhrases(String phrase, String expected) {
        assertEquals(expected, String.join(" ", positional.phraseSearch(phrase)));
    }

    @Test
    void biwordsApproximateLongPhrases() {
        assertEquals(List.of("0"), biword.phraseSearch("merry wives of windsor"));
        assertEquals(List.of("3"), biword.phraseSearch("red green blue"), "known false positive");
        assertThrows(IllegalArgumentException.class, () -> biword.phraseSearch("the windsor"));
    }

    @ParameterizedTest
    @CsvSource({
            "merry /3 windsor, 0",
            "merry /4 windsor, 0 1",
            "windsor /4 merry, 0 1",
            "alpha /1 x1 /9 gamma, 2",
            "alpha /9 beta /1 gamma, 2",
            "alpha /4 beta, ''",
            "alpha /5 beta, 2",
            "wives of windsor, 0 1",
            "merry wives, 0",
            "alpha /9 alpha, ''",
            "green /3 green, 3",
            "alpha, 2"})
    void limitsDistanceBetweenNeighbours(String query, String expected) {
        assertEquals(expected, String.join(" ", positional.proximitySearch(query)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/3 alpha", "alpha /3", "alpha /3 /4 beta", "alpha /0 beta"})
    void rejectsMisplacedOperators(String query) {
        assertThrows(IllegalArgumentException.class, () -> positional.proximitySearch(query));
    }

    @Test
    void nearKeepsEveryPositionThatCanContinueTheChain() {
        assertArrayEquals(new int[]{2, 3}, PositionMatcher.near(new int[]{1}, new int[]{2, 3, 9}, 2));
        assertArrayEquals(new int[]{5}, PositionMatcher.following(new int[]{1, 3}, new int[]{4, 5}, 2));
    }
}

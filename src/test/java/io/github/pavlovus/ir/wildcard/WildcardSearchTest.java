package io.github.pavlovus.ir.wildcard;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import io.github.pavlovus.ir.compression.CompressedDictionary;

import java.util.List;
import java.util.Random;
import java.util.TreeSet;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The three indexes are interchangeable, so each test runs on all of them. */
class WildcardSearchTest {
    private static List<WildcardIndex> indexes(TreeSet<String> vocabulary) {
        return List.of(new TrieWildcardIndex(vocabulary), new PermutermIndex(vocabulary),
                new TrigramIndex(CompressedDictionary.of(vocabulary)));
    }

    @ParameterizedTest
    @CsvSource({
            "de*, demon",
            "*mon, demon lemon",
            "d*mon, demon",
            "*mon*, demon lemon monday",
            "*e*o*, demon lemon",
            "m*d*y, monday",
            "a*a, aba",
            "*a*, a aba monday",
            "**, 1.0 a aba c(+ demon lemon monday кіт",
            "1.*, 1.0",
            "c(*, c(+",
            "к*т, кіт",
            "я*, ''",
            "demon, demon",
            "unknown, ''"})
    void findsTerms(String pattern, String expected) {
        TreeSet<String> vocabulary =
                new TreeSet<>(List.of("demon", "lemon", "monday", "a", "aba", "c(+", "1.0", "кіт"));

        for (WildcardIndex index : indexes(vocabulary))
            assertEquals(expected, String.join(" ", index.search(pattern)), index.getClass().getSimpleName());
    }

    @Test
    void agreesWithRegularExpressions() {
        Random random = new Random(1);
        TreeSet<String> vocabulary = new TreeSet<>();
        while (vocabulary.size() < 500) vocabulary.add(randomWord(random, "abc", 1 + random.nextInt(8)));
        List<WildcardIndex> indexes = indexes(vocabulary);

        for (int i = 0; i < 1000; i++) {
            String pattern = randomWord(random, "abc**", 1 + random.nextInt(6));
            Pattern regex = Pattern.compile(pattern.replace("*", ".*"));
            List<String> expected = vocabulary.stream().filter(term -> regex.matcher(term).matches()).toList();

            for (WildcardIndex index : indexes)
                assertEquals(expected, index.search(pattern), index.getClass().getSimpleName() + " " + pattern);
        }
    }

    @Test
    void trieDistinguishesKeysFromPrefixes() {
        Trie trie = new Trie();
        trie.add("term");
        trie.add("term");

        assertEquals(1, trie.size());
        assertTrue(trie.contains("term"));
        assertFalse(trie.contains("ter"));
    }

    private static String randomWord(Random random, String alphabet, int length) {
        StringBuilder word = new StringBuilder();
        for (int i = 0; i < length; i++) word.append(alphabet.charAt(random.nextInt(alphabet.length())));
        return word.toString();
    }
}

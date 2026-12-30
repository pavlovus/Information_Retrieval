package io.github.pavlovus.ir.compression;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompressedDictionaryTest {
    @ParameterizedTest
    @ValueSource(ints = {0, 1, 3, 4, 5, 8, 1001})
    void findsEveryTermAndNothingElse(int size) {
        Random random = new Random(size);
        TreeSet<String> terms = new TreeSet<>();
        while (terms.size() < size) terms.add(Integer.toString(random.nextInt(1_000_000), 36));

        assertRoundTrip(new ArrayList<>(terms));
    }

    @Test
    void supportsLongAndNonLatinTerms() {
        assertRoundTrip(new ArrayList<>(new TreeSet<>(List.of("a", "q".repeat(255), "q".repeat(255) + "z", "ภ".repeat(255),
                "київ", "кит", "кіт", "мова", "😀", "😁", "ﬀ"))));
    }

    @Test
    void survivesSerialization() throws IOException {
        List<String> terms = List.of("alpha", "beta", "gamma", "gammas", "кіт");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        CompressedDictionary.of(terms).writeTo(new DataOutputStream(bytes));

        CompressedDictionary restored =
                CompressedDictionary.readFrom(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));

        assertEquals(terms, toList(restored));
        assertEquals(4, restored.indexOf("кіт"));
    }

    @Test
    void sharesCommonPrefixes() {
        CompressedDictionary dictionary =
                CompressedDictionary.of(List.of("automata", "automate", "automatic", "automation"));

        // 1+7 for "automat", then 1+1, 1+1, 1+2, 1+3 for the suffixes, and one block pointer
        assertEquals(19 + Integer.BYTES, dictionary.sizeInBytes());
    }

    @Test
    void rejectsUnsortedAndDuplicateTerms() {
        assertThrows(IllegalArgumentException.class, () -> CompressedDictionary.of(List.of("b", "a")));
        assertThrows(IllegalArgumentException.class, () -> CompressedDictionary.of(List.of("a", "a")));
    }

    private static void assertRoundTrip(List<String> terms) {
        CompressedDictionary dictionary = CompressedDictionary.of(terms);

        assertEquals(terms.size(), dictionary.size());
        assertEquals(terms, toList(dictionary));
        for (int i = 0; i < terms.size(); i++) {
            assertEquals(terms.get(i), dictionary.term(i));
            assertEquals(i, dictionary.indexOf(terms.get(i)));
            assertEquals(-1, dictionary.indexOf(terms.get(i) + "~"));
        }
        assertEquals(-1, dictionary.indexOf(""));
        assertTrue(dictionary.sizeInBytes() >= 0);
    }

    private static List<String> toList(Iterable<String> terms) {
        List<String> result = new ArrayList<>();
        terms.forEach(result::add);
        return result;
    }
}

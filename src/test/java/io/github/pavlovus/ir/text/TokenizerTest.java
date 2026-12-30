package io.github.pavlovus.ir.text;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TokenizerTest {
    private final Tokenizer tokenizer = Tokenizer.english();

    @Test
    void lowercasesStemsAndRemovesStopWords() {
        assertEquals(List.of("runner", "run", "citi"), tokenizer.terms("The Runner was RUNNING to cities"));
    }

    @Test
    void keepsHolesOfRemovedStopWords() {
        assertEquals(Map.of("wive", List.of(0), "windsor", List.of(2, 3)), tokenizer.positions("wives of Windsor Windsor"));
    }

    @Test
    void handlesTextWithoutTerms() { assertEquals(List.of(), tokenizer.tokenize(" the , . ")); }
}

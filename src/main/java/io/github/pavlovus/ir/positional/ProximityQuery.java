package io.github.pavlovus.ir.positional;

import io.github.pavlovus.ir.text.Tokenizer;

import java.util.ArrayList;
import java.util.List;

/**
 * Words with the largest allowed distance between neighbours: {@code merry /3 windsor}.
 * Without an operator the distance is 1. The order of two neighbours in the text does not matter.
 *
 * @param distances {@code distances.get(i)} is the limit between terms {@code i} and {@code i + 1}
 */
public record ProximityQuery(List<String> terms, List<Integer> distances) {
    public static ProximityQuery parse(String query, Tokenizer tokenizer) {
        List<String> terms = new ArrayList<>();
        List<Integer> distances = new ArrayList<>();
        int distance = 0;
        Integer operator = null;
        boolean wordSeen = false;

        for (String word : query.trim().split("\\s+")) {
            if (word.matches("/\\d+")) {
                if (!wordSeen || operator != null) throw new IllegalArgumentException(word + " must stand between two words");
                operator = Integer.valueOf(word.substring(1));
                if (operator == 0) throw new IllegalArgumentException("Distance must be positive: " + word);
                continue;
            }

            // Stop words are not indexed: their distances add up to the next indexed word.
            distance = Math.addExact(distance, operator == null ? 1 : operator);
            operator = null;
            wordSeen = true;

            int previousPosition = -1;
            for (Tokenizer.Token token : tokenizer.tokenize(word)) {
                if (previousPosition >= 0) distance = token.position() - previousPosition;
                if (!terms.isEmpty()) distances.add(distance);
                terms.add(token.term());
                previousPosition = token.position();
                distance = 0;
            }
        }

        if (operator != null) throw new IllegalArgumentException("/" + operator + " must stand between two words");
        return new ProximityQuery(List.copyOf(terms), List.copyOf(distances));
    }
}

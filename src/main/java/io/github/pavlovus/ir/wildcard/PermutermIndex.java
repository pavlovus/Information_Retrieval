package io.github.pavlovus.ir.wildcard;

import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;

/**
 * Trie of all rotations of every term with an end marker: {@code hello$, ello$h, llo$he, ...}. A pattern
 * {@code X*Y} becomes a single prefix lookup of {@code Y$X}. Fast, but takes a node per character of every rotation.
 */
public final class PermutermIndex implements WildcardIndex {
    private static final char END = '\0';

    private final Trie rotations = new Trie();

    public PermutermIndex(Iterable<String> vocabulary) {
        for (String term : vocabulary) {
            String marked = term + END;
            for (int i = 0; i < marked.length(); i++) rotations.add(marked.substring(i) + marked.substring(0, i));
        }
    }

    @Override
    public List<String> search(String query) {
        WildcardPattern pattern = new WildcardPattern(query);
        if (pattern.isLiteral()) return rotations.contains(query + END) ? List.of(query) : List.of();

        TreeSet<String> found = new TreeSet<>();
        for (String rotation : rotations.keysWithPrefix(lookupKey(pattern))) {
            int end = rotation.indexOf(END);
            String term = rotation.substring(end + 1) + rotation.substring(0, end);
            if (pattern.matches(term)) found.add(term);
        }
        return List.copyOf(found);
    }

    private static String lookupKey(WildcardPattern pattern) {
        if (!pattern.prefix().isEmpty() || !pattern.suffix().isEmpty()) return pattern.suffix() + END + pattern.prefix();

        // *X*Y*: any rotation can start with an inner part, the longest one is the most selective
        String longest = pattern.parts().stream().max(Comparator.comparingInt(String::length)).orElseThrow();
        return longest.isEmpty() ? String.valueOf(END) : longest;
    }
}

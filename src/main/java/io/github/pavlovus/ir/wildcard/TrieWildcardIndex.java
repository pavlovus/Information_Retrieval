package io.github.pavlovus.ir.wildcard;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A trie of terms and a trie of reversed terms: {@code pre*} is a walk in the first, {@code *suf} in the second,
 * {@code pre*suf} is their intersection. Patterns open at both ends have to scan the whole vocabulary.
 */
public final class TrieWildcardIndex implements WildcardIndex {
    private final Trie prefixes = new Trie();
    private final Trie suffixes = new Trie();

    public TrieWildcardIndex(Iterable<String> vocabulary) {
        for (String term : vocabulary) {
            prefixes.add(term);
            suffixes.add(reverse(term));
        }
    }

    @Override
    public List<String> search(String query) {
        WildcardPattern pattern = new WildcardPattern(query);
        if (pattern.isLiteral()) return prefixes.contains(query) ? List.of(query) : List.of();

        if (pattern.suffix().isEmpty())
            return prefixes.keysWithPrefix(pattern.prefix()).stream().filter(pattern::matches).toList();

        List<String> withSuffix = suffixes.keysWithPrefix(reverse(pattern.suffix())).stream()
                .map(TrieWildcardIndex::reverse).filter(pattern::matches).sorted().toList();
        if (pattern.prefix().isEmpty()) return withSuffix;

        Set<String> withPrefix = new HashSet<>(prefixes.keysWithPrefix(pattern.prefix()));
        return withSuffix.stream().filter(withPrefix::contains).toList();
    }

    private static String reverse(String term) { return new StringBuilder(term).reverse().toString(); }
}

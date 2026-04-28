package practice4;

import java.util.List;
import java.util.Set;

public class TrieWildcardIndex {
    private final Trie prefixTrie;
    private final Trie reverseTrie;

    public TrieWildcardIndex(Set<String> vocabulary) {
        prefixTrie = new Trie();
        reverseTrie = new Trie();
        for (String term : vocabulary) {
            prefixTrie.add(term);
            reverseTrie.add(new StringBuilder(term).reverse().toString());
        }
    }

    public List<String> search(String query) {
        if (query == null) throw new IllegalArgumentException("Argument to search() is null");
        if(query.endsWith("*")) return prefixTrie.keysWithPrefix(query.substring(0, query.length() -1));
        if(query.startsWith("*")) {
            List<String> reversed = reverseTrie.keysWithPrefix(new StringBuilder(query.substring(1)).reverse().toString());
            return reversed.stream().map(s -> new StringBuilder(s).reverse().toString()).toList();
        }
        if(query.contains("*")) {
            int  start = query.indexOf("*");
            List<String> prefixes = prefixTrie.keysWithPrefix(query.substring(0, start));
            List<String> suffixes = reverseTrie.keysWithPrefix(new StringBuilder(query.substring(start + 1)).reverse().toString())
                    .stream().map(s -> new StringBuilder(s).reverse().toString()).toList();
            return prefixes.stream().filter(suffixes::contains).toList();
        }
        return List.of(query);
    }
}
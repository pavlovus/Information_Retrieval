package practice4;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class PermutationWildcardIndex {
    private final Trie prefixTrie;

    public PermutationWildcardIndex(Set<String> vocabulary) {
        prefixTrie = new Trie();
        for (String term : vocabulary) addPermutations(term);
    }

    private void addPermutations(String term) {
        term = term.concat(" ");
        int length = term.length();

        for (int i = 0; i < length; i++) {
            char ch = term.charAt(0);
            term = term.substring(1) + ch;
            prefixTrie.add(term);
        }
    }

    public List<String> search(String query) {
        if (query == null) throw new IllegalArgumentException("Argument to search() is null");
        if(query.contains("*")) {
            List<String> result = new ArrayList<>();
            for(String s : prefixTrie.keysWithPrefix(getPermutation(query))) result.add(getWordFromPermutation(s));
            return result;
        }
        return List.of(query);
    }

    private String getWordFromPermutation(String permutation) {
        int length = permutation.length();

        for (int i = 0; i < length; i++) {
            char ch = permutation.charAt(length - 1);
            permutation = ch + permutation.substring(0, length - 1);
            if(permutation.endsWith(" ")) return permutation.substring(0, length - 1);
        }

        return null;
    }

    private String getPermutation(String query) {
        query = query.concat(" ");
        int length = query.length();

        for (int i = 0; i < length; i++) {
            char ch = query.charAt(0);
            query = query.substring(1) + ch;
            if(query.endsWith("*")) return query.substring(0, length - 1);
        }

        return null;
    }
}
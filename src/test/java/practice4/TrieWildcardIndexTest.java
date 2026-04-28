package practice4;

import practice2.InvertedIndex;

import java.io.File;

public class TrieWildcardIndexTest {
    public static void main(String[] args) {
        InvertedIndex invertedIndex = new InvertedIndex(new File("src/test/resources/txt"), new File("src/test/java/practice4/list.bin"));
        TrieWildcardIndex trieWildcardIndex = new TrieWildcardIndex(invertedIndex.getDictionary().keySet());
        System.out.println(trieWildcardIndex.search("de*"));
        System.out.println(trieWildcardIndex.search("*mon"));
        System.out.println(trieWildcardIndex.search("d*mon"));
    }
}
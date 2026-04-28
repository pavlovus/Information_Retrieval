package practice4;

import practice2.InvertedIndex;

import java.io.File;

public class PermutationWildcardIndexTest {
    public static void main(String[] args) {
        InvertedIndex invertedIndex = new InvertedIndex(new File("src/test/resources/txt"), new File("src/test/java/practice4/list.bin"));
        PermutationWildcardIndex permutationWildcardIndex = new PermutationWildcardIndex(invertedIndex.getDictionary().keySet());
        System.out.println(permutationWildcardIndex.search("de*"));
        System.out.println(permutationWildcardIndex.search("*mon"));
        System.out.println(permutationWildcardIndex.search("d*mon"));
    }
}
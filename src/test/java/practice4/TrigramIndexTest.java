package practice4;

import practice2.InvertedIndex;

import java.io.File;
import java.io.IOException;

public class TrigramIndexTest {
    public static void main(String[] args) throws IOException {
        InvertedIndex invertedIndex = new InvertedIndex(new File("src/test/resources/txt"), new File("src/test/java/practice4/list.bin"));
        TrigramIndex trigramIndex = new TrigramIndex(invertedIndex.getDictionary().keySet(), new File("src/test/java/practice4/trigrams.bin"));
        System.out.println(trigramIndex.search("de*"));
        System.out.println(trigramIndex.search("*mon"));
        System.out.println(trigramIndex.search("d*mon"));
    }
}

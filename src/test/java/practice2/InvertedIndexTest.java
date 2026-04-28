package practice2;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;

public class InvertedIndexTest {
    public static void main(String[] args) throws IOException {
        InvertedIndex invertedIndex = new InvertedIndex(new File("src/test/resources/txt"), new File("src/test/java/practice2/list.bin"));
        System.out.println(Arrays.toString(invertedIndex.booleanSearch("0 AND 1 OR 1,000 NOT 10")));
    }
}
package practice3;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;

public class CoordinatedInvertedIndexTest {
    public static void main(String[] args) throws IOException {
        CoordinatedInvertedIndex coordinatedInvertedIndex = new CoordinatedInvertedIndex(new File("src/test/resources/txt"), new File("src/test/java/practice3/list.bin"));
        System.out.println(Arrays.toString(coordinatedInvertedIndex.phraseSearch("ANTONY AND CLEOPATRA")));
        System.out.println(Arrays.toString(coordinatedInvertedIndex.proximitySearch("MERRY /3 WINDSOR")));
    }
}

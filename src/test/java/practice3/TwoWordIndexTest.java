package practice3;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;

public class TwoWordIndexTest {
    public static void main(String[] args) throws IOException {
        TwoWordIndex twoWordIndex = new TwoWordIndex(new File("src/test/resources/txt"), new File("src/test/java/practice3/list.bin"));
        System.out.println(Arrays.toString(twoWordIndex.phraseSearch("ANTONY AND CLEOPATRA")));
        System.out.println(Arrays.toString(twoWordIndex.phraseSearch("THE MERRY WIVES OF WINDSOR")));
    }
}

package practice5;

import java.io.File;

public class SPIMITest {
    public static void main(String[] args) {
        InvertedIndexWithSPIMI spimi = new InvertedIndexWithSPIMI(new File("src/test/resources/enwiki-latest-pages-articles1.xml-p1p41242.bz2"),
                new File("src/test/java/practice5/spimiList.bin"),
                new File("src/test/java/practice5/spimiBlocks"),
                new File("src/test/java/practice5/spimiTitles.bin"));
        System.out.println(spimi.getPostings("cape"));
    }
}

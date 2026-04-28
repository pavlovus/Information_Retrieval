package practice7;

import java.io.File;
import java.util.Scanner;

public class InvertedIndexWithRankedSearchTest {
    public static void main(String[] args) {
        InvertedIndexWithRankedSearch index = new InvertedIndexWithRankedSearch(new File("src/test/resources/enwiki-latest-pages-articles1.xml-p1p41242.bz2"),
                new File("src/test/java/practice7/spimiList.bin"),
                new File("src/test/java/practice7/spimiBlocks"),
                new File("src/test/java/practice7/spimiTitles.bin"));
        Scanner scanner = new Scanner(System.in);
        while (true) {
            System.out.println("Enter your query: ");
            System.out.println(index.rankedSearch(scanner.nextLine()));
        }
    }
}

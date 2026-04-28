package practice8;

import java.io.File;
import java.util.Scanner;

public class InvertedIndexWithClusterPruningTest {
    public static void main(String[] args) {
        InvertedIndexWithClusterPruning index = new InvertedIndexWithClusterPruning(new File("src/test/resources/enwiki-latest-pages-articles1.xml-p1p41242.bz2"),
                new File("src/test/java/practice8/spimiList.bin"),
                new File("src/test/java/practice8/spimiBlocks"),
                new File("src/test/java/practice8/spimiTitles.bin"));
        Scanner scanner = new Scanner(System.in);
        while (true) {
            System.out.println("Enter your query: ");
            System.out.println(index.rankedSearch(scanner.nextLine()));
        }
    }
}

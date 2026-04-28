package practice6;

import java.io.File;
import java.util.Scanner;

public class CompressedInvertedIndexTest {
    public static void main(String[] args) {
        CompressedInvertedIndex civ = new CompressedInvertedIndex(new File("src/test/resources/enwiki-latest-pages-articles1.xml-p1p41242.bz2"),
                new File("src/test/java/practice6/spimiList.bin"),
                new File("src/test/java/practice6/spimiBlocks"),
                new File("src/test/java/practice6/spimiTitles.bin"));
        Scanner scanner = new Scanner(System.in);
        while (true) {
            System.out.println("Enter your query: ");
            System.out.println(civ.booleanSearch(scanner.nextLine()));
        }
    }
}
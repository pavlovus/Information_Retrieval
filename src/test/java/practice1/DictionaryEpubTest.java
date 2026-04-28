package practice1;

import java.io.File;
import java.io.IOException;

public class DictionaryEpubTest {
    public static void main(String[] args) throws IOException {
        File epubDirectory = new File("src/test/resources/epub");

        Dictionary dictionary = new Dictionary(epubDirectory);
        System.out.println(dictionary.getSizeOfCollection());
        System.out.println(dictionary.getNumOfWords());
        System.out.println(dictionary.getSizeOfDictionary());
        dictionary.saveDictionaryToTextFile(new File("src/test/java/practice1/result.txt"));
    }
}
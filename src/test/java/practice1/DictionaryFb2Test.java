package practice1;

import java.io.File;
import java.io.IOException;

public class DictionaryFb2Test {
    public static void main(String[] args) throws IOException {
        File fb2Directory = new File("src/test/resources/fb2");

        Dictionary dictionary = new Dictionary(fb2Directory);
        System.out.println(dictionary.getSizeOfCollection());
        System.out.println(dictionary.getNumOfWords());
        System.out.println(dictionary.getSizeOfDictionary());
        dictionary.saveDictionaryToTextFile(new File("src/test/java/practice1/result.txt"));
    }
}
package practice1;

import java.io.File;
import java.io.IOException;

public class DictionaryTxtTest {
    public static void main(String[] args) throws IOException {
        File txtDirectory = new File("src/test/resources/txt");

        Dictionary dictionary = new Dictionary(txtDirectory);
        System.out.println(dictionary.getSizeOfCollection());
        System.out.println(dictionary.getNumOfWords());
        System.out.println(dictionary.getSizeOfDictionary());
        dictionary.saveDictionaryToTextFile(new File("src/test/java/practice1/result.txt"));
    }
}
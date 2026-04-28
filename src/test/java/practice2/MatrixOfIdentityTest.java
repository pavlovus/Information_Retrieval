package practice2;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;

public class MatrixOfIdentityTest {
    public static void main(String[] args) throws IOException {
        File txtDirectory = new File("src/test/resources/txt");

        MatrixOfIdentity  matrix = new MatrixOfIdentity(txtDirectory);
        System.out.println(Arrays.deepToString(matrix.getMatrixOfIdentity()));
        System.out.println(Arrays.toString(matrix.booleanSearch("0 AND 1 OR 1,000 NOT 10")));
    }
}
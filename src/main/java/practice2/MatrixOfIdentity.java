package practice2;

import org.apache.lucene.analysis.en.EnglishAnalyzer;
import org.apache.tika.exception.TikaException;
import practice1.Dictionary;
import practice1.Dictionary.Tokenizer;
import practice1.Dictionary.TextExtractor;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class MatrixOfIdentity {
    private final List<File> files;
    private final BitSet[] matrix;
    private final String[] termToRow;

    public MatrixOfIdentity(File startFile) {
        Dictionary dict = new Dictionary(startFile);
        files = dict.getFiles();

        matrix = new BitSet[dict.getSizeOfDictionary()];
        for (int i = 0; i < dict.getSizeOfDictionary(); i++) matrix[i] = new BitSet(dict.getNumOfDocs());

        termToRow = dict.getDictionary().toArray(new String[0]);
        fillInTheMatrix();
    }

    private void fillInTheMatrix() {
        for(int docId = 0; docId < files.size(); docId++) {
            Tokenizer t = new Tokenizer(new EnglishAnalyzer());
            try {
                Set<String> tokens = t.tokenizeUnique(TextExtractor.extractText(files.get(docId)));

                for (String token : tokens) getRow(token).set(docId);
            } catch (IOException | TikaException e) {
                System.err.println("Error while filling in matrix");
            }
        }
    }

    private BitSet search(String query) {
        String[] tokens = query.toLowerCase().trim().split("\\s+");
        BitSet result = null;
        String pendingOp = "and";

        for (int i = 0; i < tokens.length; i++) {
            String token = tokens[i];
            BitSet termSet;

            if ("and".equals(token) || "or".equals(token)) {
                pendingOp = token;
                continue;
            }

            boolean negate = false;
            if ("not".equals(token) && i + 1 < tokens.length) {
                negate = true;
                i++;
                token = tokens[i];
                pendingOp = "and";
            }

            termSet = (BitSet) getRow(token).clone();
            if (negate) termSet.flip(0, files.size());

            if (result == null) result = termSet;
            else if ("and".equals(pendingOp)) result.and(termSet);
            else result.or(termSet);
        }

        return result == null ? new BitSet(files.size()) : result;
    }

    public String[] booleanSearch(String query) {
        BitSet bitResult = search(query);
        String[] result  = new String[bitResult.cardinality()];
        int idx = 0;
        for (int docId = bitResult.nextSetBit(0);
             docId >= 0;
             docId = bitResult.nextSetBit(docId + 1)) {

            result[idx++] = files.get(docId).getName();
        }

        return result;
    }

    private BitSet getRow(String term) {
        int row = Arrays.binarySearch(termToRow, term);
        if (row >= 0) return matrix[row];
        else return new BitSet(files.size());
    }
    public BitSet[] getMatrixOfIdentity() { return matrix; }
}
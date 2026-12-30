package io.github.pavlovus.ir.bool;

import io.github.pavlovus.ir.text.DocumentCollection;
import io.github.pavlovus.ir.text.Tokenizer;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SortedSet;

/** Classic inverted index: the dictionary is in memory, postings are on disk. */
public final class InvertedIndex implements BooleanQuery.Algebra<int[]> {
    private final DocumentCollection collection;
    private final Tokenizer tokenizer;
    private final SortedPostingsFile postings;

    public InvertedIndex(DocumentCollection collection, Tokenizer tokenizer, Path postingsFile) throws IOException {
        this.collection = collection;
        this.tokenizer = tokenizer;

        List<SortedPostingsFile.TermPosting> pairs = new ArrayList<>();
        for (int docId = 0; docId < collection.size(); docId++)
            for (String term : tokenizer.positions(collection.documents().get(docId).text()).keySet())
                pairs.add(new SortedPostingsFile.TermPosting(term, docId));
        postings = new SortedPostingsFile(pairs, postingsFile);
    }

    public SortedSet<String> terms() { return postings.terms(); }

    /** Names of the documents that satisfy the query, see {@link BooleanQuery} for the syntax. */
    public List<String> search(String query) {
        int[] found = BooleanQuery.parse(query, tokenizer).map(q -> q.evaluate(this)).orElse(new int[0]);
        return Arrays.stream(found).mapToObj(collection::name).toList();
    }

    @Override
    public int[] term(String term) { return postings.postings(term); }

    @Override
    public int[] and(int[] left, int[] right) { return PostingLists.and(left, right); }

    @Override
    public int[] or(int[] left, int[] right) { return PostingLists.or(left, right); }

    @Override
    public int[] not(int[] operand) { return PostingLists.not(operand, collection.size()); }
}

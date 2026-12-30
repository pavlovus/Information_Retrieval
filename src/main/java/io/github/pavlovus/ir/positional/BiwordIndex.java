package io.github.pavlovus.ir.positional;

import io.github.pavlovus.ir.text.DocumentCollection;
import io.github.pavlovus.ir.text.Tokenizer;
import io.github.pavlovus.ir.bool.PostingLists;
import io.github.pavlovus.ir.bool.SortedPostingsFile;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Index of pairs of neighbouring terms. Two-word phrases are found with a single lookup. Longer ones are
 * approximate: a document with all the pairs in different places is a false positive.
 */
public final class BiwordIndex {
    private final DocumentCollection collection;
    private final Tokenizer tokenizer;
    private final SortedPostingsFile postings;

    public BiwordIndex(DocumentCollection collection, Tokenizer tokenizer, Path postingsFile) throws IOException {
        this.collection = collection;
        this.tokenizer = tokenizer;

        List<SortedPostingsFile.TermPosting> pairs = new ArrayList<>();
        for (int docId = 0; docId < collection.size(); docId++)
            for (String biword : biwords(collection.documents().get(docId).text()))
                pairs.add(new SortedPostingsFile.TermPosting(biword, docId));
        postings = new SortedPostingsFile(pairs, postingsFile);
    }

    private List<String> biwords(String text) {
        List<String> terms = tokenizer.terms(text);
        List<String> biwords = new ArrayList<>();
        for (int i = 1; i < terms.size(); i++) biwords.add(terms.get(i - 1) + " " + terms.get(i));
        return biwords;
    }

    public List<String> phraseSearch(String phrase) {
        List<String> biwords = biwords(phrase);
        if (biwords.isEmpty()) throw new IllegalArgumentException("A phrase needs at least two words that are not stop words");

        int[] found = postings.postings(biwords.get(0));
        for (String biword : biwords.subList(1, biwords.size())) found = PostingLists.and(found, postings.postings(biword));
        return Arrays.stream(found).mapToObj(collection::name).toList();
    }
}

package io.github.pavlovus.ir.bool;

import io.github.pavlovus.ir.text.DocumentCollection;
import io.github.pavlovus.ir.text.Tokenizer;

import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Term-document incidence matrix with a row of bits per term. Boolean operations are very fast, but the size
 * is terms x documents whatever the sparsity, so it only suits small collections.
 */
public final class TermDocumentMatrix implements BooleanQuery.Algebra<BitSet> {
    private final DocumentCollection collection;
    private final Tokenizer tokenizer;
    private final Map<String, BitSet> rows = new HashMap<>();

    public TermDocumentMatrix(DocumentCollection collection, Tokenizer tokenizer) {
        this.collection = collection;
        this.tokenizer = tokenizer;
        for (int docId = 0; docId < collection.size(); docId++)
            for (String term : tokenizer.terms(collection.documents().get(docId).text()))
                rows.computeIfAbsent(term, t -> new BitSet(collection.size())).set(docId);
    }

    /** Names of the documents that satisfy the query, see {@link BooleanQuery} for the syntax. */
    public List<String> search(String query) {
        BitSet found = BooleanQuery.parse(query, tokenizer).map(q -> q.evaluate(this)).orElseGet(BitSet::new);
        return found.stream().mapToObj(collection::name).toList();
    }

    // Rows are copied on read, so the operations below are free to change their arguments.

    @Override
    public BitSet term(String term) { return (BitSet) rows.getOrDefault(term, new BitSet()).clone(); }

    @Override
    public BitSet and(BitSet left, BitSet right) {
        left.and(right);
        return left;
    }

    @Override
    public BitSet or(BitSet left, BitSet right) {
        left.or(right);
        return left;
    }

    @Override
    public BitSet not(BitSet operand) {
        operand.flip(0, collection.size());
        return operand;
    }
}

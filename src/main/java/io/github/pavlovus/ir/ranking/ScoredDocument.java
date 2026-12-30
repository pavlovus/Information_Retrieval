package io.github.pavlovus.ir.ranking;

import java.util.Comparator;

public record ScoredDocument(int docId, double score) {
    /** Best first; documents with equal scores keep the order of the collection. */
    static final Comparator<ScoredDocument> BEST_FIRST =
            Comparator.comparingDouble(ScoredDocument::score).reversed().thenComparingInt(ScoredDocument::docId);
}

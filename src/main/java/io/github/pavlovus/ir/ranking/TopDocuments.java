package io.github.pavlovus.ir.ranking;

import java.util.List;
import java.util.PriorityQueue;

/** Keeps the best {@code limit} documents in a heap, without sorting all the matches. */
final class TopDocuments {
    private final PriorityQueue<ScoredDocument> worstFirst = new PriorityQueue<>(ScoredDocument.BEST_FIRST.reversed());
    private final int limit;

    TopDocuments(int limit) {
        if (limit < 1) throw new IllegalArgumentException("Limit must be positive: " + limit);
        this.limit = limit;
    }

    void add(int docId, double score) {
        if (worstFirst.size() == limit && score < worstFirst.element().score()) return;
        worstFirst.add(new ScoredDocument(docId, score));
        if (worstFirst.size() > limit) worstFirst.remove();
    }

    List<ScoredDocument> toList() { return worstFirst.stream().sorted(ScoredDocument.BEST_FIRST).toList(); }
}

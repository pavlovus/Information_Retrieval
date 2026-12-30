package io.github.pavlovus.ir.ranking;

import io.github.pavlovus.ir.index.Index;
import io.github.pavlovus.ir.index.TermWeighting;

/**
 * Scoring function of the form <em>sum over query terms of weight(term, document)</em>, which lets the searcher
 * walk through postings of one term after another.
 */
public interface RankingModel {
    /** Factor of a query term, the same for all documents. */
    double termWeight(int queryFrequency, int documentFrequency);

    /** Contribution of a term to the score of a document. */
    double documentWeight(int docId, int titleFrequency, int bodyFrequency);

    /** Sum of term frequencies weighted by zone and IDF; favours long documents. */
    static RankingModel tfIdf(Index index) {
        return new RankingModel() {
            @Override
            public double termWeight(int queryFrequency, int documentFrequency) {
                return queryFrequency * TermWeighting.idf(documentFrequency, index.documentCount());
            }

            @Override
            public double documentWeight(int docId, int titleFrequency, int bodyFrequency) {
                return TermWeighting.zoneFrequency(titleFrequency, bodyFrequency);
            }
        };
    }

    /**
     * Cosine of the angle between TF-IDF vectors of the document and the query. The length of the query vector
     * is left out: it does not change the order.
     */
    static RankingModel cosine(Index index) {
        return new RankingModel() {
            @Override
            public double termWeight(int queryFrequency, int documentFrequency) {
                double idf = TermWeighting.idf(documentFrequency, index.documentCount());
                return queryFrequency * idf * idf;
            }

            @Override
            public double documentWeight(int docId, int titleFrequency, int bodyFrequency) {
                return TermWeighting.zoneFrequency(titleFrequency, bodyFrequency) / index.norm(docId);
            }
        };
    }

    /** {@link Bm25} with default parameters. */
    static RankingModel bm25(Index index) { return new Bm25(index, Bm25.DEFAULT_K1, Bm25.DEFAULT_B, Bm25.DEFAULT_TITLE_BOOST); }
}

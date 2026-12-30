package io.github.pavlovus.ir.ranking;

import io.github.pavlovus.ir.index.Index;
import io.github.pavlovus.ir.index.Postings;
import io.github.pavlovus.ir.text.Tokenizer;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Exhaustive ranked search: scores every document that has at least one query term, a term at a time.
 */
public final class RankedSearcher {
    private final Index index;
    private final Tokenizer tokenizer;
    private final RankingModel model;

    public RankedSearcher(Index index, Tokenizer tokenizer, RankingModel model) {
        this.index = index;
        this.tokenizer = tokenizer;
        this.model = model;
    }

    public List<ScoredDocument> search(String query, int limit) {
        TopDocuments top = new TopDocuments(limit);
        double[] scores = new double[index.documentCount()];
        for (Map.Entry<String, Integer> term : termFrequencies(tokenizer, query).entrySet()) {
            Postings postings = index.postings(term.getKey());
            if (postings.size() == 0) continue;

            double termWeight = model.termWeight(term.getValue(), postings.size());
            for (int i = 0; i < postings.size(); i++) {
                int docId = postings.docIds()[i];
                scores[docId] += termWeight
                        * model.documentWeight(docId, postings.titleFrequencies()[i], postings.bodyFrequencies()[i]);
            }
        }

        for (int docId = 0; docId < scores.length; docId++) if (scores[docId] > 0) top.add(docId, scores[docId]);
        return top.toList();
    }

    static Map<String, Integer> termFrequencies(Tokenizer tokenizer, String query) {
        return tokenizer.terms(query).stream().collect(Collectors.toMap(term -> term, term -> 1, Integer::sum, TreeMap::new));
    }
}

package io.github.pavlovus.ir.ranking;

import io.github.pavlovus.ir.index.Index;
import io.github.pavlovus.ir.index.Postings;
import io.github.pavlovus.ir.text.Tokenizer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Approximate cosine search. The query is compared with the leaders first, and then only followers of the nearest
 * ones are scored. More probed clusters give better recall and less pruning. Documents that follow no leader
 * are always scored, otherwise they could never be found.
 */
public final class ClusterPrunedSearcher {
    private record QueryTerm(double weight, Postings postings) {}

    private final Index index;
    private final Tokenizer tokenizer;
    private final DocumentClusters clusters;
    private final int probes;
    private final RankingModel cosine;
    private final int[] clusterLedBy;

    public ClusterPrunedSearcher(Index index, Tokenizer tokenizer, DocumentClusters clusters, int probes) {
        if (probes < 1) throw new IllegalArgumentException("At least one cluster must be probed: " + probes);
        if (clusters.documentCount() != index.documentCount())
            throw new IllegalArgumentException("The clusters were built for another index");

        this.index = index;
        this.tokenizer = tokenizer;
        this.clusters = clusters;
        this.probes = probes;
        cosine = RankingModel.cosine(index);
        clusterLedBy = new int[index.documentCount()];
        Arrays.fill(clusterLedBy, DocumentClusters.NO_LEADER);
        for (int cluster = 0; cluster < clusters.size(); cluster++) clusterLedBy[clusters.leader(cluster)] = cluster;
    }

    public List<ScoredDocument> search(String query, int limit) {
        List<QueryTerm> terms = new ArrayList<>();
        for (Map.Entry<String, Integer> term : RankedSearcher.termFrequencies(tokenizer, query).entrySet()) {
            Postings postings = index.postings(term.getKey());
            if (postings.size() > 0) terms.add(new QueryTerm(cosine.termWeight(term.getValue(), postings.size()), postings));
        }

        boolean[] probed = nearestClusters(terms);
        double[] scores = new double[index.documentCount()];
        for (QueryTerm term : terms) {
            int[] docIds = term.postings().docIds();
            for (int i = 0; i < docIds.length; i++) {
                int cluster = clusters.clusterOf(docIds[i]);
                if (cluster == DocumentClusters.NO_LEADER || probed[cluster]) scores[docIds[i]] += score(term, i);
            }
        }

        TopDocuments top = new TopDocuments(limit);
        for (int docId = 0; docId < scores.length; docId++) if (scores[docId] > 0) top.add(docId, scores[docId]);
        return top.toList();
    }

    private boolean[] nearestClusters(List<QueryTerm> terms) {
        double[] similarities = new double[clusters.size()];
        for (QueryTerm term : terms)
            for (int i = 0; i < term.postings().size(); i++) {
                int cluster = clusterLedBy[term.postings().docIds()[i]];
                if (cluster != DocumentClusters.NO_LEADER) similarities[cluster] += score(term, i);
            }

        TopDocuments nearest = new TopDocuments(probes);
        for (int cluster = 0; cluster < similarities.length; cluster++)
            if (similarities[cluster] > 0) nearest.add(cluster, similarities[cluster]);

        boolean[] probed = new boolean[clusters.size()];
        List<ScoredDocument> found = nearest.toList();
        // No leader has the query terms, so there is nothing to prune by
        if (found.isEmpty()) Arrays.fill(probed, true);
        for (ScoredDocument cluster : found) probed[cluster.docId()] = true;
        return probed;
    }

    private double score(QueryTerm term, int i) {
        Postings postings = term.postings();
        return term.weight() * cosine.documentWeight(postings.docIds()[i], postings.titleFrequencies()[i],
                postings.bodyFrequencies()[i]);
    }
}

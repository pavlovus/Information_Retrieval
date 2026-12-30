package io.github.pavlovus.ir.ranking;

import io.github.pavlovus.ir.index.Index;
import io.github.pavlovus.ir.index.Postings;
import io.github.pavlovus.ir.index.TermWeighting;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;

/**
 * Preprocessing for cluster pruning: about sqrt(N) random documents become leaders, and every document follows
 * the leader with the highest cosine similarity.
 */
public final class DocumentClusters {
    /** Marks documents that have no common terms with any leader. */
    static final int NO_LEADER = -1;

    /** Similarities are accumulated for as many documents at once as fit in this number of floats (256 MB). */
    private static final long ACCUMULATORS = 64L << 20;

    private final int[] leaders;
    private final int[] clusterOf;

    private DocumentClusters(int[] leaders, int[] clusterOf) {
        this.leaders = leaders;
        this.clusterOf = clusterOf;
    }

    /** The same index and seed always give the same clusters. */
    public static DocumentClusters build(Index index, long seed) { return build(index, seed, ACCUMULATORS); }

    static DocumentClusters build(Index index, long seed, long accumulators) {
        int documentCount = index.documentCount();
        int[] leaders = new Random(seed).ints(0, Math.max(1, documentCount)).distinct()
                .limit((long) Math.sqrt(documentCount)).sorted().toArray();
        int[] clusterOf = new int[documentCount];

        int batchSize = (int) Math.min(documentCount, Math.max(1, accumulators / Math.max(1, leaders.length)));
        for (int from = 0; from < documentCount; from += batchSize)
            assignLeaders(index, leaders, clusterOf, from, Math.min(documentCount, from + batchSize));
        return new DocumentClusters(leaders, clusterOf);
    }

    private static void assignLeaders(Index index, int[] leaders, int[] clusterOf, int from, int to) {
        int documentCount = index.documentCount();
        float[][] similarities = new float[to - from][leaders.length];
        for (int termId = 0; termId < index.terms().size(); termId++) {
            Postings postings = index.postings(termId);
            int documentFrequency = postings.size();
            if (documentFrequency == 1) continue; // cannot connect two documents

            int[] termLeaders = new int[leaders.length];
            float[] leaderWeights = new float[leaders.length];
            int count = 0;
            for (int cluster = 0; cluster < leaders.length; cluster++) {
                int i = Arrays.binarySearch(postings.docIds(), leaders[cluster]);
                if (i < 0) continue;
                termLeaders[count] = cluster;
                leaderWeights[count++] = weight(postings, i, documentCount) / index.norm(leaders[cluster]);
            }
            if (count == 0) continue;

            int start = Arrays.binarySearch(postings.docIds(), from);
            for (int i = start < 0 ? -start - 1 : start; i < documentFrequency && postings.docIds()[i] < to; i++) {
                float weight = weight(postings, i, documentCount);
                float[] accumulator = similarities[postings.docIds()[i] - from];
                for (int k = 0; k < count; k++) accumulator[termLeaders[k]] += weight * leaderWeights[k];
            }
        }

        // The length of the document vector is the same for all leaders and does not change the winner
        for (int docId = from; docId < to; docId++) {
            float[] row = similarities[docId - from];
            int best = NO_LEADER;
            for (int cluster = 0; cluster < row.length; cluster++)
                if (row[cluster] > (best == NO_LEADER ? 0 : row[best])) best = cluster;
            clusterOf[docId] = best;
        }

        // Unique terms are skipped above, so a leader made of them only needs to be put in its own cluster
        for (int cluster = 0; cluster < leaders.length; cluster++)
            if (leaders[cluster] >= from && leaders[cluster] < to) clusterOf[leaders[cluster]] = cluster;
    }

    private static float weight(Postings postings, int i, int documentCount) {
        return (float) TermWeighting.weight(postings.titleFrequencies()[i], postings.bodyFrequencies()[i],
                postings.size(), documentCount);
    }

    public int size() { return leaders.length; }

    int leader(int cluster) { return leaders[cluster]; }

    int clusterOf(int docId) { return clusterOf[docId]; }

    int documentCount() { return clusterOf.length; }

    public void save(Path file) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(file)))) {
            out.writeInt(leaders.length);
            out.writeInt(clusterOf.length);
            for (int leader : leaders) out.writeInt(leader);
            for (int cluster : clusterOf) out.writeInt(cluster);
        }
    }

    public static DocumentClusters load(Path file) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            int[] leaders = new int[in.readInt()];
            int[] clusterOf = new int[in.readInt()];
            for (int i = 0; i < leaders.length; i++) leaders[i] = in.readInt();
            for (int i = 0; i < clusterOf.length; i++) clusterOf[i] = in.readInt();
            return new DocumentClusters(leaders, clusterOf);
        }
    }
}

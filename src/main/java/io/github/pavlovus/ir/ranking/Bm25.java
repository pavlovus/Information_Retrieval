package io.github.pavlovus.ir.ranking;

import io.github.pavlovus.ir.index.Index;

/**
 * BM25 with zones: an occurrence in the title counts as {@code titleBoost} occurrences in the body,
 * both in the term frequency and in the document length. With a boost of 1 it is the plain BM25.
 */
public final class Bm25 implements RankingModel {
    public static final double DEFAULT_K1 = 1.2;
    public static final double DEFAULT_B = 0.75;
    public static final double DEFAULT_TITLE_BOOST = 5;

    private final Index index;
    private final double k1;
    private final double b;
    private final double titleBoost;
    private final double averageLength;

    public Bm25(Index index, double k1, double b, double titleBoost) {
        this.index = index;
        this.k1 = k1;
        this.b = b;
        this.titleBoost = titleBoost;

        double totalLength = 0;
        for (int docId = 0; docId < index.documentCount(); docId++) totalLength += length(docId);
        averageLength = totalLength / Math.max(1, index.documentCount());
    }

    private double length(int docId) { return titleBoost * index.titleLength(docId) + index.bodyLength(docId); }

    @Override
    public double termWeight(int queryFrequency, int documentFrequency) {
        return queryFrequency * Math.log(1 + (index.documentCount() - documentFrequency + 0.5) / (documentFrequency + 0.5));
    }

    @Override
    public double documentWeight(int docId, int titleFrequency, int bodyFrequency) {
        double frequency = titleBoost * titleFrequency + bodyFrequency;
        return frequency / (frequency + k1 * (1 - b + b * length(docId) / averageLength));
    }
}

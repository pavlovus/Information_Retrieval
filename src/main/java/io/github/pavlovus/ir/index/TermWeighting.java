package io.github.pavlovus.ir.index;

/** Zone-weighted TF-IDF: an occurrence in the title is worth more than one in the body. */
public final class TermWeighting {
    private static final double TITLE_WEIGHT = 0.7;
    private static final double BODY_WEIGHT = 0.3;

    private TermWeighting() {}

    public static double zoneFrequency(int titleFrequency, int bodyFrequency) {
        return TITLE_WEIGHT * titleFrequency + BODY_WEIGHT * bodyFrequency;
    }

    public static double idf(int documentFrequency, int documentCount) {
        return Math.log((documentCount + 1.0) / documentFrequency);
    }

    public static double weight(int titleFrequency, int bodyFrequency, int documentFrequency, int documentCount) {
        return zoneFrequency(titleFrequency, bodyFrequency) * idf(documentFrequency, documentCount);
    }
}

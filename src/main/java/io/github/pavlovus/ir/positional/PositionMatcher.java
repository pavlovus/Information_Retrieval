package io.github.pavlovus.ir.positional;

import java.util.Arrays;

/** Position joins that drive phrase and proximity search. Arguments and results are ascending. */
public final class PositionMatcher {
    private PositionMatcher() {}

    /** Positions of the next term that are exactly {@code offset} after a position of the previous one. */
    public static int[] following(int[] previous, int[] next, int offset) {
        int[] result = new int[Math.min(previous.length, next.length)];
        int size = 0;
        for (int i = 0, j = 0; i < previous.length && j < next.length; ) {
            int difference = next[j] - previous[i];
            if (difference == offset) {
                result[size++] = next[j++];
                i++;
            } else if (difference < offset) j++;
            else i++;
        }
        return Arrays.copyOf(result, size);
    }

    /** Positions of the next term that have a position of the previous one within the distance, on either side. */
    public static int[] near(int[] previous, int[] next, int distance) {
        int[] result = new int[next.length];
        int size = 0, i = 0;
        for (int position : next) {
            while (i < previous.length && (long) previous[i] < (long) position - distance) i++;

            // A word is not near itself: matters for queries that repeat a word
            int candidate = i < previous.length && previous[i] == position ? i + 1 : i;
            if (candidate < previous.length && previous[candidate] <= (long) position + distance) result[size++] = position;
        }
        return Arrays.copyOf(result, size);
    }
}

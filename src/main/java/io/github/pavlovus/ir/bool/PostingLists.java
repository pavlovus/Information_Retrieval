package io.github.pavlovus.ir.bool;

import java.util.Arrays;

/** Set operations on ascending arrays of document ids, linear in the length of the arguments. */
public final class PostingLists {
    private PostingLists() {}

    public static int[] and(int[] a, int[] b) {
        int[] result = new int[Math.min(a.length, b.length)];
        int size = 0;
        for (int i = 0, j = 0; i < a.length && j < b.length; )
            if (a[i] == b[j]) {
                result[size++] = a[i++];
                j++;
            } else if (a[i] < b[j]) i++;
            else j++;
        return Arrays.copyOf(result, size);
    }

    public static int[] or(int[] a, int[] b) {
        int[] result = new int[a.length + b.length];
        int size = 0;
        for (int i = 0, j = 0; i < a.length || j < b.length; )
            if (j == b.length || (i < a.length && a[i] < b[j])) result[size++] = a[i++];
            else if (i == a.length || a[i] > b[j]) result[size++] = b[j++];
            else {
                result[size++] = a[i++];
                j++;
            }
        return Arrays.copyOf(result, size);
    }

    /** Ids from 0 to {@code documentCount - 1} that are absent from the list. */
    public static int[] not(int[] a, int documentCount) {
        int[] result = new int[documentCount - a.length];
        int size = 0;
        for (int docId = 0, i = 0; docId < documentCount; docId++)
            if (i < a.length && a[i] == docId) i++;
            else result[size++] = docId;
        return result;
    }
}

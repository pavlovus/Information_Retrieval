package io.github.pavlovus.ir.positional;

/** Documents of a term, ascending, and the ascending positions of the term in each of them. */
public record PositionalPostings(int[] docIds, int[][] positions) {
    public static final PositionalPostings EMPTY = new PositionalPostings(new int[0], new int[0][]);
}

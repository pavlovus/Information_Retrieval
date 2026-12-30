package io.github.pavlovus.ir.wildcard;

import java.util.List;

/** Finds vocabulary terms by a pattern with any number of asterisks, see {@link WildcardPattern}. */
public interface WildcardIndex {
    /** Matching terms in ascending order. A pattern without asterisks matches only itself. */
    List<String> search(String pattern);
}

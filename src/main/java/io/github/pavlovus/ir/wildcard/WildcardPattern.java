package io.github.pavlovus.ir.wildcard;

import java.util.List;

/** Pattern where {@code *} stands for any number of characters, for example {@code c*mp*r}. */
public final class WildcardPattern {
    private final List<String> parts;

    public WildcardPattern(String pattern) { parts = List.of(pattern.split("\\*+", -1)); }

    /** Literal pieces between the asterisks. The first and the last are anchored to the ends of a term. */
    List<String> parts() { return parts; }

    boolean isLiteral() { return parts.size() == 1; }

    /** Text before the first asterisk, maybe empty. */
    String prefix() { return parts.get(0); }

    /** Text after the last asterisk, maybe empty. */
    String suffix() { return parts.get(parts.size() - 1); }

    public boolean matches(String term) {
        if (isLiteral()) return term.equals(prefix());
        if (term.length() < prefix().length() + suffix().length()) return false;
        if (!term.startsWith(prefix()) || !term.endsWith(suffix())) return false;

        // Taking the leftmost occurrence of every inner part leaves the most room for the rest
        int position = prefix().length(), end = term.length() - suffix().length();
        for (String part : parts.subList(1, parts.size() - 1)) {
            int found = term.indexOf(part, position);
            if (found < 0 || found + part.length() > end) return false;
            position = found + part.length();
        }
        return true;
    }
}

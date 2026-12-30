package io.github.pavlovus.ir.bool;

import io.github.pavlovus.ir.text.Tokenizer;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BinaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Boolean query as a syntax tree. The grammar, from the lowest precedence to the highest:
 *
 * <pre>
 *   or   := and ("OR" and)*
 *   and  := not (["AND"] not)*        words without an operator are joined with AND
 *   not  := "NOT" not | "(" or ")" | word
 * </pre>
 *
 * Words pass through the index tokenizer. Stop words are not indexed, so they are left out of the query.
 */
public sealed interface BooleanQuery {
    record Term(String term) implements BooleanQuery {}
    record And(BooleanQuery left, BooleanQuery right) implements BooleanQuery {}
    record Or(BooleanQuery left, BooleanQuery right) implements BooleanQuery {}
    record Not(BooleanQuery operand) implements BooleanQuery {}

    /** Set operations of a particular index, which let one query run on any representation of postings. */
    interface Algebra<T> {
        T term(String term);
        T and(T left, T right);
        T or(T left, T right);
        T not(T operand);
    }

    default <T> T evaluate(Algebra<T> algebra) {
        if (this instanceof Term node) return algebra.term(node.term());
        if (this instanceof And node) return algebra.and(node.left().evaluate(algebra), node.right().evaluate(algebra));
        if (this instanceof Or node) return algebra.or(node.left().evaluate(algebra), node.right().evaluate(algebra));
        if (this instanceof Not node) return algebra.not(node.operand().evaluate(algebra));
        throw new AssertionError(this);
    }

    /**
     * @return the query, or empty if it has nothing but stop words
     * @throws IllegalArgumentException if the syntax is wrong
     */
    static Optional<BooleanQuery> parse(String query, Tokenizer tokenizer) { return new Parser(query, tokenizer).parse(); }

    final class Parser {
        private static final Pattern LEXEME = Pattern.compile("[()]|[^\\s()]+");

        private final List<String> lexemes = new ArrayList<>();
        private final Tokenizer tokenizer;
        private int next = 0;

        private Parser(String query, Tokenizer tokenizer) {
            this.tokenizer = tokenizer;
            for (Matcher matcher = LEXEME.matcher(query); matcher.find(); ) lexemes.add(matcher.group());
        }

        private Optional<BooleanQuery> parse() {
            if (lexemes.isEmpty()) return Optional.empty();
            Optional<BooleanQuery> result = or();
            if (next < lexemes.size()) throw new IllegalArgumentException("Unexpected '" + lexemes.get(next) + "'");
            return result;
        }

        private Optional<BooleanQuery> or() {
            Optional<BooleanQuery> result = and();
            while (accept("OR")) result = combine(result, and(), Or::new);
            return result;
        }

        private Optional<BooleanQuery> and() {
            Optional<BooleanQuery> result = not();
            while (accept("AND") || (next < lexemes.size() && !peek("OR") && !peek(")")))
                result = combine(result, not(), And::new);
            return result;
        }

        private Optional<BooleanQuery> not() {
            if (accept("NOT")) return not().map(Not::new);
            if (accept("(")) {
                Optional<BooleanQuery> result = or();
                if (!accept(")")) throw new IllegalArgumentException("Missing ')'");
                return result;
            }
            if (next == lexemes.size()) throw new IllegalArgumentException("Query ends where a word is expected");
            if (peek("AND") || peek("OR") || peek(")"))
                throw new IllegalArgumentException("Expected a word but found '" + lexemes.get(next) + "'");

            Optional<BooleanQuery> result = Optional.empty();
            for (String term : tokenizer.terms(lexemes.get(next++)))
                result = combine(result, Optional.of(new Term(term)), And::new);
            return result;
        }

        private static Optional<BooleanQuery> combine(Optional<BooleanQuery> left, Optional<BooleanQuery> right,
                                                      BinaryOperator<BooleanQuery> operator) {
            if (left.isEmpty()) return right;
            return right.isEmpty() ? left : Optional.of(operator.apply(left.get(), right.get()));
        }

        private boolean peek(String lexeme) { return next < lexemes.size() && lexemes.get(next).equalsIgnoreCase(lexeme); }

        private boolean accept(String lexeme) {
            if (!peek(lexeme)) return false;
            next++;
            return true;
        }
    }
}

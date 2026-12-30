package io.github.pavlovus.ir.search;

import io.github.pavlovus.ir.bool.BooleanQuery;
import io.github.pavlovus.ir.bool.PostingLists;
import io.github.pavlovus.ir.index.Index;
import io.github.pavlovus.ir.positional.PhraseMatcher;
import io.github.pavlovus.ir.ranking.ClusterPrunedSearcher;
import io.github.pavlovus.ir.ranking.DocumentClusters;
import io.github.pavlovus.ir.ranking.RankedSearcher;
import io.github.pavlovus.ir.ranking.RankingModel;
import io.github.pavlovus.ir.ranking.ScoredDocument;
import io.github.pavlovus.ir.text.Tokenizer;
import io.github.pavlovus.ir.wildcard.WildcardIndex;

import java.io.Closeable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/** All kinds of search over one index on disk. */
public final class SearchEngine implements Closeable {
    /** @param score relevance, or {@code NaN} for searches that only tell whether a document matches */
    public record Hit(String title, double score) {}

    /** @param total number of all matches, {@code hits} may have fewer because of the limit */
    public record Result(int total, List<Hit> hits) {}

    public enum Ranking {
        BM25(RankingModel::bm25), COSINE(RankingModel::cosine), TFIDF(RankingModel::tfIdf);

        private final Function<Index, RankingModel> model;

        Ranking(Function<Index, RankingModel> model) { this.model = model; }
    }

    private final Index index;
    private final Tokenizer tokenizer = Tokenizer.english();
    private WildcardIndex wildcards;

    private final BooleanQuery.Algebra<int[]> algebra = new BooleanQuery.Algebra<>() {
        @Override
        public int[] term(String term) { return index.postings(term).docIds(); }

        @Override
        public int[] and(int[] left, int[] right) { return PostingLists.and(left, right); }

        @Override
        public int[] or(int[] left, int[] right) { return PostingLists.or(left, right); }

        @Override
        public int[] not(int[] operand) { return PostingLists.not(operand, index.documentCount()); }
    };

    public SearchEngine(Index index) { this.index = index; }

    public static SearchEngine open(Path directory) throws IOException { return new SearchEngine(Index.open(directory)); }

    public Index index() { return index; }

    /** See {@link BooleanQuery} for the syntax. */
    public Result booleanSearch(String query, int limit) {
        return unranked(BooleanQuery.parse(query, tokenizer).map(q -> q.evaluate(algebra)).orElse(new int[0]), limit);
    }

    public Result phraseSearch(String phrase, int limit) { return unranked(matcher().phrase(phrase), limit); }

    /** See {@link io.github.pavlovus.ir.positional.ProximityQuery} for the syntax. */
    public Result proximitySearch(String query, int limit) { return unranked(matcher().proximity(query), limit); }

    private PhraseMatcher matcher() { return new PhraseMatcher(tokenizer, index::positionalPostings); }

    /** Documents that match every word of the query; words may have asterisks. */
    public Result wildcardSearch(String query, int limit) {
        int[] found = null;
        for (String word : query.trim().split("\\s+")) {
            List<String> terms = word.contains("*") ? expand(word) : tokenizer.terms(word);
            if (terms.isEmpty() && !word.contains("*")) continue; // a stop word

            int[] documents = word.contains("*") ? union(terms) : terms.stream()
                    .map(term -> index.postings(term).docIds()).reduce(PostingLists::and).orElseThrow();
            found = found == null ? documents : PostingLists.and(found, documents);
        }
        return unranked(found == null ? new int[0] : found, limit);
    }

    /** Index terms that match the pattern. Terms are stemmed, so patterns match stems rather than full words. */
    public List<String> expand(String pattern) { return wildcards().search(pattern.toLowerCase(Locale.ROOT)); }

    private synchronized WildcardIndex wildcards() {
        try {
            if (wildcards == null) wildcards = index.readTrigrams();
            return wildcards;
        } catch (IOException e) { throw new UncheckedIOException("Cannot read trigrams", e); }
    }

    private int[] union(List<String> terms) {
        if (terms.isEmpty()) return new int[0];

        // Merging in pairs keeps the total work at n log k instead of n k for k terms
        List<int[]> lists = new ArrayList<>(terms.stream().map(term -> index.postings(term).docIds()).toList());
        while (lists.size() > 1) {
            List<int[]> merged = new ArrayList<>((lists.size() + 1) / 2);
            for (int i = 0; i < lists.size(); i += 2)
                merged.add(i + 1 < lists.size() ? PostingLists.or(lists.get(i), lists.get(i + 1)) : lists.get(i));
            lists = merged;
        }
        return lists.get(0);
    }

    public List<Hit> rankedSearch(String query, Ranking ranking, int limit) {
        return hits(new RankedSearcher(index, tokenizer, ranking.model.apply(index)).search(query, limit));
    }

    /** Approximate cosine search, see {@link ClusterPrunedSearcher}. */
    public List<Hit> prunedSearch(String query, DocumentClusters clusters, int probes, int limit) {
        return hits(new ClusterPrunedSearcher(index, tokenizer, clusters, probes).search(query, limit));
    }

    private List<Hit> hits(List<ScoredDocument> documents) {
        return documents.stream().map(found -> new Hit(index.title(found.docId()), found.score())).toList();
    }

    private Result unranked(int[] docIds, int limit) {
        return new Result(docIds.length, Arrays.stream(docIds).limit(limit)
                .mapToObj(docId -> new Hit(index.title(docId), Double.NaN)).toList());
    }

    @Override
    public void close() throws IOException { index.close(); }
}

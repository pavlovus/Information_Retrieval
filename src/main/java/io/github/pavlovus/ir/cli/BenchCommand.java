package io.github.pavlovus.ir.cli;

import io.github.pavlovus.ir.index.Index;
import io.github.pavlovus.ir.ranking.ClusterPrunedSearcher;
import io.github.pavlovus.ir.ranking.DocumentClusters;
import io.github.pavlovus.ir.ranking.RankedSearcher;
import io.github.pavlovus.ir.ranking.RankingModel;
import io.github.pavlovus.ir.ranking.ScoredDocument;
import io.github.pavlovus.ir.search.SearchEngine;
import io.github.pavlovus.ir.text.Tokenizer;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

@Command(name = "bench", mixinStandardHelpOptions = true,
        description = {"Measures query latency and the recall of cluster pruning.",
                "Queries are titles of random articles, the same ones on every run."})
final class BenchCommand implements Callable<Integer> {
    private static final int TOP = 10;
    private static final long SEED = 1;

    @Parameters(index = "0", paramLabel = "INDEX", description = "Directory of the index.")
    private Path directory;

    @Option(names = "--queries", paramLabel = "N", defaultValue = "300", description = "Default ${DEFAULT-VALUE}.")
    private int queryCount;

    @Spec
    private CommandSpec spec;

    private PrintWriter out;
    private List<String> queries;

    @Override
    public Integer call() throws IOException {
        out = spec.commandLine().getOut();
        Tokenizer tokenizer = Tokenizer.english();
        try (SearchEngine engine = SearchEngine.open(directory)) {
            Index index = engine.index();
            queries = sampleTitles(index, tokenizer);
            if (queries.isEmpty()) throw new IOException("The index has no titles of two or more words");

            out.printf(Locale.ROOT, "%,d documents, %d queries%n%n%-22s %9s %9s%n", index.documentCount(), queries.size(),
                    "", "p50, ms", "p95, ms");
            measure("Boolean AND", query -> engine.booleanSearch(operatorsRemoved(query), TOP));
            measure("Phrase", query -> engine.phraseSearch(query, TOP));
            RankedSearcher bm25 = new RankedSearcher(index, tokenizer, RankingModel.bm25(index));
            measure("BM25", query -> bm25.search(query, TOP));
            RankedSearcher cosine = new RankedSearcher(index, tokenizer, RankingModel.cosine(index));
            measure("Cosine, exhaustive", query -> cosine.search(query, TOP));

            Path clustersFile = Index.clustersFile(directory);
            if (Files.exists(clustersFile)) measurePruning(index, tokenizer, cosine, DocumentClusters.load(clustersFile));
        }
        return 0;
    }

    private void measurePruning(Index index, Tokenizer tokenizer, RankedSearcher exhaustive, DocumentClusters clusters) {
        List<Set<Integer>> expected = queries.stream().map(query -> docIds(exhaustive.search(query, TOP))).toList();
        for (int probes = 1; probes <= Math.min(64, clusters.size()); probes *= 4) {
            ClusterPrunedSearcher pruned = new ClusterPrunedSearcher(index, tokenizer, clusters, probes);
            measure("Pruned, " + probes + " of " + clusters.size(), query -> pruned.search(query, TOP));

            double recall = 0;
            for (int i = 0; i < queries.size(); i++) {
                Set<Integer> found = docIds(pruned.search(queries.get(i), TOP));
                found.retainAll(expected.get(i));
                recall += found.size() / (double) expected.get(i).size();
            }
            out.printf(Locale.ROOT, "%-22s recall@%d %.2f%n", "", TOP, recall / queries.size());
        }
    }

    private void measure(String name, Consumer<String> search) {
        // The first pass warms up the JIT compiler and the disk cache
        queries.forEach(search);
        double[] milliseconds = queries.stream().mapToDouble(query -> {
            long start = System.nanoTime();
            search.accept(query);
            return (System.nanoTime() - start) / 1e6;
        }).sorted().toArray();
        out.printf(Locale.ROOT, "%-22s %9.2f %9.2f%n", name, percentile(milliseconds, 0.5), percentile(milliseconds, 0.95));
        out.flush();
    }

    private static double percentile(double[] sorted, double share) {
        return sorted[(int) Math.ceil(share * sorted.length) - 1];
    }

    private List<String> sampleTitles(Index index, Tokenizer tokenizer) {
        Function<Integer, String> title = index::title;
        return new Random(SEED).ints(0, Math.max(1, index.documentCount())).limit(20L * queryCount).boxed().distinct()
                .filter(docId -> docId < index.documentCount()).map(title)
                .filter(text -> tokenizer.terms(text).stream().distinct().count() >= 2)
                .limit(queryCount).toList();
    }

    /** Titles are plain text: brackets and words like "not" must not be taken for operators. */
    private static String operatorsRemoved(String title) {
        return Arrays.stream(title.split("[\\s()]+")).filter(word -> !word.matches("(?i)and|or|not|"))
                .collect(Collectors.joining(" "));
    }

    private static Set<Integer> docIds(List<ScoredDocument> documents) {
        return new HashSet<>(documents.stream().map(ScoredDocument::docId).toList());
    }
}

package io.github.pavlovus.ir.cli;

import io.github.pavlovus.ir.index.Index;
import io.github.pavlovus.ir.ranking.DocumentClusters;
import io.github.pavlovus.ir.search.SearchEngine;
import io.github.pavlovus.ir.search.SearchEngine.Hit;
import io.github.pavlovus.ir.search.SearchEngine.Result;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;

@Command(name = "search", mixinStandardHelpOptions = true,
        description = "Searches an index. Without a query reads queries from the standard input, one per line.",
        footer = {"", "Query syntax by mode:",
                "  ranked     south african wine",
                "  boolean    (wine OR beer) AND NOT france",
                "  phrase     cape of good hope",
                "  proximity  wine /5 africa",
                "  wildcard   vin*yard afric*"})
final class SearchCommand implements Callable<Integer> {
    enum Mode { RANKED, BOOLEAN, PHRASE, PROXIMITY, WILDCARD }

    @Parameters(index = "0", paramLabel = "INDEX", description = "Directory of the index.")
    private Path directory;

    @Parameters(index = "1..*", paramLabel = "QUERY")
    private List<String> words = List.of();

    @Option(names = {"-m", "--mode"}, defaultValue = "RANKED", description = "${COMPLETION-CANDIDATES}, default ${DEFAULT-VALUE}.")
    private Mode mode;

    @Option(names = {"-r", "--ranking"}, defaultValue = "BM25",
            description = "Ranking model: ${COMPLETION-CANDIDATES}, default ${DEFAULT-VALUE}.")
    private SearchEngine.Ranking ranking;

    @Option(names = "--probes", paramLabel = "N",
            description = "Approximate cosine search in the N nearest clusters. The index must be built with --clusters.")
    private Integer probes;

    @Option(names = {"-n", "--limit"}, paramLabel = "N", defaultValue = "10",
            description = "Number of results to show, default ${DEFAULT-VALUE}.")
    private int limit;

    @Spec
    private CommandSpec spec;

    private DocumentClusters clusters;

    @Override
    public Integer call() throws IOException {
        if (limit < 1) throw new IllegalArgumentException("--limit must be positive");
        if (probes != null && mode != Mode.RANKED) throw new IllegalArgumentException("--probes works only in the ranked mode");

        try (SearchEngine engine = SearchEngine.open(directory)) {
            if (probes != null) clusters = loadClusters();
            if (words.isEmpty()) interact(engine);
            else answer(engine, String.join(" ", words));
        }
        return 0;
    }

    private DocumentClusters loadClusters() throws IOException {
        Path file = Index.clustersFile(directory);
        if (!Files.exists(file)) throw new IOException("The index has no clusters, build it with --clusters");
        return DocumentClusters.load(file);
    }

    private void interact(SearchEngine engine) throws IOException {
        PrintWriter out = spec.commandLine().getOut();
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        while (true) {
            out.print(mode.name().toLowerCase(Locale.ROOT) + "> ");
            out.flush();
            String query = in.readLine();
            if (query == null) break;
            if (query.isBlank()) continue;
            try {
                answer(engine, query);
            } catch (IllegalArgumentException e) { out.println("Error: " + e.getMessage()); }
        }
        out.println();
    }

    private void answer(SearchEngine engine, String query) {
        long start = System.nanoTime();
        Result result = switch (mode) {
            case BOOLEAN -> engine.booleanSearch(query, limit);
            case PHRASE -> engine.phraseSearch(query, limit);
            case PROXIMITY -> engine.proximitySearch(query, limit);
            case WILDCARD -> engine.wildcardSearch(query, limit);
            case RANKED -> null;
        };
        List<Hit> hits = result != null ? result.hits() : probes != null
                ? engine.prunedSearch(query, clusters, probes, limit) : engine.rankedSearch(query, ranking, limit);
        double milliseconds = (System.nanoTime() - start) / 1e6;

        PrintWriter out = spec.commandLine().getOut();
        for (int i = 0; i < hits.size(); i++) {
            Hit hit = hits.get(i);
            if (result == null) out.printf(Locale.ROOT, "%3d. %-50s %.3f%n", i + 1, hit.title(), hit.score());
            else out.printf(Locale.ROOT, "%3d. %s%n", i + 1, hit.title());
        }
        if (result == null) out.printf(Locale.ROOT, "Top %d in %.1f ms%n", hits.size(), milliseconds);
        else out.printf(Locale.ROOT, "%,d found in %.1f ms%n", result.total(), milliseconds);
        out.flush();
    }
}

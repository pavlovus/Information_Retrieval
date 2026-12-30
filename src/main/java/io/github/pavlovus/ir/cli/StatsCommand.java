package io.github.pavlovus.ir.cli;

import io.github.pavlovus.ir.index.Index;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.Callable;

@Command(name = "stats", mixinStandardHelpOptions = true,
        description = "Shows the size of an index and what compression gives.")
final class StatsCommand implements Callable<Integer> {
    @Parameters(index = "0", paramLabel = "INDEX", description = "Directory of the index.")
    private Path directory;

    @Spec
    private CommandSpec spec;

    @Override
    public Integer call() throws IOException {
        PrintWriter out = spec.commandLine().getOut();
        try (Index index = Index.open(directory)) {
            out.printf(Locale.ROOT, "Documents  %,15d%n", index.documentCount());
            out.printf(Locale.ROOT, "Terms      %,15d%n", index.terms().size());
            out.printf(Locale.ROOT, "Tokens     %,15d%n", index.tokenCount());
            out.printf(Locale.ROOT, "Postings   %,15d%n%n", index.postingCount());

            // The baseline: a length byte and an offset per term, 32-bit integers in postings and positions
            long rawTerms = 0;
            for (String term : index.terms()) rawTerms += term.getBytes(StandardCharsets.UTF_8).length + 1 + Integer.BYTES;

            out.printf("%-12s %12s %12s %8s%n", "", "Raw, KB", "Stored, KB", "Ratio");
            printSize(out, "Dictionary", rawTerms, index.terms().sizeInBytes());
            printSize(out, "Postings", index.postingCount() * 3 * Integer.BYTES, index.postingsSizeInBytes());
            printSize(out, "Positions", index.tokenCount() * Integer.BYTES, index.positionsSizeInBytes());
            out.flush();
        }
        return 0;
    }

    private static void printSize(PrintWriter out, String name, long raw, long stored) {
        out.printf(Locale.ROOT, "%-12s %,12d %,12d %7.1fx%n", name, raw >> 10, stored >> 10, raw / (double) Math.max(1, stored));
    }
}

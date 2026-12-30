package io.github.pavlovus.ir.cli;

import io.github.pavlovus.ir.index.Index;
import io.github.pavlovus.ir.index.SpimiIndexer;
import io.github.pavlovus.ir.ranking.DocumentClusters;
import io.github.pavlovus.ir.text.DocumentSource;
import io.github.pavlovus.ir.text.FileSource;
import io.github.pavlovus.ir.text.WikiDumpSource;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.stream.Stream;

@Command(name = "index", mixinStandardHelpOptions = true, description = "Builds an index.")
final class IndexCommand implements Callable<Integer> {
    private static final long CLUSTERING_SEED = 42;

    @Parameters(index = "0", paramLabel = "SOURCE",
            description = "Wikipedia dump (.xml, .xml.bz2), a directory of dumps, or text files (txt, html, pdf, fb2, epub).")
    private Path source;

    @Parameters(index = "1", paramLabel = "INDEX", description = "Directory for the index.")
    private Path directory;

    @Option(names = "--limit", paramLabel = "N", description = "Index only the first N documents.")
    private int limit = Integer.MAX_VALUE;

    @Option(names = "--block-size", paramLabel = "MB", defaultValue = "256",
            description = "Memory for postings before they go to disk, default ${DEFAULT-VALUE} MB.")
    private int blockSize;

    @Option(names = "--clusters", description = "Also prepare clusters for approximate search (search --probes).")
    private boolean clusters;

    @Option(names = "--force", description = "Replace an existing index.")
    private boolean force;

    @Spec
    private CommandSpec spec;

    @Override
    public Integer call() throws IOException {
        if (limit < 1) throw new IllegalArgumentException("--limit must be positive");
        if (blockSize < 1) throw new IllegalArgumentException("--block-size must be positive");
        checkDirectory();

        long start = System.nanoTime();
        SpimiIndexer.build(openSource(source), directory, limit, (long) blockSize << 20);
        try (Index index = Index.open(directory)) {
            if (clusters) DocumentClusters.build(index, CLUSTERING_SEED).save(Index.clustersFile(directory));
            spec.commandLine().getOut().printf(Locale.ROOT, "Indexed %,d documents, %,d terms in %.1f s%n",
                    index.documentCount(), index.terms().size(), (System.nanoTime() - start) / 1e9);
        }
        return 0;
    }

    private void checkDirectory() throws IOException {
        if (!Files.exists(directory)) return;
        if (!Files.isDirectory(directory)) throw new IOException("Not a directory: " + directory);
        try (Stream<Path> files = Files.list(directory)) {
            if (files.findAny().isEmpty()) return;
        }
        if (!Index.exists(directory)) throw new IOException("Directory is not empty and is not an index: " + directory);
        if (!force) throw new IOException("Index already exists, use --force to replace it: " + directory);
    }

    private static DocumentSource openSource(Path source) throws IOException {
        if (!Files.exists(source)) throw new NoSuchFileException(source.toString(), null, "no such file or directory");

        List<Path> files = FileSource.listFiles(source);
        if (files.isEmpty()) throw new IOException("Nothing to index in " + source);
        return files.stream().allMatch(WikiDumpSource::isWikiDump) ? new WikiDumpSource(files) : new FileSource(source);
    }
}

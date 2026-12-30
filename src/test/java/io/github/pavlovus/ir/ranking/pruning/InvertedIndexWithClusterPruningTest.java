package io.github.pavlovus.ir.ranking.pruning;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import io.github.pavlovus.ir.ranking.InvertedIndexWithRankedSearch.StringWithScore;
import io.github.pavlovus.ir.testkit.WikiDumps;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static io.github.pavlovus.ir.testkit.WikiDumps.page;

class InvertedIndexWithClusterPruningTest {
    @TempDir
    Path dir;

    @Test
    void returnsOnlyMatchingDocumentsAndIsReproducible() throws IOException {
        WikiDumps.Page[] pages = IntStream.range(0, 60)
                .mapToObj(i -> page("Doc" + i, i % 2 == 0 ? "ocean fish water" : "mountain snow rock"))
                .toArray(WikiDumps.Page[]::new);

        InvertedIndexWithClusterPruning index = build(pages);
        List<String> found = titles(index.rankedSearch("ocean"));

        assertFalse(found.isEmpty());
        assertTrue(found.stream().allMatch(title -> Integer.parseInt(title.substring(3)) % 2 == 0));
        assertEquals(List.of(), titles(index.rankedSearch("unknownword")));
        assertEquals(found, titles(build(pages).rankedSearch("ocean")));
    }

    private static List<String> titles(List<StringWithScore> hits) { return hits.stream().map(hit -> hit.string).toList(); }

    private InvertedIndexWithClusterPruning build(WikiDumps.Page... pages) throws IOException {
        return new InvertedIndexWithClusterPruning(WikiDumps.write(dir.resolve("dump.bz2"), pages).toFile(),
                dir.resolve("list.bin").toFile(), dir.resolve("blocks").toFile(), dir.resolve("titles.bin").toFile());
    }
}

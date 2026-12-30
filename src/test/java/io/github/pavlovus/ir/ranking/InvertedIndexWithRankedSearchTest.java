package io.github.pavlovus.ir.ranking;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import io.github.pavlovus.ir.testkit.WikiDumps;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static io.github.pavlovus.ir.testkit.WikiDumps.page;

class InvertedIndexWithRankedSearchTest {
    @TempDir
    Path dir;

    @Test
    void countsDocumentWithTermInTitleAndBodyOnce() throws IOException {
        InvertedIndexWithRankedSearch index = build(page("Cape Town", "cape town city"),
                page("Cape Cod", "cape cod cape"), page("Paris", "city"));

        List<InvertedIndexWithRankedSearch.StringWithScore> found = index.rankedSearch("cape");

        assertEquals(List.of("Cape Cod", "Cape Town"), found.stream().map(hit -> hit.string).toList());
        assertEquals(Math.log(4.0 / 2) * (0.7 + 2 * 0.3), found.get(0).score, 1e-9);
    }

    private InvertedIndexWithRankedSearch build(WikiDumps.Page... pages) throws IOException {
        return new InvertedIndexWithRankedSearch(WikiDumps.write(dir.resolve("dump.bz2"), pages).toFile(),
                dir.resolve("list.bin").toFile(), dir.resolve("blocks").toFile(), dir.resolve("titles.bin").toFile());
    }
}

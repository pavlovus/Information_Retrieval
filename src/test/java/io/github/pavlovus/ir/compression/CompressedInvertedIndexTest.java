package io.github.pavlovus.ir.compression;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import io.github.pavlovus.ir.testkit.WikiDumps;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static io.github.pavlovus.ir.testkit.WikiDumps.page;

class CompressedInvertedIndexTest {
    @TempDir
    Path dir;

    @Test
    void findsDocumentsWithAllTerms() throws IOException {
        CompressedInvertedIndex index = build(Long.MAX_VALUE, page("Cape Town", "cape town city"),
                page("Cape Cod", "cape cod bay"), page("Paris", "city"));

        assertEquals(List.of("Cape Town", "Cape Cod"), index.booleanSearch("cape"));
        assertEquals(List.of("Cape Town"), index.booleanSearch("cities cape"));
        assertEquals(List.of(), index.booleanSearch("cape unknownword"));
        assertEquals(List.of(), index.booleanSearch("the"));
    }

    @Test
    void decodesGapsAcrossManyBlocks() throws IOException {
        WikiDumps.Page[] pages = IntStream.range(0, 400).mapToObj(i -> page("Doc " + i, "common unique" + i))
                .toArray(WikiDumps.Page[]::new);

        assertEquals(IntStream.range(0, 400).mapToObj(i -> "Doc " + i).toList(), build(300, pages).booleanSearch("common"));
    }

    private CompressedInvertedIndex build(long blockSize, WikiDumps.Page... pages) throws IOException {
        return new CompressedInvertedIndex(WikiDumps.write(dir.resolve("dump.bz2"), pages).toFile(),
                dir.resolve("list.bin").toFile(), dir.resolve("blocks").toFile(), dir.resolve("titles.bin").toFile(), blockSize);
    }
}

package io.github.pavlovus.ir.index;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import io.github.pavlovus.ir.testkit.WikiDumps;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static io.github.pavlovus.ir.testkit.WikiDumps.page;

class InvertedIndexWithSPIMITest {
    @TempDir
    Path dir;
    private File blocks;

    @BeforeEach
    void setUp() { blocks = dir.resolve("blocks").toFile(); }

    @Test
    void mergesManyBlocksIntoSortedPostings() throws IOException {
        WikiDumps.Page[] pages = IntStream.range(0, 40).mapToObj(i -> page("Doc " + i, "common unique" + i))
                .toArray(WikiDumps.Page[]::new);

        InvertedIndexWithSPIMI index = build(WikiDumps.write(dir.resolve("dump.bz2"), pages), 60);

        assertTrue(blocks.list().length > 10, "the test must cover block_10 sorting before block_2");
        assertEquals(IntStream.rangeClosed(1, 40).boxed().toList(), index.getPostings("common"));
        assertEquals(List.of(8), index.getPostings("unique7"));
    }

    @Test
    void ignoresBlocksOfPreviousRuns() throws IOException {
        Path dump = WikiDumps.write(dir.resolve("dump.bz2"), page("A", "cape"), page("B", "cape"));
        build(dump, 1);
        Files.copy(blocks.toPath().resolve("block_1.bin"), blocks.toPath().resolve("block_99.bin"));

        assertEquals(List.of(1, 2), build(dump, Long.MAX_VALUE).getPostings("cape"));
    }

    @Test
    void reportsBrokenDumpInsteadOfBuildingPartialIndex() throws IOException {
        Path broken = Files.writeString(dir.resolve("broken.bz2"), "not an archive");

        assertThrows(IOException.class, () -> build(broken, Long.MAX_VALUE));
    }

    private InvertedIndexWithSPIMI build(Path dump, long blockSize) throws IOException {
        return new InvertedIndexWithSPIMI(dump.toFile(), dir.resolve("list.bin").toFile(), blocks,
                dir.resolve("titles.bin").toFile(), blockSize);
    }
}

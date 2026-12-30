package io.github.pavlovus.ir.index;

import io.github.pavlovus.ir.positional.PositionalPostings;
import io.github.pavlovus.ir.testkit.Documents;
import io.github.pavlovus.ir.testkit.Documents.Doc;
import io.github.pavlovus.ir.text.DocumentSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static io.github.pavlovus.ir.testkit.Documents.doc;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SpimiIndexerTest {
    @TempDir
    Path dir;

    @Test
    void storesFrequenciesPositionsAndLengths() throws IOException {
        try (Index index = Documents.index(dir, doc("Cape Town", "The cape town cape"), doc("Paris", "city"),
                doc("Мис", "cape"))) {
            Postings cape = index.postings("cape");
            assertArrayEquals(new int[]{0, 2}, cape.docIds());
            assertArrayEquals(new int[]{1, 0}, cape.titleFrequencies());
            assertArrayEquals(new int[]{2, 1}, cape.bodyFrequencies());

            PositionalPostings positions = index.positionalPostings("cape");
            int bodyStart = 1 + IndexFormat.ZONE_GAP;
            assertArrayEquals(new int[]{0, bodyStart + 1, bodyStart + 3}, positions.positions()[0]);

            assertEquals(2, index.documentFrequency("cape"));
            assertEquals(0, index.documentFrequency("unknown"));
            assertEquals(0, index.postings("unknown").size());
            assertEquals(2, index.titleLength(0));
            assertEquals(3, index.bodyLength(0));
            assertEquals("Мис", index.title(2));
            assertEquals(3, index.documentCount());
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 5_000, 100_000})
    void indexDoesNotDependOnBlockSize(long blockSize) throws IOException {
        List<Doc> documents = Documents.random(300, 40, 500, 7);
        Documents.index(dir.resolve("expected"), documents, Long.MAX_VALUE).close();
        Documents.index(dir.resolve("actual"), documents, blockSize).close();

        for (String file : List.of(IndexFormat.DICTIONARY, IndexFormat.POSTINGS, IndexFormat.POSITIONS,
                IndexFormat.DOCUMENTS, IndexFormat.TITLES, IndexFormat.TRIGRAMS))
            assertEquals(-1, Files.mismatch(dir.resolve("expected").resolve(file), dir.resolve("actual").resolve(file)), file);
    }

    @Test
    void replacesPreviousIndexAndLeavesNoTemporaryFiles() throws IOException {
        Documents.index(dir, doc("Old", "old")).close();

        try (Index index = Documents.index(dir, List.of(doc("New", "new"), doc("New 2", "new")), 1)) {
            assertEquals(0, index.documentFrequency("old"));
            assertEquals(2, index.documentFrequency("new"));
        }
        try (Stream<Path> files = Files.list(dir)) {
            assertEquals(Set.of("dictionary.bin", "documents.bin", "positions.bin", "postings.bin", "titles.bin", "trigrams.bin"),
                    files.map(file -> file.getFileName().toString()).collect(Collectors.toSet()));
        }
    }

    @Test
    void failedBuildLeavesNoUsableIndex() throws IOException {
        Documents.index(dir, doc("Old", "old")).close();
        DocumentSource failing = (limit, consumer) -> { throw new IOException("disk error"); };

        assertThrows(IOException.class, () -> SpimiIndexer.build(failing, dir));
        assertFalse(Index.exists(dir));
        assertThrows(IOException.class, () -> Index.open(dir));
    }

    @Test
    void supportsEmptyCollection() throws IOException {
        try (Index index = Documents.index(dir)) {
            assertEquals(0, index.documentCount());
            assertEquals(0, index.postings("any").size());
        }
    }
}

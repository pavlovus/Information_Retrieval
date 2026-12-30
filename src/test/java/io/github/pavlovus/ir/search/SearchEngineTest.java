package io.github.pavlovus.ir.search;

import io.github.pavlovus.ir.index.SpimiIndexer;
import io.github.pavlovus.ir.ranking.DocumentClusters;
import io.github.pavlovus.ir.testkit.WikiDumps;
import io.github.pavlovus.ir.text.WikiDumpSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static io.github.pavlovus.ir.testkit.WikiDumps.page;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** The whole path from a compressed dump to titles of the found articles. */
class SearchEngineTest {
    @TempDir
    Path dir;
    private SearchEngine engine;

    @BeforeEach
    void buildIndex() throws IOException {
        Path dump = WikiDumps.write(dir.resolve("dump.xml.bz2"),
                page("Cape Town", "Cape Town is a city in South Africa"),
                page("Cape Cod", "Cape Cod is a peninsula in Massachusetts"),
                page("Paris", "Paris is the capital city of France"),
                page("South Africa", "South Africa is a country with a cape in the south of Africa"));
        SpimiIndexer.build(new WikiDumpSource(List.of(dump)), dir.resolve("index"));
        engine = SearchEngine.open(dir.resolve("index"));
    }

    @AfterEach
    void close() throws IOException { engine.close(); }

    @Test
    void booleanSearch() {
        assertEquals(List.of("Paris"), titles(engine.booleanSearch("cities AND NOT cape", 10)));
        assertEquals(List.of("Cape Town", "Cape Cod"), titles(engine.booleanSearch("cape", 2)));
        assertEquals(3, engine.booleanSearch("cape", 2).total());
        assertEquals(List.of(), titles(engine.booleanSearch("cape AND unknownword", 10)));
    }

    @Test
    void phraseSearchDoesNotCrossTheTitleBorder() {
        assertEquals(List.of("Cape Town", "South Africa"), titles(engine.phraseSearch("south africa", 10)));
        assertEquals(List.of("Paris"), titles(engine.phraseSearch("city of France", 10)));
        assertEquals(List.of(), titles(engine.phraseSearch("cod cape", 10)));
        assertEquals(List.of("Paris"), titles(engine.proximitySearch("capital /4 france", 10)));
    }

    @Test
    void wildcardSearch() {
        assertEquals(List.of("franc"), engine.expand("Fr*c"));
        assertEquals(List.of("Cape Town", "Paris"), titles(engine.wildcardSearch("cit*", 10)));
        assertEquals(List.of("Cape Town"), titles(engine.wildcardSearch("the cit* cape", 10)));
        assertEquals(List.of(), titles(engine.wildcardSearch("zzz* cape", 10)));
        assertEquals(List.of(), titles(engine.wildcardSearch("the", 10)));
    }

    @Test
    void rankedSearch() {
        for (SearchEngine.Ranking ranking : SearchEngine.Ranking.values())
            assertEquals("Cape Cod", engine.rankedSearch("cape cod", ranking, 10).get(0).title(), ranking.name());

        DocumentClusters clusters = DocumentClusters.build(engine.index(), 1);
        assertEquals("Paris", engine.prunedSearch("paris", clusters, 1, 10).get(0).title());
    }

    private static List<String> titles(SearchEngine.Result result) {
        return result.hits().stream().map(SearchEngine.Hit::title).toList();
    }
}

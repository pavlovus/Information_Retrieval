package io.github.pavlovus.ir.search;

import io.github.pavlovus.ir.index.Index;
import io.github.pavlovus.ir.ranking.Bm25;
import io.github.pavlovus.ir.ranking.RankedSearcher;
import io.github.pavlovus.ir.ranking.ScoredDocument;
import io.github.pavlovus.ir.testkit.Documents;
import io.github.pavlovus.ir.text.Tokenizer;
import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.AnalyzerWrapper;
import org.apache.lucene.analysis.en.EnglishAnalyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.BooleanClause.Occur;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.PhraseQuery;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.WildcardQuery;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Uses Lucene as an oracle: both engines index the same random documents and must answer the same. */
class LuceneComparisonTest {
    private static final String FIELD = "text";
    private static final int VOCABULARY = 300;
    private static final int ALL = 1_000_000;

    private static SearchEngine engine;
    private static DirectoryReader reader;
    private static IndexSearcher lucene;

    @BeforeAll
    static void buildBothIndexes(@TempDir Path dir) throws IOException {
        // Lucene stores lengths up to 40 exactly and rounds longer ones, so documents are kept short.
        List<Documents.Doc> documents = Documents.random(2000, 35, VOCABULARY, 11);
        engine = new SearchEngine(Documents.index(dir, documents, 20_000));

        Analyzer analyzer = new AnalyzerWrapper(Analyzer.PER_FIELD_REUSE_STRATEGY) {
            private final Analyzer english = new EnglishAnalyzer();

            @Override
            protected Analyzer getWrappedAnalyzer(String field) { return english; }

            @Override
            public int getPositionIncrementGap(String field) { return 100; }
        };
        ByteBuffersDirectory directory = new ByteBuffersDirectory();
        try (IndexWriter writer = new IndexWriter(directory, new IndexWriterConfig(analyzer))) {
            for (Documents.Doc document : documents) {
                Document copy = new Document();
                copy.add(new TextField(FIELD, document.title(), Field.Store.NO));
                copy.add(new TextField(FIELD, document.body(), Field.Store.NO));
                writer.addDocument(copy);
            }
            writer.forceMerge(1);
        }
        reader = DirectoryReader.open(directory);
        lucene = new IndexSearcher(reader);
    }

    @AfterAll
    static void close() throws IOException {
        engine.close();
        reader.close();
    }

    @Test
    void bm25GivesTheSameScores() throws IOException {
        Index index = engine.index();
        RankedSearcher searcher = new RankedSearcher(index, Tokenizer.english(), new Bm25(index, 1.2, 0.75, 1));
        Random random = new Random(1);

        for (int i = 0; i < 200; i++) {
            String[] words = Documents.words(random, 1 + random.nextInt(4), VOCABULARY).split(" ");
            BooleanQuery.Builder query = new BooleanQuery.Builder();
            for (String word : words) query.add(term(word), Occur.SHOULD);

            Map<Integer, Double> expected = new HashMap<>();
            for (ScoreDoc hit : lucene.search(query.build(), ALL).scoreDocs) expected.put(hit.doc, (double) hit.score);
            List<ScoredDocument> actual = searcher.search(String.join(" ", words), ALL);

            assertEquals(expected.size(), actual.size());
            for (ScoredDocument hit : actual) assertEquals(expected.get(hit.docId()), hit.score(), 1e-4);
        }
    }

    @Test
    void phrasesMatchTheSameDocuments() throws IOException {
        Random random = new Random(2);
        int matches = 0;
        for (int i = 0; i < 500; i++) {
            String phrase = Documents.words(random, 2 + random.nextInt(2), 30);
            matches += assertSameTotal(new PhraseQuery(FIELD, phrase.split(" ")), engine.phraseSearch(phrase, 1), phrase);
        }
        assertTrue(matches > 100, "queries must not be trivial");
    }

    @Test
    void booleanQueriesMatchTheSameDocuments() throws IOException {
        Random random = new Random(3);
        for (int i = 0; i < 300; i++) {
            String a = Documents.word(random, 50), b = Documents.word(random, 50), c = Documents.word(random, 50);
            // (a OR b) AND NOT c
            Query either = new BooleanQuery.Builder().add(term(a), Occur.SHOULD).add(term(b), Occur.SHOULD).build();
            Query query = new BooleanQuery.Builder().add(either, Occur.MUST).add(term(c), Occur.MUST_NOT).build();
            String text = "(" + a + " OR " + b + ") AND NOT " + c;

            assertSameTotal(query, engine.booleanSearch(text, 1), text);
        }
    }

    @Test
    void wildcardsMatchTheSameDocuments() throws IOException {
        for (String pattern : List.of("w1*", "*9q", "w*2*q", "*5*", "w12q", "x*"))
            assertSameTotal(new WildcardQuery(new Term(FIELD, pattern)), engine.wildcardSearch(pattern, 1), pattern);
    }

    private static int assertSameTotal(Query query, SearchEngine.Result actual, String message) throws IOException {
        int expected = lucene.count(query);
        assertEquals(expected, actual.total(), message);
        return expected;
    }

    private static Query term(String word) { return new TermQuery(new Term(FIELD, word)); }
}

package io.github.pavlovus.ir.ranking;

import io.github.pavlovus.ir.index.Index;
import io.github.pavlovus.ir.index.Postings;
import io.github.pavlovus.ir.index.TermWeighting;
import io.github.pavlovus.ir.testkit.Documents;
import io.github.pavlovus.ir.text.Tokenizer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;

import static io.github.pavlovus.ir.testkit.Documents.doc;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RankingTest {
    private static final Tokenizer TOKENIZER = Tokenizer.english();

    @TempDir
    Path dir;

    @Test
    void tfIdfWeighsZonesAndCountsDocumentsOnce() throws IOException {
        try (Index index = Documents.index(dir, doc("Cape Town", "cape town city"), doc("Cape Cod", "cape cod cape"),
                doc("Paris", "city"))) {
            List<ScoredDocument> found = new RankedSearcher(index, TOKENIZER, RankingModel.tfIdf(index)).search("cape", 10);

            assertArrayEquals(new int[]{1, 0}, docIds(found));
            assertEquals(Math.log(4.0 / 2) * (0.7 + 2 * 0.3), found.get(0).score(), 1e-9);
        }
    }

    @Test
    void cosineOfDocumentWithItselfIsTheHighest() throws IOException {
        List<Documents.Doc> documents = Documents.random(200, 30, 300, 3);
        try (Index index = Documents.index(dir, documents, Long.MAX_VALUE)) {
            RankedSearcher searcher = new RankedSearcher(index, TOKENIZER, RankingModel.cosine(index));

            // Title weight is 0.7 and body weight is 0.3, so this query is proportional to the document vector
            for (int docId = 0; docId < 20; docId++) {
                String query = (documents.get(docId).title() + " ").repeat(7) + (documents.get(docId).body() + " ").repeat(3);
                double best = searcher.search(query, 1).get(0).score();
                int expected = docId;
                double own = searcher.search(query, 200).stream().filter(d -> d.docId() == expected).findFirst().orElseThrow().score();
                assertEquals(best, own, best * 1e-6);
                assertEquals(10 * index.norm(docId), own, own * 1e-5);
            }
        }
    }

    @Test
    void unknownWordsDoNotSpoilTheQuery() throws IOException {
        try (Index index = Documents.index(dir, doc("A", "cape"), doc("B", "bay"))) {
            RankedSearcher searcher = new RankedSearcher(index, TOKENIZER, RankingModel.bm25(index));

            assertArrayEquals(new int[]{0}, docIds(searcher.search("cape unknownword", 10)));
            assertEquals(List.of(), searcher.search("unknownword", 10));
            assertEquals(List.of(), searcher.search("the", 10));
            assertThrows(IllegalArgumentException.class, () -> searcher.search("cape", 0));
        }
    }

    @Test
    void prunedSearchReturnsSubsetAndMoreProbesNeverHurt() throws IOException {
        try (Index index = Documents.index(dir, Documents.random(400, 30, 2000, 5), Long.MAX_VALUE)) {
            DocumentClusters clusters = DocumentClusters.build(index, 1);
            RankedSearcher exhaustive = new RankedSearcher(index, TOKENIZER, RankingModel.cosine(index));
            ClusterPrunedSearcher all = new ClusterPrunedSearcher(index, TOKENIZER, clusters, clusters.size());
            ClusterPrunedSearcher one = new ClusterPrunedSearcher(index, TOKENIZER, clusters, 1);

            assertEquals(20, clusters.size());
            Random random = new Random(9);
            for (int i = 0; i < 100; i++) {
                String query = Documents.words(random, 2, 2000);
                List<ScoredDocument> expected = exhaustive.search(query, 10);
                // Pruned results are a subset of all matches, so at every rank the score cannot be better
                List<ScoredDocument> pruned = one.search(query, 10);
                assertTrue(pruned.size() <= expected.size());
                for (int j = 0; j < pruned.size(); j++) assertTrue(pruned.get(j).score() <= expected.get(j).score() + 1e-9);

                List<ScoredDocument> wide = all.search(query, 10);
                assertTrue(wide.size() >= pruned.size());
                for (int j = 0; j < pruned.size(); j++) assertTrue(wide.get(j).score() >= pruned.get(j).score() - 1e-9);
            }
        }
    }

    @Test
    void clustersDoNotDependOnBatchSizeAndSurviveSaving() throws IOException {
        try (Index index = Documents.index(dir, Documents.random(300, 30, 500, 5), Long.MAX_VALUE)) {
            DocumentClusters expected = DocumentClusters.build(index, 1);
            DocumentClusters batched = DocumentClusters.build(index, 1, 100);
            expected.save(dir.resolve("clusters.bin"));
            DocumentClusters loaded = DocumentClusters.load(dir.resolve("clusters.bin"));

            for (int docId = 0; docId < index.documentCount(); docId++) {
                assertEquals(expected.clusterOf(docId), batched.clusterOf(docId));
                assertEquals(expected.clusterOf(docId), loaded.clusterOf(docId));
            }
        }
    }

    @Test
    void everyDocumentFollowsTheMostSimilarLeader() throws IOException {
        try (Index index = Documents.index(dir, Documents.random(300, 30, 3000, 8), Long.MAX_VALUE)) {
            DocumentClusters clusters = DocumentClusters.build(index, 1);
            double[][] vectors = new double[index.documentCount()][index.terms().size()];
            for (int termId = 0; termId < index.terms().size(); termId++) {
                Postings postings = index.postings(termId);
                for (int i = 0; i < postings.size(); i++)
                    vectors[postings.docIds()[i]][termId] = TermWeighting.weight(postings.titleFrequencies()[i],
                            postings.bodyFrequencies()[i], postings.size(), index.documentCount());
            }

            for (int docId = 0; docId < vectors.length; docId++) {
                double best = 0;
                for (int cluster = 0; cluster < clusters.size(); cluster++)
                    best = Math.max(best, cosine(vectors[docId], vectors[clusters.leader(cluster)]));

                int own = clusters.clusterOf(docId);
                assertEquals(best, own < 0 ? 0 : cosine(vectors[docId], vectors[clusters.leader(own)]), 1e-5);
            }
        }
    }

    private static double cosine(double[] a, double[] b) {
        double product = 0, squaredA = 0, squaredB = 0;
        for (int i = 0; i < a.length; i++) {
            product += a[i] * b[i];
            squaredA += a[i] * a[i];
            squaredB += b[i] * b[i];
        }
        return product / Math.sqrt(squaredA * squaredB);
    }

    @Test
    void clusteringSupportsTinyCollections() throws IOException {
        try (Index index = Documents.index(dir)) { assertEquals(0, DocumentClusters.build(index, 1).size()); }
        try (Index index = Documents.index(dir, doc("A", "unique"))) {
            DocumentClusters clusters = DocumentClusters.build(index, 1);
            assertArrayEquals(new int[]{0},
                    docIds(new ClusterPrunedSearcher(index, TOKENIZER, clusters, 1).search("unique", 5)));
        }
    }

    private static int[] docIds(List<ScoredDocument> documents) {
        return documents.stream().mapToInt(ScoredDocument::docId).toArray();
    }
}

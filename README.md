# Information Retrieval

[![build](https://github.com/pavlovus/Information_Retrieval/actions/workflows/build.yml/badge.svg)](https://github.com/pavlovus/Information_Retrieval/actions/workflows/build.yml)

A full-text search engine written from scratch in Java 17. It indexes text files and whole Wikipedia dumps in
bounded memory and answers ranked, boolean, phrase, proximity and wildcard queries from an index on disk.

The index structures, compression, query processing and ranking are implemented here. Libraries only prepare the
input: Lucene's `EnglishAnalyzer` splits text into stems and Apache Tika extracts text from files. In tests Lucene
also acts as an oracle: both engines get the same random documents and queries and must give the same answers.

## Quick start

You need Java 17 or newer. The repository includes a sample of 200 Wikipedia articles.

```console
$ ./mvnw package
$ alias ir='java -jar target/ir.jar'

$ ir index samples/simplewiki-sample.xml.bz2 index
$ ir search index theory of computation and logic -n 3
  1. Mathematics                                        5.302
  2. Computer science                                   5.217
  3. Platonic realism                                   3.466
Top 3 in 63.8 ms

$ ir search index -m boolean "(sausage OR cheese) AND NOT france"
  1. Breakfast sausage
  2. Continent
  3. Chorizo
  4. Food
4 found in 45.8 ms
```

| Mode (`-m`) | Example | Finds |
|---|---|---|
| `ranked` (default) | `south african wine` | the most relevant documents: BM25, or `-r cosine`, `-r tfidf` |
| `boolean` | `(wine OR beer) AND NOT france` | documents that satisfy the expression |
| `phrase` | `cape of good hope` | words in exactly this order |
| `proximity` | `wine /5 africa` | words at most 5 positions apart, in any order |
| `wildcard` | `vin*yard afric*` | documents with terms that match every pattern |

Without a query, `ir search index` reads queries interactively. `ir --help` lists the other commands and options.

To index the whole Simple English Wikipedia, download
[the dump](https://dumps.wikimedia.org/simplewiki/latest/simplewiki-latest-pages-articles.xml.bz2) and pass it to
`ir index` as it is, without unpacking. Directories with txt, html, pdf, fb2 and epub files work too.

## How it works

```mermaid
flowchart LR
    dump[Wikipedia dump] --> tokenizer[Tokenizer]
    files[Text files] --> tokenizer
    tokenizer --> block[SPIMI block<br>in memory]
    block -- block is full --> disk[(Sorted blocks)]
    disk -- k-way merge --> index[(Index)]
    index --> bool[Boolean]
    index --> phrase[Phrase and proximity]
    index --> wildcard[Wildcard]
    index --> ranked[BM25, TF-IDF, cosine]
    index --> pruned[Cluster pruning]
```

**Indexing** uses SPIMI (single-pass in-memory indexing). Postings are compressed as they are added to a block in
memory. A full block is sorted and written to disk, and at the end all blocks are merged. Each block covers its own
range of documents, so the merge copies compressed bytes and only re-encodes the first gap of every block.

**The index** keeps the dictionary in memory and reads postings from disk on demand:

* the dictionary is front-coded in blocks of four terms;
* postings hold document gaps and separate term frequencies for the title and the body in variable byte code;
* positions are in a separate file, so queries that do not need them do not read them.

**Cluster pruning** is an approximate search. About √N random documents become leaders, and every other document
follows the most similar one. A query is compared with the leaders first, and only the nearest clusters are scored.

| Package | Contents |
|---|---|
| [`text`](src/main/java/io/github/pavlovus/ir/text) | streaming readers of dumps and files, tokenizer |
| [`index`](src/main/java/io/github/pavlovus/ir/index) | SPIMI blocks, merging, on-disk format |
| [`compression`](src/main/java/io/github/pavlovus/ir/compression) | variable byte code, front-coded dictionary |
| [`bool`](src/main/java/io/github/pavlovus/ir/bool) | query parser, posting list operations, incidence matrix |
| [`positional`](src/main/java/io/github/pavlovus/ir/positional) | phrase and proximity matching, biword index |
| [`wildcard`](src/main/java/io/github/pavlovus/ir/wildcard) | trie, permuterm and trigram indexes |
| [`ranking`](src/main/java/io/github/pavlovus/ir/ranking) | BM25, TF-IDF, cosine, cluster pruning |
| [`search`](src/main/java/io/github/pavlovus/ir/search), [`cli`](src/main/java/io/github/pavlovus/ir/cli) | facade over one index and the command line |

Some structures are simpler alternatives and are not used by the command line: the incidence matrix, the biword
index, the trie and permuterm indexes, `Dictionary`, and `InvertedIndex` and `PositionalIndex` for small collections.

## Measurements

Simple English Wikipedia, December 2026: a 345 MB archive with 286,945 articles, 125 million tokens and 3.2 million
distinct terms. Measured on an Apple M1 with 16 GB of memory and Java 24.

Building the index, clusters included, takes under 4 minutes with a peak of 1.3 GB of memory. `ir stats` compares its
parts with a plain layout of 32-bit integers:

| | Plain | Stored | Ratio |
|---|---:|---:|---:|
| Dictionary | 48 MB | 27 MB | 1.8x |
| Postings | 580 MB | 163 MB | 3.5x |
| Positions | 478 MB | 178 MB | 2.7x |

`ir bench` runs 300 queries made of random article titles in a warmed-up JVM:

| | p50, ms | p95, ms | recall@10 |
|---|---:|---:|---:|
| Boolean AND | 0.18 | 1.53 | |
| Phrase | 0.35 | 5.89 | |
| BM25 | 0.89 | 3.71 | |
| Cosine, exhaustive | 0.57 | 3.19 | 1.00 |
| Cosine, 1 of 535 clusters | 1.05 | 2.60 | 0.42 |
| Cosine, 4 of 535 clusters | 1.22 | 3.10 | 0.50 |
| Cosine, 16 of 535 clusters | 1.80 | 5.03 | 0.55 |
| Cosine, 64 of 535 clusters | 1.07 | 3.26 | 0.58 |

Latency varies between runs by up to a millisecond, so small differences mean nothing.

Cluster pruning does not pay off here. It skips scoring but still has to decode the full posting lists, and scoring is
cheap, so queries do not get faster, while about half of the true top 10 is lost. Short queries share no terms with most
leaders, which is why probing more clusters helps little. To be useful, the postings would have to be stored by
cluster.

## Tests

`./mvnw test` runs in a few seconds and needs no downloads. The most valuable tests are:

* [`LuceneComparisonTest`](src/test/java/io/github/pavlovus/ir/search/LuceneComparisonTest.java): BM25 scores and the
  numbers of phrase, boolean and wildcard matches are the same as in Lucene on 2,000 random documents;
* [`SpimiIndexerTest`](src/test/java/io/github/pavlovus/ir/index/SpimiIndexerTest.java): the index is byte-for-byte
  the same whether it was built from one block or from hundreds;
* [`WildcardSearchTest`](src/test/java/io/github/pavlovus/ir/wildcard/WildcardSearchTest.java): three different
  wildcard indexes agree with regular expressions on 1,000 random patterns.

## Limitations

* English only: stemming and stop words are fixed.
* Wikitext is indexed as it is, so template names and markup become terms too.
* Wildcards match stems: `comput*` works, `computing*` finds nothing.
* An index cannot be updated, only built again. Indexing uses one thread.

## Background

The project grew out of practical assignments for the Information Retrieval course at the National University of
Kyiv-Mohyla Academy. The algorithms follow *Introduction to Information Retrieval* by Manning, Raghavan and Schütze.

## License

The code is under the [MIT license](LICENSE). The sample articles are from Wikipedia and are under
[CC BY-SA 4.0](samples/README.md).

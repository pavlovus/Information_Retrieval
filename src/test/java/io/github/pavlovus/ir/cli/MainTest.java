package io.github.pavlovus.ir.cli;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MainTest {
    private static final String TEXTS = "samples/texts";

    private final StringWriter output = new StringWriter();
    private String index;

    @BeforeEach
    void setUp(@TempDir Path dir) { index = dir.resolve("index").toString(); }

    @Test
    void indexesAndSearchesInEveryMode() {
        assertEquals(0, run("index", TEXTS, index, "--clusters"));

        assertTrue(search("eternal", "summer").contains("1. sonnet-18.txt"));
        assertTrue(search("summer", "--probes", "1").contains("sonnet-18.txt"));
        assertTrue(search("-m", "boolean", "love AND NOT summer").contains("sonnet-116.txt"));
        assertTrue(search("-m", "phrase", "full of sound and fury").contains("macbeth-tomorrow.txt"));
        assertTrue(search("-m", "proximity", "slings /5 fortune").contains("hamlet-to-be.txt"));
        assertTrue(search("-m", "wildcard", "temp*").contains("2 found"));
        assertTrue(search("unknownword").contains("Top 0"));

        assertEquals(0, run("stats", index));
        assertTrue(output.toString().contains("Dictionary"));

        assertEquals(0, run("bench", index, "--queries", "3"));
        assertTrue(output.toString().contains("recall@10"));
    }

    @Test
    void refusesToOverwriteWithoutForce() throws IOException {
        assertEquals(0, run("index", TEXTS, index));
        assertEquals(1, run("index", TEXTS, index));
        assertTrue(output.toString().contains("--force"));
        assertEquals(0, run("index", TEXTS, index, "--force", "--limit", "1"));
    }

    @Test
    void neverTouchesForeignDirectories(@TempDir Path foreign) throws IOException {
        Files.writeString(foreign.resolve("titles.bin"), "mine");

        assertEquals(1, run("index", TEXTS, foreign.toString(), "--force"));
        assertEquals("mine", Files.readString(foreign.resolve("titles.bin")));
    }

    @Test
    void explainsMistakesInOneLine() {
        assertEquals(1, run("search", index, "word"));
        assertTrue(output.toString().contains("No complete index"));

        run("index", TEXTS, index);
        assertEquals(1, run("search", index, "-m", "boolean", "(love"));
        assertEquals("Error: Missing ')'", output.toString().trim());
        assertEquals(1, run("search", index, "love", "--probes", "1"));
        assertTrue(output.toString().contains("--clusters"));
        assertEquals(1, run("index", "no-such-file", index + "2"));
        assertFalse(output.toString().contains("\tat "));
    }

    private String search(String... args) {
        String[] command = new String[args.length + 2];
        command[0] = "search";
        command[1] = index;
        System.arraycopy(args, 0, command, 2, args.length);
        assertEquals(0, run(command), output.toString());
        return output.toString();
    }

    /** Runs a command and keeps only its own output. */
    private int run(String... args) {
        output.getBuffer().setLength(0);
        CommandLine commandLine = Main.commandLine();
        PrintWriter writer = new PrintWriter(output, true);
        commandLine.setOut(writer).setErr(writer);
        return commandLine.execute(args);
    }
}

package io.github.pavlovus.ir.cli;

import picocli.CommandLine;
import picocli.CommandLine.Command;

import java.io.IOException;
import java.io.UncheckedIOException;

@Command(name = "ir", mixinStandardHelpOptions = true, version = "1.0.0",
        description = "Full-text search engine for text files and Wikipedia dumps.",
        subcommands = {IndexCommand.class, SearchCommand.class, StatsCommand.class, BenchCommand.class})
public final class Main {
    public static void main(String[] args) { System.exit(commandLine().execute(args)); }

    static CommandLine commandLine() {
        return new CommandLine(new Main())
                .setCaseInsensitiveEnumValuesAllowed(true)
                .setExecutionExceptionHandler((exception, command, parseResult) -> {
                    // Wrong input and disk failures are explained in one line, anything else is a bug with a stack trace
                    if (!(exception instanceof IOException || exception instanceof UncheckedIOException
                            || exception instanceof IllegalArgumentException)) throw exception;
                    command.getErr().println("Error: " + exception.getMessage());
                    return CommandLine.ExitCode.SOFTWARE;
                });
    }
}

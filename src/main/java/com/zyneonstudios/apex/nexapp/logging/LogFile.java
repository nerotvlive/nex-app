package com.zyneonstudios.apex.nexapp.logging;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/**
 * Writes the log to {@code latest.log}. The log of the last start is kept as {@code previous.log}.
 */
final class LogFile {

    /** The log file. */
    private final Path file;
    /** Where messages go if the file can't be written. */
    private final PrintStream fallback;
    /** The open file, {@code null} once it failed. */
    private BufferedWriter writer;

    /**
     * @param directory the log directory
     * @param fallback  the stream for problems with the file itself
     * @throws IOException if the file can't be created
     */
    LogFile(Path directory, PrintStream fallback) throws IOException {
        this.fallback = fallback;
        Files.createDirectories(directory);
        this.file = directory.resolve("latest.log");
        if (Files.exists(file)) {
            Files.move(file, directory.resolve("previous.log"), StandardCopyOption.REPLACE_EXISTING);
        }
        writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
    }

    /**
     * @param line the formatted entry
     */
    synchronized void write(String line) {
        if (writer == null) return;
        try {
            writer.write(line);
            writer.newLine();
            writer.flush();
        } catch (IOException e) {
            fallback.println("Failed to write the log file " + file + ", file logging is disabled: " + e.getMessage());
            close();
        }
    }

    /** Closes the file. Later writes are ignored. */
    synchronized void close() {
        if (writer == null) return;
        try {
            writer.close();
        } catch (IOException ignored) {
        }
        writer = null;
    }
}

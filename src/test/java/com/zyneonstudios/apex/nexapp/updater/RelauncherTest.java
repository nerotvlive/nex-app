package com.zyneonstudios.apex.nexapp.updater;

import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** Runs the restart script for Linux and macOS against a temporary folder. */
@Timeout(20)
class RelauncherTest {

    /** The folder the script works in. */
    @TempDir
    Path directory;

    /** The script waits for the old process, swaps the folders, removes the staging folder and starts the app. */
    @Test
    void swapsFolders() throws Exception {
        assumeFalse(OperatingSystem.isWindows());
        Path target = Files.createDirectories(directory.resolve("app"));
        Files.writeString(target.resolve("version"), "old");
        Path staging = Files.createDirectories(directory.resolve(".nex-app-update-2"));
        Path replacement = Files.createDirectories(staging.resolve("app"));
        Files.writeString(replacement.resolve("version"), "new");
        Path started = directory.resolve("started");
        run(Relauncher.swap(replacement, target), started);
        assertEquals("new", Files.readString(target.resolve("version")));
        assertFalse(Files.exists(staging));
        assertFalse(Files.exists(directory.resolve("app.nex-old")));
        assertTrue(Files.exists(started));
    }

    /** If the replacement is missing, the old folder stays and the app starts anyway. */
    @Test
    void keepsOldFolderIfSwapFails() throws Exception {
        assumeFalse(OperatingSystem.isWindows());
        Path target = Files.createDirectories(directory.resolve("app"));
        Files.writeString(target.resolve("version"), "old");
        Path started = directory.resolve("started");
        run(Relauncher.swap(directory.resolve("missing").resolve("app"), target), started);
        assertEquals("old", Files.readString(target.resolve("version")));
        assertTrue(Files.exists(started));
    }

    /** The script removes the old jar before it starts the new one. */
    @Test
    void removesFile() throws Exception {
        assumeFalse(OperatingSystem.isWindows());
        Path old = Files.writeString(directory.resolve("old.jar"), "old");
        Path started = directory.resolve("started");
        run(Relauncher.remove(old), started);
        assertFalse(Files.exists(old));
        assertTrue(Files.exists(started));
    }

    /** Arguments with spaces reach the started program unchanged. */
    @Test
    void keepsArguments() throws Exception {
        assumeFalse(OperatingSystem.isWindows());
        Path started = directory.resolve("started");
        run(Relauncher.start(), started, "-p", "/home/some user/NEX App");
        assertEquals("-p|/home/some user/NEX App|", Files.readString(started).strip());
    }

    /**
     * Runs the script for a process that has already quit and waits until it is done.
     *
     * @param operation the operation
     * @param started   the file the started program writes its arguments to
     * @param arguments the arguments of the started program
     * @throws IOException          if the script can't be written or run
     * @throws InterruptedException if waiting is interrupted
     */
    private void run(List<String> operation, Path started, String... arguments) throws IOException, InterruptedException {
        Process finished = new ProcessBuilder("true").start();
        finished.waitFor();
        Path script = directory.resolve("restart.sh");
        Files.writeString(script, Relauncher.UNIX_SCRIPT, StandardCharsets.UTF_8);
        List<String> command = new ArrayList<>(List.of("/bin/sh", "-c", "printf '%s|' \"$@\" > \"$0\"", started.toString()));
        command.addAll(List.of(arguments));
        Process process = new ProcessBuilder(Relauncher.processCommand(false, script, finished.pid(), operation, command))
                .redirectErrorStream(true)
                .start();
        process.getInputStream().readAllBytes();
        assertEquals(0, process.waitFor());
    }
}

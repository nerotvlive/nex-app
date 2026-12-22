package com.zyneonstudios.apex.nexapp.integrations.zyndex.instance;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the console output of games and the search for crash reports.
 */
class GameLogsTest {

    /** A temporary folder per test. */
    @TempDir
    Path folder;

    /**
     * Lines are read from a number on; old lines are dropped beyond the limit and old ended sessions are forgotten.
     */
    @Test
    void keepsLinesAndSessions() {
        GameLogs logs = new GameLogs();
        String session = logs.open("pack");
        logs.numbered("pack", session, 1);
        for (int line = 0; line < GameLogs.MAX_LINES + 5; line++) {
            logs.add("pack", session, "line " + line);
        }
        GameLogs.Chunk chunk = logs.read("pack", session, 0);
        assertEquals(5, chunk.first());
        assertEquals("line 5", chunk.lines().getFirst());
        assertEquals(GameLogs.MAX_CHUNK, chunk.lines().size());
        assertTrue(chunk.running());
        assertEquals(GameLogs.MAX_LINES + 5, logs.read("pack", session, GameLogs.MAX_LINES + 5).next());

        logs.close("pack", session, 1);
        assertFalse(logs.read("pack", session, 0).running());
        assertEquals(1, logs.sessions("pack").getFirst().exitCode());
        for (int index = 0; index < GameLogs.MAX_ENDED; index++) {
            logs.close("pack", logs.open("pack"), 0);
        }
        assertNull(logs.read("pack", session, 0));
        assertEquals(GameLogs.MAX_ENDED, logs.sessions("pack").size());
    }

    /**
     * The newest crash report written after the start is found, older ones are ignored.
     *
     * @throws Exception if a file can't be written
     */
    @Test
    void findsTheCrashReport() throws Exception {
        Path reports = Files.createDirectories(folder.resolve("crash-reports"));
        Path old = Files.writeString(reports.resolve("crash-old.txt"), "old");
        Files.setLastModifiedTime(old, FileTime.fromMillis(1_000));
        long started = System.currentTimeMillis();
        assertNull(InstanceRunner.crashReport(folder, started));
        Files.writeString(reports.resolve("crash-new.txt"), "new");
        assertEquals("crash-reports/crash-new.txt", InstanceRunner.crashReport(folder, started));
    }
}

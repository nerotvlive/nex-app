package com.zyneonstudios.apex.nexapp.metrics;

import com.zyneonstudios.apex.nexapp.utils.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests {@link Metrics}.
 */
class MetricsTest {

    /** A folder that is deleted after the test. */
    @TempDir
    Path folder;

    /**
     * The start of Java is the first mark and counts from the start of the process, which is not after it.
     */
    @Test
    void startsWithJava() {
        long jvmStart = Metrics.get().snapshot().path("startup").path("jvmStart").asLong(-1);
        assertTrue(jvmStart >= 0);
    }

    /**
     * An action waiting for a mark runs once the mark is reached, and at once if it already was.
     */
    @Test
    void runsActionsAfterMarks() {
        Metrics metrics = Metrics.get();
        List<String> ran = new ArrayList<>();
        metrics.onMark("testActionPhase", () -> ran.add("waiting"));
        assertTrue(ran.isEmpty());
        metrics.mark("testActionPhase");
        metrics.mark("testActionPhase");
        metrics.onMark("testActionPhase", () -> ran.add("late"));
        assertEquals(List.of("waiting", "late"), ran);
    }

    /**
     * Marks count once, commands and pages only count after enabling, and the session file gets one JSON object per
     * line.
     *
     * @throws IOException if the file can't be read
     */
    @Test
    void recordsAfterEnabling() throws IOException {
        Metrics metrics = Metrics.get();
        metrics.mark("testPhase");
        long first = metrics.snapshot().path("startup").path("testPhase").asLong();
        metrics.mark("testPhase");
        assertEquals(first, metrics.snapshot().path("startup").path("testPhase").asLong());
        metrics.mark("future", System.currentTimeMillis() + 3_600_000);
        assertFalse(metrics.snapshot().path("startup").has("future"));

        metrics.enable(folder);
        assertTrue(metrics.enabled());
        metrics.command("test.command", 2_000_000);
        metrics.command("test.command", 4_000_000);
        metrics.page("/library", 12.345, true);
        ObjectNode values = Json.object();
        values.put("domNodes", 1234);
        values.put("text", "ignored");
        metrics.frontend(values);

        ObjectNode snapshot = metrics.snapshot();
        assertTrue(snapshot.path("enabled").asBoolean());
        assertTrue(snapshot.path("memory").path("heapUsedMb").asDouble() > 0);
        ObjectNode command = (ObjectNode) snapshot.path("commands").get(0);
        assertEquals("test.command", command.path("name").asString());
        assertEquals(2, command.path("count").asInt());
        assertEquals(3.0, command.path("avgMs").asDouble());
        assertEquals(12.35, snapshot.path("pages").get(0).path("ms").asDouble());
        assertEquals(1234, snapshot.path("frontend").path("domNodes").asInt());
        assertFalse(snapshot.path("frontend").has("text"));

        List<Path> files;
        try (var list = Files.list(folder)) {
            files = list.toList();
        }
        assertEquals(1, files.size());
        List<String> lines = Files.readAllLines(files.getFirst());
        assertEquals("session", Json.mapper().readTree(lines.getFirst()).path("type").asString());
        assertTrue(lines.stream().anyMatch(line -> line.contains("\"testPhase\"")));
        assertTrue(lines.stream().anyMatch(line -> line.contains("\"page\"")));
    }
}

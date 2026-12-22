package com.zyneonstudios.apex.nexapp.integrations.nex;

import com.zyneonstudios.apex.nexapp.utils.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the list of added indexes.
 */
class ZyndexSourcesTest {

    /** A folder for the list. */
    @TempDir
    Path folder;

    /**
     * @return a list whose indexes all load with the title {@code Test}, except {@code https://bad.example/}
     */
    private ZyndexSources sources() {
        return new ZyndexSources(folder.resolve("sources.json"), null, (url, cache) -> new RemoteZyndex(url, cache, address -> {
            if (address.startsWith("https://bad.example/")) throw new IOException("404");
            return Json.object().put("formatVersion", 2).put("title", "Test");
        }, System::currentTimeMillis));
    }

    /**
     * Sources are added after a check, kept in the file, changed and removed.
     *
     * @throws Exception if the test fails
     */
    @Test
    void addsChangesAndRemoves() throws Exception {
        ZyndexSources sources = sources();
        ZyndexSources.Source added = sources.add("", "#FF0000", "https://example.org/index.json", List.of());
        assertEquals("Test", added.name());
        assertEquals("#ff0000", added.color());
        assertTrue(added.id().startsWith(ZyndexSources.PREFIX));
        assertNotNull(sources.reader(added.id()));
        ZyndexSources again = sources();
        assertEquals(added, again.get(added.id()));
        assertEquals("Mine", again.change(added.id(), "Mine", "#00ff00").name());
        assertTrue(again.remove(added.id()));
        assertNull(sources().get(added.id()));
    }

    /**
     * Unsafe, broken, known and forbidden addresses are refused.
     *
     * @throws Exception if the test fails
     */
    @Test
    void refusesBadSources() throws Exception {
        ZyndexSources sources = sources();
        assertThrows(IllegalArgumentException.class, () -> sources.add("A", "#ff0000", "http://example.org/index.json", List.of()));
        assertThrows(IllegalArgumentException.class, () -> sources.add("A", "red", "https://example.org/index.json", List.of()));
        assertThrows(IOException.class, () -> sources.add("A", "#ff0000", "https://bad.example/index.json", List.of()));
        assertThrows(IllegalArgumentException.class, () -> sources.add("A", "#ff0000", "https://nex.example/index.json", List.of("https://nex.example/index.json")));
        sources.add("A", "#ff0000", "https://example.org/index.json", List.of());
        assertThrows(IllegalArgumentException.class, () -> sources.add("B", "#ff0000", "https://example.org/index.json", List.of()));
    }
}

package com.zyneonstudios.apex.nexapp.integrations.nex;

import com.zyneonstudios.apex.nexapp.utils.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests the reader of Zyndex 2 indexes.
 */
class RemoteZyndexTest {

    /** The address of the index in the tests. */
    private static final String INDEX = "https://example.org/zyndex/index.json";

    /** A folder for the kept copies. */
    @TempDir
    Path cache;

    /**
     * @return an index with one project
     */
    private static ObjectNode index() {
        ObjectNode index = Json.object().put("formatVersion", 2).put("id", "test");
        index.putArray("resources").addObject().put("id", "pack").put("slug", "the-pack").put("project", "projects/pack.json");
        return index;
    }

    /**
     * @return the project of {@link #index()} with a release and a beta
     */
    private static ObjectNode project() {
        ObjectNode project = Json.object().put("formatVersion", 2).put("id", "pack").put("type", "MOD_PACK");
        project.putArray("versions").addObject().put("id", "1.0-26.4-fabric").put("published", "2026-01-01T00:00:00Z");
        project.putArray("betaVersions").addObject().put("id", "1.1-26.4-fabric").put("published", "2026-02-01T00:00:00Z");
        project.putArray("alphaVersions");
        return project;
    }

    /**
     * Projects are found by id and slug, their file is resolved relative to the index, versions by id.
     *
     * @throws Exception if the test fails
     */
    @Test
    void readsProjectsAndVersions() throws Exception {
        Map<String, ObjectNode> files = new HashMap<>(Map.of(INDEX, index(), "https://example.org/zyndex/projects/pack.json", project()));
        RemoteZyndex zyndex = new RemoteZyndex(INDEX, cache, url -> {
            ObjectNode file = files.get(url);
            if (file == null) throw new IOException("404");
            return file;
        }, System::currentTimeMillis);
        assertEquals("pack", zyndex.project("pack").path("id").asString());
        assertEquals("pack", zyndex.project("the-pack").path("id").asString());
        assertNull(zyndex.project("other"));
        ObjectNode project = zyndex.project("pack");
        assertEquals("beta", RemoteZyndex.version(project, "1.1-26.4-fabric").channel());
        assertNull(RemoteZyndex.version(project, "2.0"));
        assertEquals("1.1-26.4-fabric", RemoteZyndex.versions(project).getFirst().json().path("id").asString());
    }

    /**
     * Files are used again for a while, and the copy on disk is used when the server can't be reached.
     *
     * @throws Exception if the test fails
     */
    @Test
    void keepsCopies() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        AtomicLong now = new AtomicLong(0);
        RemoteZyndex online = new RemoteZyndex(INDEX, cache, url -> {
            requests.incrementAndGet();
            return index();
        }, now::get);
        online.index(false);
        online.index(false);
        assertEquals(1, requests.get());
        now.set(RemoteZyndex.FRESH + 1);
        online.index(false);
        assertEquals(2, requests.get());
        RemoteZyndex offline = new RemoteZyndex(INDEX, cache, url -> {
            throw new IOException("offline");
        }, now::get);
        assertNotNull(offline.index(true));
        RemoteZyndex empty = new RemoteZyndex(INDEX, cache.resolve("none"), url -> {
            throw new IOException("offline");
        }, now::get);
        assertThrows(IOException.class, () -> empty.index(false));
    }

    /**
     * Only https addresses and files in the Zyndex 2 format are accepted.
     */
    @Test
    void refusesUnsafeFiles() {
        assertThrows(IllegalArgumentException.class, () -> new RemoteZyndex("http://example.org/index.json", null));
        RemoteZyndex old = new RemoteZyndex(INDEX, null, url -> Json.object().put("formatVersion", 1), System::currentTimeMillis);
        assertThrows(IOException.class, () -> old.index(false));
        ObjectNode index = index();
        ((ObjectNode) index.path("resources").get(0)).put("project", "http://example.org/pack.json");
        RemoteZyndex insecure = new RemoteZyndex(INDEX, null, url -> index, System::currentTimeMillis);
        assertThrows(IOException.class, () -> insecure.project("pack"));
    }
}

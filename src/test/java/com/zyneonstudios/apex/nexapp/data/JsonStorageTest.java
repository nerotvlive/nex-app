package com.zyneonstudios.apex.nexapp.data;

import com.zyneonstudios.apex.nexapp.utils.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks the JSON files every setting and instance is stored in. */
class JsonStorageTest {

    /** A folder of its own for every test. */
    @TempDir
    Path folder;

    /**
     * @param name the file name
     * @return a storage for a file in the test folder
     */
    private JsonStorage storage(String name) {
        return new JsonStorage(folder.resolve(name).toFile());
    }

    /**
     * @return the names of the files in the test folder
     * @throws IOException if the folder can't be listed
     */
    private List<String> files() throws IOException {
        try (Stream<Path> paths = Files.list(folder)) {
            return paths.map(path -> path.getFileName().toString()).sorted().toList();
        }
    }

    /**
     * Moves the timestamp of a file, so a change is seen even on file systems with coarse timestamps.
     *
     * @param path the file
     * @throws IOException if the time can't be set
     */
    private static void touch(Path path) throws IOException {
        Files.setLastModifiedTime(path, FileTime.fromMillis(Files.getLastModifiedTime(path).toMillis() + 5_000));
    }

    /** A new storage creates its folder and an empty object, without leaving a temporary file behind. */
    @Test
    void createsAnEmptyFile() throws IOException {
        JsonStorage storage = new JsonStorage(folder.resolve("deep/inside/settings.json").toFile());
        assertTrue(Files.isRegularFile(folder.resolve("deep/inside/settings.json")));
        assertEquals(Json.mapper().createObjectNode(), storage.getRoot());
        try (Stream<Path> paths = Files.list(folder.resolve("deep/inside"))) {
            assertEquals(List.of("settings.json"), paths.map(path -> path.getFileName().toString()).toList());
        }
    }

    /** Dotted paths create, read, replace and remove nested values and keep the rest of the tree. */
    @Test
    void readsAndWritesDottedPaths() {
        JsonStorage storage = storage("a.json");
        assertTrue(storage.set("settings.appearance.scale", 1.25));
        assertTrue(storage.set("settings.appearance.light", true));
        assertTrue(storage.set("settings.name", "NEX"));
        assertEquals(1.25, storage.getDoub("settings.appearance.scale"));
        assertTrue(storage.getBool("settings.appearance.light"));
        assertEquals("NEX", storage.getString("settings.name"));
        assertEquals(Map.of("scale", 1.25, "light", true), storage.get("settings.appearance"));

        assertTrue(storage.delete("settings.appearance.light"));
        assertFalse(storage.has("settings.appearance.light"));
        assertEquals(1.25, storage.getDoub("settings.appearance.scale"));
        assertEquals("NEX", new JsonStorage(folder.resolve("a.json").toFile()).getString("settings.name"));
    }

    /** Missing values and values of another type give the defaults instead of an exception. */
    @Test
    void readsMissingAndOtherTypesAsDefaults() {
        JsonStorage storage = storage("b.json");
        storage.set("text", "5");
        storage.set("number", 7);
        assertNull(storage.getInteger("text"));
        assertEquals(0, storage.getInt("missing.deeper"));
        assertFalse(storage.getBool("number"));
        assertNull(storage.getString("missing"));
        assertEquals("7", storage.getString("number"));
        assertNull(storage.get("text.below"));
    }

    /** `ensure` only writes a value if there is none yet. */
    @Test
    void ensuresDefaults() {
        JsonStorage storage = storage("c.json");
        assertFalse(storage.ensure("limit", 3));
        assertTrue(storage.ensure("limit", 9));
        assertEquals(3, storage.getInt("limit"));
    }

    /** Handles of the same file share their state, a change through one is seen by the other at once. */
    @Test
    void sharesTheFileBetweenHandles() {
        JsonStorage first = storage("d.json");
        JsonStorage second = storage("d.json");
        long revision = second.revision();
        first.set("value", "one");
        assertEquals("one", second.getString("value"));
        assertTrue(second.revision() > revision);
    }

    /** A change of the file from outside (another program, the user) is read again. */
    @Test
    void readsChangesFromOutside() throws IOException {
        JsonStorage storage = storage("e.json");
        storage.set("value", 1);
        Files.writeString(folder.resolve("e.json"), "{\"value\": 2, \"other\": \"x\"}");
        touch(folder.resolve("e.json"));
        assertEquals(2, storage.getInt("value"));
        assertEquals("x", storage.getString("other"));
    }

    /** A broken file is kept as a backup and the storage goes on with an empty object instead of failing. */
    @Test
    void backsUpABrokenFile() throws IOException {
        Files.writeString(folder.resolve("f.json"), "{\"value\": 1,,,");
        JsonStorage storage = storage("f.json");
        assertFalse(storage.has("value"));
        assertTrue(storage.set("value", 2));
        assertEquals(2, storage.getInt("value"));
        List<String> files = files();
        assertEquals(2, files.size(), files.toString());
        String backup = files.stream().filter(name -> name.startsWith("f.json.corrupted-")).findFirst().orElseThrow();
        assertEquals("{\"value\": 1,,,", Files.readString(folder.resolve(backup)));
        assertEquals(2, Json.mapper().readTree(folder.resolve("f.json").toFile()).path("value").asInt());
    }

    /** An empty file counts as an empty object, a file that holds no object is refused by an explicit reload. */
    @Test
    void handlesEmptyAndNonObjectFiles() throws IOException {
        Files.writeString(folder.resolve("g.json"), "");
        JsonStorage storage = storage("g.json");
        assertEquals(Json.mapper().createObjectNode(), storage.getRoot());
        Files.writeString(folder.resolve("g.json"), "[1, 2]");
        touch(folder.resolve("g.json"));
        assertFalse(storage.reload());
    }

    /** The root that is handed out is a copy, changing it doesn't change the storage. */
    @Test
    void handsOutCopies() {
        JsonStorage storage = storage("h.json");
        storage.set("list", List.of(1, 2));
        JsonNode root = storage.getRoot();
        ((ObjectNode) root).put("list", "changed");
        JsonNode node = storage.getNode("list");
        assertTrue(node.isArray());
        assertEquals(2, node.size());
    }

    /** Several top level fields are replaced in one save, a field that doesn't change doesn't count. */
    @Test
    void updatesFieldsTogether() {
        JsonStorage storage = storage("i.json");
        storage.set("a", 1);
        ObjectNode fields = Json.mapper().createObjectNode();
        fields.put("a", 1);
        assertFalse(storage.updateFields(fields));
        fields.put("b", "two");
        fields.putNull("c");
        assertTrue(storage.updateFields(fields));
        assertEquals("two", storage.getString("b"));
        assertTrue(storage.getRoot().has("c"));
    }

    /** `editRoot` saves the whole edit, an edit that changes nothing doesn't write, a conflicting nested write wins. */
    @Test
    void editsTheRootAtomically() {
        JsonStorage storage = storage("j.json");
        long revision = storage.revision();
        assertTrue(storage.editRoot(root -> true));
        assertEquals(revision, storage.revision());
        assertTrue(storage.editRoot(root -> {
            root.put("a", 1);
            root.put("b", 2);
            return true;
        }));
        assertEquals(3, storage.getInt("a") + storage.getInt("b"));

        JsonStorage other = storage("j.json");
        assertFalse(storage.editRoot(root -> {
            root.put("a", 10);
            other.set("a", 20);
            return true;
        }));
        assertEquals(20, storage.getInt("a"));
    }

    /** Many threads writing different keys at once lose none of them. */
    @Test
    void keepsConcurrentWrites() throws InterruptedException {
        JsonStorage storage = storage("k.json");
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 40; i++) {
                int key = i;
                threads.submit(() -> {
                    start.await();
                    return storage("k.json").set("values.v" + key, key);
                });
            }
            start.countDown();
            threads.shutdown();
            assertTrue(threads.awaitTermination(30, TimeUnit.SECONDS));
        }
        for (int i = 0; i < 40; i++) assertEquals(i, storage.getInt("values.v" + i));
        assertEquals(40, storage.getNode("values").size());
    }
}

package com.zyneonstudios.apex.nexapp.integrations.content;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.zyneonstudios.apex.nexapp.integrations.curseforge.CurseforgeApi;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import com.zyneonstudios.apex.nexapp.utils.Json;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks installing worlds from CurseForge: which file fits an instance, unpacking into {@code saves}, installing the
 * same world again and files without a world. A fake CurseForge serves the files.
 */
class WorldInstallTest {

    /** A temporary folder per test. */
    @TempDir
    Path folder;

    /** The fake CurseForge. */
    private HttpServer server;

    /** The files of the world project the fake CurseForge knows, by id. */
    private final Map<Long, ObjectNode> files = new LinkedHashMap<>();

    /** The downloads the fake CurseForge serves, by file name. */
    private final Map<String, byte[]> downloads = new LinkedHashMap<>();

    /** The base address of the fake CurseForge. */
    private String base;

    /** The instance the worlds are installed into. */
    private LocalInstance instance;

    /** The manager under test. */
    private ContentManager manager;

    /**
     * Starts the fake CurseForge and creates a Vanilla instance for 1.21.4.
     *
     * @throws IOException if the server or the instance can't be created
     */
    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::answer);
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        ContentPlatforms.curseforge(new CurseforgeApi(base, () -> "test"));
        LocalInstances instances = new LocalInstances(folder.resolve("instanceFolders.json"), () -> folder.resolve("games"));
        instance = instances.create("Test", "1.0", "1.21.4", ModLoader.VANILLA, null);
        manager = new ContentManager(new ContentCache(folder.resolve("cache")));
    }

    /** Stops the fake CurseForge and gives the app its own client back. */
    @AfterEach
    void stop() {
        server.stop(0);
        ContentPlatforms.curseforge(null);
    }

    /**
     * Answers like CurseForge: the files of the project, a single file and the downloads.
     *
     * @param exchange the request
     * @throws IOException if the answer can't be sent
     */
    private void answer(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        byte[] body;
        if (path.startsWith("/download/")) {
            body = downloads.getOrDefault(path.substring("/download/".length()), new byte[0]);
        } else if (path.equals("/mods/42/files")) {
            ObjectNode answer = Json.object();
            ArrayNode data = answer.putArray("data");
            files.values().forEach(data::add);
            answer.putObject("pagination").put("totalCount", files.size());
            body = Json.mapper().writeValueAsBytes(answer);
        } else if (path.startsWith("/mods/42/files/")) {
            ObjectNode answer = Json.object();
            answer.set("data", files.getOrDefault(Long.parseLong(path.substring("/mods/42/files/".length())), Json.object()));
            body = Json.mapper().writeValueAsBytes(answer);
        } else {
            body = "{}".getBytes(StandardCharsets.UTF_8);
        }
        exchange.sendResponseHeaders(200, body.length == 0 ? -1 : body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    /**
     * @param id           the id of the file
     * @param date         when it was uploaded
     * @param downloadable {@code false} if CurseForge doesn't let apps download it
     * @param gameVersions the versions it is marked for
     * @return a file like CurseForge sends it
     */
    private static ObjectNode file(long id, String date, boolean downloadable, String... gameVersions) {
        ObjectNode file = Json.object();
        file.put("id", id).put("modId", 42).put("fileDate", date).put("downloadUrl", downloadable ? "https://example.invalid/" + id : "");
        ArrayNode versions = file.putArray("gameVersions");
        for (String version : gameVersions) versions.add(version);
        return file;
    }

    /**
     * @param list some files
     * @return them as the array CurseForge sends
     */
    private static ArrayNode list(ObjectNode... list) {
        ArrayNode array = Json.mapper().createArrayNode();
        for (ObjectNode file : list) array.add(file);
        return array;
    }

    /** The newest file for exactly the version of the instance wins, also over files for newer versions. */
    @Test
    void picksTheNewestFileForTheVersion() {
        assertEquals("2", ContentManager.fittingWorld(list(
                file(1, "2025-01-01", true, "1.21.4"),
                file(2, "2025-03-01", true, "1.21.4", "Forge"),
                file(3, "2025-05-01", true, "1.21.5")), "1.21.4"));
    }

    /** Without an exact file the newest older version wins, then the newest upload for it; newer files never do. */
    @Test
    void fallsBackToTheNewestOlderVersion() {
        assertEquals("3", ContentManager.fittingWorld(list(
                file(1, "2025-06-01", true, "1.20.1"),
                file(2, "2024-01-01", true, "1.21"),
                file(3, "2024-02-01", true, "1.21.1", "1.20.4"),
                file(4, "2025-09-01", true, "1.21.5")), "1.21.4"));
        assertNull(ContentManager.fittingWorld(list(file(4, "2025-09-01", true, "1.21.5")), "1.21.4"));
    }

    /** Files that apps may not download don't count, a snapshot instance only takes files marked for it. */
    @Test
    void skipsBlockedFilesAndOnlyMatchesSnapshotsExactly() {
        assertNull(ContentManager.fittingWorld(list(file(1, "2025-01-01", false, "1.21.4")), "1.21.4"));
        assertNull(ContentManager.fittingWorld(list(file(1, "2025-01-01", true, "1.21.4")), "25w14a"));
        assertEquals("2", ContentManager.fittingWorld(list(file(2, "2025-01-01", true, "25w14a")), "25w14a"));
    }

    /**
     * @param entries the names and contents of the entries
     * @return a zip file with them
     * @throws IOException never, everything stays in memory
     */
    private static byte[] zip(Map<String, String> entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    /**
     * @param bytes some bytes
     * @return their SHA-1 as lowercase hex
     * @throws NoSuchAlgorithmException never, every JVM has SHA-1
     */
    private static String sha1(byte[] bytes) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes));
    }

    /**
     * Serves a file of the world project.
     *
     * @param id      the id of the file
     * @param name    its file name
     * @param content what it holds
     * @throws NoSuchAlgorithmException never, every JVM has SHA-1
     */
    private void serve(long id, String name, byte[] content) throws NoSuchAlgorithmException {
        ObjectNode file = file(id, "2025-01-01", true, "1.21.4");
        file.put("downloadUrl", base + "/download/" + name).put("fileName", name).put("displayName", name).put("fileLength", content.length);
        file.putArray("hashes").addObject().put("algo", 1).put("value", sha1(content));
        files.put(id, file);
        downloads.put(name, content);
    }

    /**
     * A world is unpacked into {@code saves}, the same world again gets its own folder, the download is gone afterwards.
     *
     * @throws Exception if a step fails
     */
    @Test
    void installsAWorldAndNeverReplacesOne() throws Exception {
        serve(7, "Castle.zip", zip(Map.of("Castle World/level.dat", "level", "Castle World/region/r.0.0.mca", "region")));
        ContentManager.Installed first = manager.installWorld(instance, "42", null);
        ContentManager.Installed second = manager.installWorld(instance, "42", "7");
        assertEquals(List.of("Castle World"), first.files());
        assertEquals(List.of("Castle World (2)"), second.files());
        Path saves = instance.directory().resolve("saves");
        assertEquals("region", Files.readString(saves.resolve("Castle World/region/r.0.0.mca")));
        assertTrue(Files.isRegularFile(saves.resolve("Castle World (2)/level.dat")));
        try (Stream<Path> left = Files.list(LocalInstances.dataFolder(instance.directory()).resolve("downloads"))) {
            assertFalse(left.findAny().isPresent());
        }
    }

    /**
     * A file without a world adds nothing and fails, so the button can say so.
     *
     * @throws Exception if the setup fails
     */
    @Test
    void failsForAFileWithoutAWorld() throws Exception {
        serve(8, "Readme.zip", zip(Map.of("readme.txt", "no world here")));
        assertThrows(IOException.class, () -> manager.installWorld(instance, "42", "8"));
        Path saves = instance.directory().resolve("saves");
        try (Stream<Path> worlds = Files.exists(saves) ? Files.list(saves) : Stream.empty()) {
            assertFalse(worlds.anyMatch(world -> !world.getFileName().toString().startsWith(".")));
        }
    }

    /** Without a file that fits, nothing is downloaded and the install says so. */
    @Test
    void refusesWithoutAFittingFile() {
        files.put(9L, file(9, "2025-01-01", true, "1.21.5"));
        assertThrows(IllegalStateException.class, () -> manager.installWorld(instance, "42", null));
    }
}

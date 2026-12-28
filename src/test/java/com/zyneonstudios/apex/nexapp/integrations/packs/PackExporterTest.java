package com.zyneonstudios.apex.nexapp.integrations.packs;

import com.sun.net.httpserver.HttpServer;
import com.zyneonstudios.apex.nexapp.integrations.content.ContentCache;
import com.zyneonstudios.apex.nexapp.integrations.content.ContentPlatforms;
import com.zyneonstudios.apex.nexapp.integrations.modrinth.ModrinthApi;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import com.zyneonstudios.apex.nexapp.utils.Json;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks the modpack files the export writes, the parts other launchers read. */
class PackExporterTest {

    /** A temporary folder per test. */
    @TempDir
    Path folder;

    /** The fake Modrinth server, {@code null} before it is started. */
    private HttpServer server;

    /** Stops the fake server. */
    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    /**
     * @param text the content of a file
     * @return its SHA-1 as lowercase hex
     * @throws NoSuchAlgorithmException never, every JVM has SHA-1
     */
    private static String sha1(String text) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * Starts a fake Modrinth that knows the given versions for every hash request.
     *
     * @param answer the answer of {@code /version_files}
     * @throws IOException if the server can't start
     */
    private void modrinth(ObjectNode answer) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] body = Json.mapper().writeValueAsString(answer).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        ContentPlatforms.modrinth(new ModrinthApi("http://127.0.0.1:" + server.getAddress().getPort(), "test"));
    }

    /**
     * @param answer  the answer to add the version to
     * @param sha1    the SHA-1 of its file
     * @param project the project
     * @param url     the download address of its file
     */
    private static void version(ObjectNode answer, String sha1, String project, String url) {
        ObjectNode version = answer.putObject(sha1);
        version.put("id", "version-" + project);
        version.put("project_id", project);
        ObjectNode file = version.putArray("files").addObject();
        file.put("url", url);
        file.put("size", 3);
        file.putObject("hashes").put("sha1", sha1).put("sha512", "512-" + project);
    }

    /**
     * @param zip  the pack
     * @param name the entry
     * @return the entry as JSON
     * @throws IOException if it can't be read
     */
    private static JsonNode json(ZipFile zip, String name) throws IOException {
        return Json.mapper().readTree(zip.getInputStream(zip.getEntry(name)));
    }

    /**
     * A Fabric instance with two mods (one known to Modrinth, one only local), a config file, a disabled mod and a log.
     *
     * @return the instance
     * @throws IOException if the files can't be written
     */
    private LocalInstance instance() throws IOException {
        LocalInstances instances = new LocalInstances(folder.resolve("instanceFolders.json"), () -> folder.resolve("games"));
        LocalInstance instance = instances.create("Pack", "2.5", "1.21.4", ModLoader.FABRIC, "0.16.9");
        Path mods = Files.createDirectories(instance.directory().resolve("mods"));
        Files.writeString(mods.resolve("sodium.jar"), "abc");
        Files.writeString(mods.resolve("own.jar"), "own");
        Files.writeString(mods.resolve("old.jar.disabled"), "off");
        Files.createDirectories(instance.directory().resolve("config"));
        Files.writeString(instance.directory().resolve("config").resolve("sodium.json"), "{}");
        Files.createDirectories(instance.directory().resolve("logs"));
        Files.writeString(instance.directory().resolve("logs").resolve("latest.log"), "log");
        return instance;
    }

    /**
     * A {@code .mrpack} references the files Modrinth knows with path, hashes, download and size, everything else
     * is in {@code overrides/}, and the loader is a dependency.
     *
     * @throws Exception if the export fails
     */
    @Test
    void writesAModrinthIndex() throws Exception {
        ObjectNode answer = Json.object();
        version(answer, sha1("abc"), "sodium", "https://cdn.modrinth.com/data/sodium/sodium.jar");
        modrinth(answer);
        LocalInstance instance = instance();
        Path target = folder.resolve("Pack.mrpack");
        PackExporter.Result result = new PackExporter(new ContentCache(folder.resolve("cache")))
                .export(instance, "0.16.9", PackExporter.Format.MRPACK, target);
        assertEquals(1, result.referenced());
        assertEquals(2, result.included());
        try (ZipFile zip = new ZipFile(target.toFile())) {
            JsonNode index = json(zip, "modrinth.index.json");
            assertEquals(1, index.path("formatVersion").asInt());
            assertEquals("minecraft", index.path("game").asString());
            assertEquals("2.5", index.path("versionId").asString());
            assertEquals("1.21.4", index.path("dependencies").path("minecraft").asString());
            assertEquals("0.16.9", index.path("dependencies").path("fabric-loader").asString());
            JsonNode file = index.path("files").get(0);
            assertEquals("mods/sodium.jar", file.path("path").asString());
            assertEquals(sha1("abc"), file.path("hashes").path("sha1").asString());
            assertEquals("512-sodium", file.path("hashes").path("sha512").asString());
            assertEquals("https://cdn.modrinth.com/data/sodium/sodium.jar", file.path("downloads").get(0).asString());
            assertEquals(3, file.path("fileSize").asLong());
            assertNull(zip.getEntry("overrides/mods/sodium.jar"));
            assertNotNull(zip.getEntry("overrides/mods/own.jar"));
            assertNotNull(zip.getEntry("overrides/config/sodium.json"));
            assertNull(zip.getEntry("overrides/mods/old.jar.disabled"));
            assertNull(zip.getEntry("overrides/logs/latest.log"));
        }
        assertFalse(Files.exists(folder.resolve("Pack.mrpack.tmp")));
    }

    /**
     * A file whose download isn't on a Modrinth host is put into the pack instead of being referenced, other launchers
     * would refuse the address.
     *
     * @throws Exception if the export fails
     */
    @Test
    void includesFilesFromOtherHosts() throws Exception {
        ObjectNode answer = Json.object();
        version(answer, sha1("abc"), "sodium", "https://evil.example/sodium.jar");
        modrinth(answer);
        Path target = folder.resolve("Pack.mrpack");
        PackExporter.Result result = new PackExporter(new ContentCache(folder.resolve("cache")))
                .export(instance(), "0.16.9", PackExporter.Format.MRPACK, target);
        assertEquals(0, result.referenced());
        try (ZipFile zip = new ZipFile(target.toFile())) {
            assertEquals(0, json(zip, "modrinth.index.json").path("files").size());
            assertNotNull(zip.getEntry("overrides/mods/sodium.jar"));
        }
    }

    /**
     * Without an answer of Modrinth (offline) every file goes into the pack and the export still works.
     *
     * @throws Exception if the export fails
     */
    @Test
    void exportsOffline() throws Exception {
        ContentPlatforms.modrinth(new ModrinthApi("http://127.0.0.1:1", "test"));
        Path target = folder.resolve("Pack.mrpack");
        PackExporter.Result result = new PackExporter(new ContentCache(folder.resolve("cache")))
                .export(instance(), "0.16.9", PackExporter.Format.MRPACK, target);
        assertEquals(0, result.referenced());
        assertEquals(3, result.included());
    }

    /**
     * A Vanilla instance has no loader dependency, an existing file is replaced, and the default entries of the export
     * dialog leave out the logs and select the content.
     *
     * @throws Exception if the export fails
     */
    @Test
    void writesVanillaAndListsEntries() throws Exception {
        modrinth(Json.object());
        LocalInstances instances = new LocalInstances(folder.resolve("instanceFolders.json"), () -> folder.resolve("games"));
        LocalInstance vanilla = instances.create("Plain", "", "1.21.4", ModLoader.VANILLA, null);
        Files.writeString(Files.createDirectories(vanilla.directory()).resolve("options.txt"), "fov:90");
        Files.writeString(vanilla.directory().resolve("game.log"), "log");
        Files.createDirectories(vanilla.directory().resolve("saves"));
        Path target = folder.resolve("Plain.mrpack");
        Files.writeString(target, "old");
        new PackExporter(new ContentCache(folder.resolve("cache"))).export(vanilla, null, PackExporter.Format.MRPACK, target);
        try (ZipFile zip = new ZipFile(target.toFile())) {
            JsonNode index = json(zip, "modrinth.index.json");
            assertEquals("1.0", index.path("versionId").asString());
            assertEquals(List.of("minecraft"), List.copyOf(index.path("dependencies").propertyNames()));
            assertNotNull(zip.getEntry("overrides/options.txt"));
        }
        List<PackExporter.Entry> entries = PackExporter.entries(vanilla.directory(), PackExporter.Format.MRPACK);
        assertTrue(entries.stream().anyMatch(entry -> entry.name().equals("options.txt") && entry.selected()));
        assertTrue(entries.stream().anyMatch(entry -> entry.name().equals("saves") && !entry.selected()));
        assertTrue(entries.stream().noneMatch(entry -> entry.name().endsWith(".log") || entry.name().startsWith("nex")));
    }

    /**
     * Files that are compressed already (region files, archives) go into the pack without being compressed again,
     * everything else is compressed.
     *
     * @throws Exception if the export fails
     */
    @Test
    void storesCompressedFilesAsTheyAre() throws Exception {
        ContentPlatforms.modrinth(new ModrinthApi("http://127.0.0.1:1", "test"));
        LocalInstances instances = new LocalInstances(folder.resolve("instanceFolders.json"), () -> folder.resolve("games"));
        LocalInstance instance = instances.create("World", "", "1.21.4", ModLoader.VANILLA, null);
        Path region = Files.createDirectories(instance.directory().resolve("saves/World/region"));
        byte[] random = new byte[1 << 20];
        new Random(7).nextBytes(random);
        Files.write(region.resolve("r.0.0.MCA"), random);
        Files.writeString(Files.createDirectories(instance.directory().resolve("config")).resolve("big.toml"), "value = 1\n".repeat(5000));
        Path target = folder.resolve("World.nexpack");
        new PackExporter(new ContentCache(folder.resolve("cache"))).export(instance, null, PackExporter.Format.NEXPACK, target, List.of("saves", "config"));
        try (ZipFile zip = new ZipFile(target.toFile())) {
            ZipEntry stored = zip.getEntry("overrides/saves/World/region/r.0.0.MCA");
            ZipEntry packed = zip.getEntry("overrides/config/big.toml");
            assertTrue(stored.getCompressedSize() < stored.getSize() + 1024);
            assertTrue(packed.getCompressedSize() < packed.getSize() / 10);
            assertEquals(Arrays.hashCode(random), Arrays.hashCode(zip.getInputStream(stored).readAllBytes()));
        }
        assertTrue(PackExporter.compressed("saves/a.b/region/r.0.0.mca"));
        assertFalse(PackExporter.compressed("saves/a.mca/level"));
        assertFalse(PackExporter.compressed("config/mod.toml"));
    }
}

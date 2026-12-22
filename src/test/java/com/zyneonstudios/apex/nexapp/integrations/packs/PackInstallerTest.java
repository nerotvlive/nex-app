package com.zyneonstudios.apex.nexapp.integrations.packs;

import com.sun.net.httpserver.HttpServer;
import com.zyneonstudios.apex.nexapp.integrations.content.ContentPlatforms;
import com.zyneonstudios.apex.nexapp.integrations.modrinth.ModrinthApi;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests installing Modrinth packs and the checks for paths and hosts.
 */
class PackInstallerTest {

    /** A temporary folder per test. */
    @TempDir
    Path folder;

    /**
     * @return a {@code .mrpack} with an index and one override
     * @throws IOException if writing fails
     */
    private static byte[] mrpack() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("modrinth.index.json"));
            zip.write(("{\"formatVersion\":1,\"game\":\"minecraft\",\"versionId\":\"2.0\",\"name\":\"Pack\",\"files\":[],"
                    + "\"dependencies\":{\"minecraft\":\"1.21.4\",\"fabric-loader\":\"0.16.9\"}}").getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("overrides/config/test.txt"));
            zip.write("hello".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    /**
     * A Modrinth pack becomes a linked Fabric instance with its overrides; editable is off and auto updates on.
     *
     * @throws Exception if the server or the install fails
     */
    @Test
    void installsModrinthPack() throws Exception {
        byte[] pack = mrpack();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String base = "http://127.0.0.1:";
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            byte[] body;
            if (path.equals("/project/P1")) {
                body = "{\"id\":\"P1\",\"slug\":\"pack\",\"title\":\"Cool Pack\",\"project_type\":\"modpack\",\"description\":\"Short\",\"body\":\"# Long\"}".getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/version/V1")) {
                String url = base + server.getAddress().getPort() + "/files/pack.mrpack";
                body = ("{\"id\":\"V1\",\"project_id\":\"P1\",\"version_number\":\"2.0\",\"files\":[{\"filename\":\"pack.mrpack\",\"primary\":true,\"url\":\"" + url + "\",\"size\":" + pack.length + "}]}").getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/files/pack.mrpack")) {
                body = pack;
            } else {
                body = "{}".getBytes(StandardCharsets.UTF_8);
            }
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try {
            ContentPlatforms.modrinth(new ModrinthApi(base + server.getAddress().getPort(), "test"));
            LocalInstances instances = new LocalInstances(folder.resolve("instanceFolders.json"), () -> folder.resolve("games"));
            PackInstaller installer = new PackInstaller(instances, folder.resolve("packs"));
            PackInstaller.Result result = installer.installModrinth("P1", "V1", new PackInstaller.Options(null, null, null));
            LocalInstance instance = instances.get(result.instanceId());
            assertNotNull(instance);
            assertEquals("Cool Pack", instance.name());
            assertEquals("1.21.4", instance.minecraftVersion());
            assertEquals(ModLoader.FABRIC, instance.loader());
            assertEquals("0.16.9", instance.loaderVersion());
            assertTrue(instance.autoUpdate());
            assertFalse(instance.editable());
            assertEquals("hello", Files.readString(instance.directory().resolve("config").resolve("test.txt")));
            PackLink link = PackLink.read(instance.directory());
            assertNotNull(link);
            assertEquals("modrinth", link.source());
            assertEquals("V1", link.versionId());
            assertEquals(java.util.List.of("config/test.txt"), link.files());
        } finally {
            server.stop(0);
        }
    }

    /**
     * A {@code .mrpack} file is imported as an instance that isn't linked.
     *
     * @throws Exception if the import fails
     */
    @Test
    void importsPackFile() throws Exception {
        Path file = folder.resolve("pack.mrpack");
        Files.write(file, mrpack());
        LocalInstances instances = new LocalInstances(folder.resolve("instanceFolders.json"), () -> folder.resolve("games"));
        PackInstaller.Result result = new PackInstaller(instances, folder.resolve("packs")).importArchive(file, new PackInstaller.Options(null, null, null));
        LocalInstance instance = instances.get(result.instanceId());
        assertNotNull(instance);
        assertEquals("Pack", instance.name());
        assertEquals(ModLoader.FABRIC, instance.loader());
        assertEquals("hello", Files.readString(instance.directory().resolve("config").resolve("test.txt")));
        assertNull(PackLink.read(instance.directory()));
    }

    /**
     * An instance exported as {@code .nexpack} is imported again with its files, values and link; files no platform
     * knows travel inside the pack.
     *
     * @throws Exception if the export or the import fails
     */
    @Test
    void exportsAndImportsNexpack() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try {
            ContentPlatforms.modrinth(new ModrinthApi("http://127.0.0.1:" + server.getAddress().getPort(), "test"));
            LocalInstances instances = new LocalInstances(folder.resolve("instanceFolders.json"), () -> folder.resolve("games"));
            LocalInstance source = instances.create("Exported", "3.1", "1.21.4", ModLoader.FABRIC, "0.16.9");
            Files.createDirectories(source.directory().resolve("mods"));
            Files.writeString(source.directory().resolve("mods").resolve("own.jar"), "jar");
            Files.writeString(source.directory().resolve("mods").resolve("off.jar.disabled"), "off");
            Files.createDirectories(source.directory().resolve("config"));
            Files.writeString(source.directory().resolve("config").resolve("a.txt"), "a");
            tools.jackson.databind.node.ObjectNode changes = com.zyneonstudios.apex.nexapp.utils.Json.object();
            changes.put("description", "The long description");
            changes.putArray("contributors").add("Someone");
            instances.update(source.id(), changes);
            source = instances.get(source.id());
            instances.setStyleImage(source.id(), "icon", Files.write(folder.resolve("icon.png"), new byte[]{1, 2, 3}));
            Files.createDirectories(source.directory().resolve("saves").resolve("World"));
            Files.writeString(source.directory().resolve("saves").resolve("World").resolve("level.dat"), "w");
            new PackLink("modrinth", "P1", "V1", "3.1", "Linked", null, null, 0, java.util.List.of(), java.util.List.of(), null, null).write(source.directory());
            Path file = folder.resolve("out.nexpack");
            com.zyneonstudios.apex.nexapp.integrations.content.ContentCache cache = new com.zyneonstudios.apex.nexapp.integrations.content.ContentCache(folder.resolve("cache"));
            PackExporter.Result exported = new PackExporter(cache).export(source, "0.16.9", PackExporter.Format.NEXPACK, file);
            assertEquals(0, exported.referenced());
            assertEquals(3, exported.included());
            assertEquals(java.util.List.of("own.jar"), PackExporter.entries(source.directory(), PackExporter.Format.NEXPACK, "mods").stream().map(PackExporter.Entry::name).toList());
            LocalInstance chosen = source;
            assertThrows(IllegalArgumentException.class, () -> PackExporter.entries(chosen.directory(), PackExporter.Format.NEXPACK, "../x"));
            assertThrows(IllegalArgumentException.class, () -> PackExporter.entries(chosen.directory(), PackExporter.Format.NEXPACK, "logs"));
            Path partial = folder.resolve("partial.nexpack");
            PackExporter.Result part = new PackExporter(cache).export(source, "0.16.9", PackExporter.Format.NEXPACK, partial,
                    java.util.List.of("config/a.txt", "mods/off.jar.disabled", "../escape", "logs", "nexStyle/icon.png"));
            assertEquals(2, part.included());
            try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(partial.toFile())) {
                assertNotNull(zip.getEntry("overrides/config/a.txt"));
                assertNotNull(zip.getEntry("overrides/nexStyle/icon.png"));
                assertNull(zip.getEntry("overrides/mods/own.jar"));
            }
            PackInstaller.Result result = new PackInstaller(instances, folder.resolve("packs")).importArchive(file, new PackInstaller.Options(null, null, null));
            LocalInstance imported = instances.get(result.instanceId());
            assertNotNull(imported);
            assertEquals("Exported", imported.name());
            assertEquals("0.16.9", imported.loaderVersion());
            assertEquals("jar", Files.readString(imported.directory().resolve("mods").resolve("own.jar")));
            assertEquals("a", Files.readString(imported.directory().resolve("config").resolve("a.txt")));
            assertEquals("The long description", imported.resource().description());
            assertEquals("Someone", imported.resource().contributors()[0]);
            assertFalse(Files.exists(imported.directory().resolve("saves")));
            assertEquals(3, Files.size(instances.styleImage(imported.id(), "icon")));
            assertTrue(instances.styleImage(imported.id(), "icon").startsWith(imported.directory().resolve(".nex")));
            assertFalse(Files.exists(imported.directory().resolve("nexStyle")));
            PackLink link = PackLink.read(imported.directory());
            assertNotNull(link);
            assertEquals("P1", link.projectId());
        } finally {
            server.stop(0);
        }
    }

    /**
     * Updates stay in the channel of the installed version and never go back to an older one.
     */
    @Test
    void staysInTheChannel() {
        java.util.List<PackInstaller.Candidate> versions = java.util.List.of(new PackInstaller.Candidate("a3", "3a", 2),
                new PackInstaller.Candidate("b2", "2b", 1), new PackInstaller.Candidate("r1", "1", 0), new PackInstaller.Candidate("r0", "0", 0));
        assertEquals("r1", PackInstaller.pick(versions, "r0").id());
        assertEquals("b2", PackInstaller.pick(versions, "b2").id());

        assertEquals("r1", PackInstaller.pick(versions, "r1").id());
        assertEquals("a3", PackInstaller.pick(versions, "a3").id());
        assertEquals("r1", PackInstaller.pick(versions, "gone").id());
    }

    /**
     * Paths that leave the game directory and hosts the format doesn't allow are refused.
     */
    @Test
    void refusesUnsafeValues() {
        assertThrows(IOException.class, () -> PackInstaller.safePath("../evil.jar"));
        assertThrows(IOException.class, () -> PackInstaller.safePath("/abs/x"));
        assertThrows(IOException.class, () -> PackInstaller.safePath("C:/x"));
        assertTrue(PackInstaller.allowedHost("https://cdn.modrinth.com/data/x.jar"));
        assertFalse(PackInstaller.allowedHost("http://cdn.modrinth.com/data/x.jar"));
        assertFalse(PackInstaller.allowedHost("https://evil.example/x.jar"));
    }
}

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
            new PackLink("modrinth", "P1", "V1", "3.1", "Linked", null, null, 0, java.util.List.of(), java.util.List.of(), null, null, null, null).write(source.directory());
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
     * @param id           the version
     * @param rank         0 for a release, 1 for a beta, 2 for an alpha
     * @param minecraft    the Minecraft version
     * @return a version for Fabric
     */
    private static PackInstaller.Candidate candidate(String id, int rank, String minecraft) {
        return new PackInstaller.Candidate(id, id, rank, java.util.List.of(minecraft), java.util.List.of("fabric"));
    }

    /**
     * Updates stay in the channel of the installed version and never go back to an older one.
     */
    @Test
    void staysInTheChannel() {
        java.util.List<PackInstaller.Candidate> versions = java.util.List.of(candidate("a3", 2, "1.0"), candidate("b2", 1, "1.0"),
                candidate("r1", 0, "1.0"), candidate("r0", 0, "1.0"));
        assertEquals("r1", PackInstaller.pick(versions, "r0", "1.0", ModLoader.FABRIC).update().id());
        assertEquals("b2", PackInstaller.pick(versions, "b2", "1.0", ModLoader.FABRIC).update().id());
        assertEquals("r1", PackInstaller.pick(versions, "r1", "1.0", ModLoader.FABRIC).update().id());
        assertEquals("a3", PackInstaller.pick(versions, "a3", "1.0", ModLoader.FABRIC).update().id());
        assertEquals("r1", PackInstaller.pick(versions, "gone", "1.0", ModLoader.FABRIC).update().id());
    }

    /**
     * Updates stay on the Minecraft version and loader of the instance; a newer Minecraft version is only offered as
     * upgrade, an older one never.
     */
    @Test
    void staysOnTheMinecraftVersion() {
        java.util.List<PackInstaller.Candidate> versions = java.util.List.of(candidate("27", 0, "26.4.1"),
                new PackInstaller.Candidate("26q", "26q", 0, java.util.List.of("26.4"), java.util.List.of("quilt")),
                candidate("26b", 1, "26.5"), candidate("26", 0, "26.4"), candidate("25", 0, "26.3"), candidate("24", 0, "26.4"));
        PackInstaller.Choice choice = PackInstaller.pick(versions, "24", "26.4", ModLoader.FABRIC);
        assertEquals("26", choice.update().id());
        assertEquals("27", choice.upgrade().id());
        assertEquals("26.4.1", choice.upgradeMinecraft());
        PackInstaller.Choice newest = PackInstaller.pick(versions, "27", "26.4.1", ModLoader.FABRIC);
        assertEquals("27", newest.update().id());
        assertNull(newest.upgrade());
        PackInstaller.Choice beta = PackInstaller.pick(versions, "26", "26.4", ModLoader.FABRIC);
        assertEquals("26", beta.update().id());
        assertEquals("27", beta.upgrade().id());
        assertNull(PackInstaller.pick(versions, "gone", "1.0", ModLoader.FORGE).update());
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

    /**
     * @param files the {@code files} array of the index
     * @return a {@code .mrpack} for Minecraft 1.21.4 with Fabric
     * @throws IOException if writing fails
     */
    private static byte[] mrpack(String files) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("modrinth.index.json"));
            zip.write(("{\"formatVersion\":1,\"game\":\"minecraft\",\"versionId\":\"2.0\",\"name\":\"Pack\",\"files\":" + files + ","
                    + "\"dependencies\":{\"minecraft\":\"1.21.4\",\"fabric-loader\":\"0.16.9\"}}").getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    /**
     * @param path    the path in the game directory
     * @param project the Modrinth project
     * @param content the content of the file, for its SHA-1
     * @return an entry of the {@code files} array of a {@code .mrpack} index
     * @throws Exception if SHA-1 is missing
     */
    private static String packFile(String path, String project, String content) throws Exception {
        String sha1 = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-1").digest(content.getBytes(StandardCharsets.UTF_8)));
        return "{\"path\":\"" + path + "\",\"hashes\":{\"sha1\":\"" + sha1 + "\"},\"downloads\":[\"https://cdn.modrinth.com/data/" + project
                + "/versions/v/" + path.substring(path.indexOf('/') + 1) + "\"],\"fileSize\":" + content.length() + "}";
    }

    /**
     * A pack mod the user deleted stays away with the next update, also when its file name changes, and is remembered;
     * the project of each file is kept in the link.
     *
     * @throws Exception if the server or the update fails
     */
    @Test
    void updateKeepsDeletedPackMods() throws Exception {
        byte[] next = mrpack("[" + packFile("mods/a.jar", "AAAAAAAA", "a") + "," + packFile("mods/b-2.jar", "BBBBBBBB", "b2") + "]");
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String base = "http://127.0.0.1:";
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            byte[] body;
            if (path.equals("/project/P1")) {
                body = "{\"id\":\"P1\",\"slug\":\"pack\",\"title\":\"Pack\",\"project_type\":\"modpack\"}".getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/version/V2")) {
                String url = base + server.getAddress().getPort() + "/files/v2.mrpack";
                body = ("{\"id\":\"V2\",\"project_id\":\"P1\",\"version_number\":\"2.0\",\"files\":[{\"filename\":\"v2.mrpack\",\"primary\":true,\"url\":\"" + url + "\",\"size\":" + next.length + "}]}").getBytes(StandardCharsets.UTF_8);
            } else if (path.equals("/files/v2.mrpack")) {
                body = next;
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
            LocalInstance instance = instances.create("Pack", "1.0", "1.21.4", ModLoader.FABRIC, null);
            Path mods = Files.createDirectories(instance.directory().resolve("mods"));
            Files.writeString(mods.resolve("a.jar"), "a");
            new PackLink("modrinth", "P1", "V1", "1.0", "Pack", null, null, 0, java.util.List.of("mods/a.jar", "mods/b.jar"), java.util.List.of(),
                    null, null, java.util.Map.of("mods/a.jar", "modrinth:AAAAAAAA", "mods/b.jar", "modrinth:BBBBBBBB"), null).write(instance.directory());

            new PackInstaller(instances, folder.resolve("packs")).update(instance.id(), "V2");

            assertTrue(Files.exists(mods.resolve("a.jar")));
            assertFalse(Files.exists(mods.resolve("b-2.jar")));
            PackLink link = PackLink.read(instance.directory());
            assertNotNull(link);
            assertEquals("V2", link.versionId());
            assertEquals(java.util.List.of("mods/a.jar"), link.files());
            assertEquals(java.util.List.of("modrinth:BBBBBBBB"), link.removedFiles());
            assertEquals("modrinth:AAAAAAAA", link.projectOf("mods/a.jar"));
            assertFalse(Files.exists(instance.directory().resolve(".nex").resolve("backup")));
        } finally {
            server.stop(0);
        }
    }

    /**
     * A backup puts changed and deleted files back and removes what was created after it.
     *
     * @throws IOException if the files can't be written
     */
    @Test
    void backupRestoresTheFiles() throws IOException {
        Path game = Files.createDirectories(folder.resolve("game"));
        Files.createDirectories(game.resolve("mods"));
        Files.writeString(game.resolve("mods").resolve("old.jar"), "old");
        PackInstaller.Backup backup = PackInstaller.Backup.create(game, new java.util.LinkedHashSet<>(java.util.List.of("mods", "config")));
        Files.delete(game.resolve("mods").resolve("old.jar"));
        Files.writeString(game.resolve("mods").resolve("new.jar"), "new");
        Files.createDirectories(game.resolve("config"));
        backup.restore();
        assertEquals("old", Files.readString(game.resolve("mods").resolve("old.jar")));
        assertFalse(Files.exists(game.resolve("mods").resolve("new.jar")));
        assertFalse(Files.exists(game.resolve("config")));
        assertFalse(Files.exists(game.resolve(".nex").resolve("backup")));
    }

    /**
     * Only files of the Modrinth CDN name their project.
     */
    @Test
    void readsModrinthProjects() {
        assertEquals("modrinth:AANobbMI", PackInstaller.modrinthProject("https://cdn.modrinth.com/data/AANobbMI/versions/x/sodium.jar"));
        assertNull(PackInstaller.modrinthProject("https://edge.forgecdn.net/files/1/2/a.jar"));
    }
}

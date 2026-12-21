package com.zyneonstudios.apex.nexapp.integrations.content;

import com.sun.net.httpserver.HttpServer;
import com.zyneonstudios.apex.nexapp.integrations.curseforge.CurseforgeFingerprint;
import com.zyneonstudios.apex.nexapp.integrations.modrinth.ModrinthApi;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the content of instances: metadata, listing, switching, deleting, adding, worlds, servers and recognition.
 */
class ContentTest {

    /** A temporary folder per test. */
    @TempDir
    Path folder;

    /**
     * @return a new Fabric instance in the temporary folder
     * @throws IOException if it can't be created
     */
    private LocalInstance instance() throws IOException {
        LocalInstances instances = new LocalInstances(folder.resolve("instanceFolders.json"), () -> folder.resolve("games"));
        return instances.create("Test", "1.0", "1.21.4", ModLoader.FABRIC, "0.16.9");
    }

    /**
     * @param file    the zip to write
     * @param entries file names mapped to their content
     * @throws IOException if writing fails
     */
    private static void zip(Path file, Map<String, byte[]> entries) throws IOException {
        Files.createDirectories(file.getParent());
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(file))) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                out.putNextEntry(new ZipEntry(entry.getKey()));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
    }

    /**
     * @param text a text
     * @return its UTF-8 bytes
     */
    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /** A tiny PNG header, enough to pass as an icon. */
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0};

    /**
     * Fabric, Forge and resource pack metadata is read, with the icon.
     *
     * @throws IOException if a file can't be written
     */
    @Test
    void readsMetadata() throws IOException {
        Path fabric = folder.resolve("a.jar");
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("fabric.mod.json", utf8("{\"name\":\"Sodium\",\"version\":\"0.6.0\",\"authors\":[\"jelly\",{\"name\":\"IMS\"}],\"icon\":{\"16\":\"s.png\",\"128\":\"l.png\"}}"));
        entries.put("l.png", PNG);
        zip(fabric, entries);
        LocalMetadata meta = LocalMetadata.read(fabric);
        assertEquals("Sodium", meta.name());
        assertEquals(List.of("jelly", "IMS"), meta.authors());
        assertNotNull(meta.icon());

        Path forge = folder.resolve("b.jar");
        entries = new LinkedHashMap<>();
        entries.put("META-INF/mods.toml", utf8("modLoader=\"javafml\"\nlogoFile=\"logo.png\"\n[[mods]]\nmodId=\"jei\"\nversion=\"${file.jarVersion}\"\ndisplayName=\"Just Enough Items\"\nauthors=\"mezz, x\"\ndescription='''\nLine one\n'''\n[[dependencies.jei]]\nmodId=\"forge\"\n"));
        entries.put("META-INF/MANIFEST.MF", utf8("Manifest-Version: 1.0\r\nImplementation-Version: 19.0.1\r\n\r\n"));
        zip(forge, entries);
        meta = LocalMetadata.read(forge);
        assertEquals("Just Enough Items", meta.name());
        assertEquals("19.0.1", meta.version());
        assertEquals(List.of("mezz", "x"), meta.authors());
        assertEquals("Line one", meta.description());

        Path pack = folder.resolve("p.zip");
        zip(pack, Map.of("pack.mcmeta", utf8("{\"pack\":{\"description\":[{\"text\":\"§aFresh \"},\"Pack\"]}}"), "pack.png", PNG));
        meta = LocalMetadata.read(pack);
        assertEquals("Fresh Pack", meta.description());
        assertNotNull(meta.icon());
        assertEquals(LocalMetadata.EMPTY, LocalMetadata.read(folder.resolve("missing.jar")));
    }

    /**
     * Files are listed, switched off and on, added and deleted.
     *
     * @throws Exception if a file operation fails
     */
    @Test
    void managesFiles() throws Exception {
        LocalInstance instance = instance();
        ContentManager manager = new ContentManager(new ContentCache(folder.resolve("cache")));
        Path mods = ContentManager.folder(instance, ContentKind.MODS);
        zip(mods.resolve("sodium.jar"), Map.of("fabric.mod.json", utf8("{\"name\":\"Sodium\",\"version\":\"1\"}")));
        zip(mods.resolve("zeta.jar"), Map.of("x.txt", utf8("x")));
        Files.writeString(mods.resolve("notes.txt"), "ignored");

        List<ContentManager.ContentFile> files = manager.list(instance, ContentKind.MODS);
        assertEquals(List.of("Sodium", "zeta"), files.stream().map(ContentManager.ContentFile::name).toList());
        assertEquals("1", files.getFirst().version());
        assertEquals(40, files.getFirst().sha1().length());

        assertEquals("sodium.jar.disabled", manager.setEnabled(instance, ContentKind.MODS, "sodium.jar", false));
        assertFalse(manager.list(instance, ContentKind.MODS).getFirst().enabled());
        assertEquals("sodium.jar", manager.setEnabled(instance, ContentKind.MODS, "sodium.jar.disabled", true));
        assertThrows(IllegalArgumentException.class, () -> manager.setEnabled(instance, ContentKind.MODS, "../x.jar", true));

        Path outside = folder.resolve("new.jar");
        zip(outside, Map.of("a", utf8("a")));
        ContentManager.Added added = manager.add(instance, ContentKind.MODS, List.of(outside, folder.resolve("cache")));
        assertEquals(List.of("new.jar"), added.added());
        assertEquals(1, added.rejected().size());

        assertTrue(manager.delete(instance, ContentKind.MODS, List.of("zeta.jar", "new.jar")).isEmpty());
        assertEquals(1, manager.list(instance, ContentKind.MODS).size());
    }

    /**
     * Worlds are read from their {@code level.dat} and added from zip files.
     *
     * @throws IOException if a file operation fails
     */
    @Test
    void readsWorlds() throws IOException {
        LocalInstance instance = instance();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("LevelName", "My World");
        data.put("LastPlayed", 1234L);
        data.put("GameType", 1);
        data.put("hardcore", (byte) 0);
        Map<String, Object> version = new LinkedHashMap<>();
        version.put("Name", "1.21.4");
        data.put("Version", version);
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("Data", data);
        Path world = WorldList.folder(instance).resolve("world");
        Files.createDirectories(world);
        Nbt.write(world.resolve("level.dat"), root);

        List<WorldList.World> worlds = WorldList.list(instance);
        assertEquals(1, worlds.size());
        assertEquals("My World", worlds.getFirst().name());
        assertEquals("creative", worlds.getFirst().gameMode());
        assertEquals("1.21.4", worlds.getFirst().version());

        Path archive = folder.resolve("Saved.zip");
        zip(archive, Map.of("inner/level.dat", Files.readAllBytes(world.resolve("level.dat")), "inner/region/r.0.0.mca", utf8("r")));
        ContentManager.Added added = WorldList.add(instance, List.of(archive));
        assertEquals(List.of("inner"), added.added());
        assertTrue(Files.isRegularFile(WorldList.folder(instance).resolve("inner").resolve("region").resolve("r.0.0.mca")));
    }

    /**
     * The server list is written and read back, unknown values survive.
     *
     * @throws IOException if a file operation fails
     */
    @Test
    void editsServers() throws IOException {
        LocalInstance instance = instance();
        ServerList.add(instance, "One", "one.example");
        ServerList.add(instance, "Two", "two.example:25566");
        ServerList.update(instance, 0, "First", "one.example");
        ServerList.move(instance, 1, 0);
        List<ServerList.Server> servers = ServerList.list(instance);
        assertEquals(List.of("Two", "First"), servers.stream().map(ServerList.Server::name).toList());
        ServerList.remove(instance, 0);
        assertEquals(1, ServerList.list(instance).size());
        assertThrows(IllegalArgumentException.class, () -> ServerList.add(instance, " ", "x"));
        assertThrows(IllegalArgumentException.class, () -> ServerList.remove(instance, 5));
    }

    /**
     * The CurseForge fingerprint ignores whitespace.
     *
     * @throws IOException if a file operation fails
     */
    @Test
    void fingerprintIgnoresWhitespace() throws IOException {
        Path a = folder.resolve("a.txt");
        Path b = folder.resolve("b.txt");
        Files.writeString(a, "abc def\r\nghi");
        Files.writeString(b, "abcdefghi");
        assertEquals(CurseforgeFingerprint.of(b), CurseforgeFingerprint.of(a));
        assertTrue(CurseforgeFingerprint.murmur2(new byte[0]) >= 0);
    }

    /**
     * A file Modrinth knows gets its project, version and authors; an unknown one is remembered as unknown.
     *
     * @throws Exception if the server or a file operation fails
     */
    @Test
    void recognisesOnModrinth() throws Exception {
        LocalInstance instance = instance();
        Path mods = ContentManager.folder(instance, ContentKind.MODS);
        zip(mods.resolve("known.jar"), Map.of("a", utf8("known")));
        zip(mods.resolve("other.jar"), Map.of("b", utf8("other")));
        ContentCache cache = new ContentCache(folder.resolve("cache"));
        String known = cache.hashes(mods.resolve("known.jar")).sha1();
        String other = cache.hashes(mods.resolve("other.jar")).sha1();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String body = switch (path) {
                case "/version_files" -> "{\"" + known + "\":{\"id\":\"V1\",\"project_id\":\"P1\",\"version_number\":\"1.2\",\"date_published\":\"2026-01-01T00:00:00Z\"}}";
                case "/projects" -> "[{\"id\":\"P1\",\"slug\":\"known\",\"title\":\"Known Mod\",\"project_type\":\"mod\",\"team\":\"T1\",\"icon_url\":\"https://cdn/icon.png\"}]";
                case "/teams" -> "[[{\"team_id\":\"T1\",\"role\":\"Member\",\"user\":{\"username\":\"b\"}},{\"team_id\":\"T1\",\"role\":\"Owner\",\"user\":{\"username\":\"a\"}}]]";
                case "/version_files/update" -> "{\"" + known + "\":{\"id\":\"V2\",\"version_number\":\"1.3\",\"date_published\":\"2026-02-01T00:00:00Z\"}}";
                default -> "{}";
            };
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        try {
            ModrinthApi api = new ModrinthApi("http://127.0.0.1:" + server.getAddress().getPort(), "test");
            ContentIdentifier identifier = new ContentIdentifier(cache, api, null);
            ContentIdentifier.Result result = identifier.identify(List.of(
                    new ContentIdentifier.Item(mods.resolve("known.jar"), known),
                    new ContentIdentifier.Item(mods.resolve("other.jar"), other)), false);
            assertEquals(2, result.looked());
            assertEquals(1, result.recognised());
            ContentCache.Identity identity = cache.identity(known, ContentPlatforms.MODRINTH);
            assertEquals("Known Mod", identity.title());
            assertEquals(List.of("a", "b"), identity.authors());
            assertEquals("https://modrinth.com/mod/known", identity.url());
            assertNull(cache.identity(other, ContentPlatforms.MODRINTH).source());
            assertEquals(0, identifier.identify(List.of(new ContentIdentifier.Item(mods.resolve("other.jar"), other)), false).looked());

            ContentPlatforms.modrinth(api);
            ContentManager manager = new ContentManager(cache);
            assertEquals(1, manager.checkUpdates(instance, ContentKind.MODS, true));
            assertEquals(1, manager.checkUpdates(instance, ContentKind.MODS, false));
            ContentManager.ContentFile file = manager.list(instance, ContentKind.MODS).stream().filter(entry -> entry.match() != null).findFirst().orElseThrow();
            assertEquals("Known Mod", file.name());
            assertEquals("V2", file.update().versionId());

            ContentCache reloaded = new ContentCache(folder.resolve("cache"));
            assertEquals("Known Mod", reloaded.identity(known, ContentPlatforms.MODRINTH).title());
            assertEquals(List.of("modrinth"), file.sources());
        } finally {
            server.stop(0);
        }
    }
}

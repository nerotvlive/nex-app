package com.zyneonstudios.apex.nexapp.integrations.imports;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import com.zyneonstudios.apex.nexapp.utils.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests reading other launchers and importing their instances.
 */
class LauncherImportsTest {

    /** A temporary folder per test. */
    @TempDir
    Path folder;

    /**
     * Prism instances are read from {@code instance.cfg} and {@code mmc-pack.json}, with icon and managed pack.
     *
     * @throws Exception if a file can't be written
     */
    @Test
    void readsPrismInstances() throws Exception {
        Path app = folder.resolve("PrismLauncher");
        Path instance = Files.createDirectories(app.resolve("instances").resolve("ATM").resolve(".minecraft")).getParent();
        Files.writeString(instance.resolve("instance.cfg"), "InstanceType=OneSix\nname=All the Mods\niconKey=atm\nlastLaunchTime=1700000000000\n"
                + "ManagedPack=true\nManagedPackType=modrinth\nManagedPackID=P1\nManagedPackVersionID=V1\nManagedPackName=ATM\n");
        Files.writeString(instance.resolve("mmc-pack.json"), "{\"components\":[{\"uid\":\"net.minecraft\",\"version\":\"1.20.1\"},"
                + "{\"uid\":\"net.neoforged\",\"version\":\"47.1.100\"}]}");
        Files.createDirectories(app.resolve("icons"));
        Files.write(app.resolve("icons").resolve("atm.png"), new byte[]{1, 2, 3});
        LauncherImports.Found found = LauncherImports.multimc(app, "prism").instances().getFirst();
        assertEquals("All the Mods", found.name());
        assertEquals("1.20.1", found.minecraft());
        assertEquals(ModLoader.NEOFORGE, found.loader());
        assertEquals("47.1.100", found.loaderVersion());
        assertTrue(found.folder().endsWith(".minecraft"));
        assertEquals(instance.toString(), found.root());
        assertTrue(found.icon().startsWith("data:image/png;base64,"));
        assertEquals(1700000000000L, found.lastPlayed());
        assertEquals("V1", found.pack().versionId());
        assertTrue(found.movable());
    }

    /**
     * CurseForge instances are read from {@code minecraftinstance.json}, with the modpack they came from.
     *
     * @throws Exception if a file can't be written
     */
    @Test
    void readsCurseforgeInstances() throws Exception {
        Path instance = Files.createDirectories(folder.resolve("Instances").resolve("Pack"));
        Files.writeString(instance.resolve("minecraftinstance.json"), "{\"name\":\"My Pack\",\"gameVersion\":\"1.21.1\",\"baseModLoader\":{\"name\":\"fabric-0.16.5\"},"
                + "\"installedModpack\":{\"addonID\":123,\"name\":\"Cool\",\"installedFile\":{\"id\":456,\"displayName\":\"Cool 1.0\"}},\"lastPlayed\":\"2026-01-02T03:04:05Z\"}");
        LauncherImports.Found found = LauncherImports.curseforge(folder.resolve("Instances")).instances().getFirst();
        assertEquals("My Pack", found.name());
        assertEquals(ModLoader.FABRIC, found.loader());
        assertEquals("0.16.5", found.loaderVersion());
        assertEquals("curseforge", found.pack().source());
        assertEquals("456", found.pack().versionId());
        assertNotNull(found.lastPlayed());
        assertNull(LauncherImports.curseforge(folder.resolve("missing")));
    }

    /**
     * Profiles of the Modrinth App come from its database; moving a profile removes its row.
     *
     * @throws Exception if the database can't be written
     */
    @Test
    void readsModrinthDatabase() throws Exception {
        Path app = folder.resolve("ModrinthApp");
        Files.createDirectories(app.resolve("profiles").resolve("fo"));
        Path database = app.resolve("app.db");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + database);
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE profiles (path TEXT PRIMARY KEY, name TEXT, icon_path TEXT, game_version TEXT, mod_loader TEXT, "
                    + "mod_loader_version TEXT, linked_project_id TEXT, linked_version_id TEXT, last_played INTEGER)");
            statement.execute("INSERT INTO profiles VALUES ('fo', 'Fabulously Optimized', NULL, '1.21.4', 'fabric', '0.16.9', 'P', 'V', 1700000000)");
        }
        LauncherImports.Found found = LauncherImports.modrinth(app).instances().getFirst();
        assertEquals("Fabulously Optimized", found.name());
        assertEquals("1.21.4", found.minecraft());
        assertEquals(ModLoader.FABRIC, found.loader());
        assertEquals(1700000000000L, found.lastPlayed());
        assertEquals("P", found.pack().projectId());
        ModrinthAppDatabase.remove(database, "fo");
        assertTrue(ModrinthAppDatabase.profiles(database).isEmpty());
    }

    /**
     * Current versions of the Modrinth App keep the profiles in {@code instances} with content sets and links.
     *
     * @throws Exception if the database can't be written
     */
    @Test
    void readsCurrentModrinthDatabase() throws Exception {
        Path app = folder.resolve("ModrinthApp");
        Files.createDirectories(app.resolve("profiles").resolve("Fabulously Optimized"));
        Path database = app.resolve("app.db");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + database);
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE instances (id TEXT PRIMARY KEY, path TEXT, applied_content_set_id TEXT, name TEXT, icon_path TEXT, last_played INTEGER)");
            statement.execute("CREATE TABLE instance_content_sets (id TEXT PRIMARY KEY, instance_id TEXT REFERENCES instances(id) ON DELETE CASCADE, game_version TEXT, loader TEXT, loader_version TEXT)");
            statement.execute("CREATE TABLE instance_links (instance_id TEXT REFERENCES instances(id) ON DELETE CASCADE, link_kind TEXT, modrinth_project_id TEXT, modrinth_version_id TEXT)");
            statement.execute("INSERT INTO instances VALUES ('local:1', 'Fabulously Optimized', 'set:1', 'Fabulously Optimized', NULL, NULL)");
            statement.execute("INSERT INTO instance_content_sets VALUES ('set:1', 'local:1', '26.4.1', 'fabric', '0.20.1')");
            statement.execute("INSERT INTO instance_links VALUES ('local:1', 'modrinth_modpack', '1KVo5zza', 'TZx5yt37')");
        }
        LauncherImports.Found found = LauncherImports.modrinth(app).instances().getFirst();
        assertEquals("26.4.1", found.minecraft());
        assertEquals(ModLoader.FABRIC, found.loader());
        assertEquals("0.20.1", found.loaderVersion());
        assertEquals("TZx5yt37", found.pack().versionId());
        ModrinthAppDatabase.remove(database, "Fabulously Optimized");
        assertTrue(ModrinthAppDatabase.profiles(database).isEmpty());
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + database);
             Statement statement = connection.createStatement()) {
            assertFalse(statement.executeQuery("SELECT 1 FROM instance_links").next());
        }
    }

    /**
     * The version ids of Minecraft Launcher profiles name the game and the mod loader; a moved profile is removed.
     *
     * @throws Exception if a file can't be written
     */
    @Test
    void readsLauncherProfiles() throws Exception {
        assertEquals(ModLoader.FABRIC, LauncherImports.profileInstance("A", folder, "fabric-loader-0.16.9-1.21.4").loader());
        assertEquals("1.21.4", LauncherImports.profileInstance("A", folder, "fabric-loader-0.16.9-1.21.4").minecraft());
        assertEquals("47.2.0", LauncherImports.profileInstance("A", folder, "1.20.1-forge-47.2.0").loaderVersion());
        assertEquals("1.21.1", LauncherImports.profileInstance("A", folder, "neoforge-21.1.77").minecraft());
        assertEquals("1.21", LauncherImports.profileInstance("A", folder, "neoforge-21.0.10").minecraft());

        Path minecraft = Files.createDirectories(folder.resolve(".minecraft"));
        Path own = Files.createDirectories(folder.resolve("own"));
        Files.writeString(minecraft.resolve("launcher_profiles.json"), "{\"profiles\":{\"a\":{\"type\":\"latest-release\"},"
                + "\"b\":{\"name\":\"Own\",\"lastVersionId\":\"1.20.4\",\"gameDir\":" + Json.mapper().writeValueAsString(own.toString()) + "}}}");
        List<LauncherImports.Found> found = LauncherImports.minecraftLauncher(minecraft, kind -> "release".equals(kind) ? "1.21.11" : null).instances();
        assertEquals("1.21.11", found.get(0).minecraft());
        assertFalse(found.get(0).movable());
        assertTrue(found.get(1).movable());
        LauncherImporter.removeProfile(minecraft.resolve("launcher_profiles.json"), own);
        assertFalse(Files.readString(minecraft.resolve("launcher_profiles.json")).contains("Own"));
    }

    /**
     * Without values of the launcher, the version and loader come from the log.
     *
     * @throws Exception if a file can't be written
     */
    @Test
    void guessesFromTheGameDirectory() throws Exception {
        Path game = Files.createDirectories(folder.resolve("game").resolve("logs")).getParent();
        Files.writeString(game.resolve("logs").resolve("latest.log"), "[main/INFO]: Loading Minecraft 1.21.4 with Fabric Loader 0.16.9\n");
        GameGuess.Guess guess = GameGuess.guess(game);
        assertEquals("1.21.4", guess.minecraft());
        assertEquals(ModLoader.FABRIC, guess.loader());
        assertEquals("0.16.9", guess.loaderVersion());
        Files.writeString(game.resolve("logs").resolve("latest.log"), "[main/INFO]: ModLauncher running: args [--fml.neoForgeVersion, 21.1.77, --fml.mcVersion, 1.21.1, --fml.neoFormVersion, x]\n");
        guess = GameGuess.guess(game);
        assertEquals("1.21.1", guess.minecraft());
        assertEquals(ModLoader.NEOFORGE, guess.loader());
    }

    /**
     * A copy leaves the launcher alone, a link uses its folder, a move takes the folder out of it; deleting a linked
     * instance only removes the files of the app. A modpack is linked after the import.
     *
     * @throws Exception if a file can't be written
     */
    @Test
    void copiesMovesAndLinks() throws Exception {
        LocalInstances instances = new LocalInstances(folder.resolve("instanceFolders.json"), () -> folder.resolve("games"));
        ImportRegistry registry = new ImportRegistry(folder.resolve("imports.json"));
        AtomicReference<String> adopted = new AtomicReference<>();
        LauncherImporter importer = new LauncherImporter(instances, registry, (instance, pack) -> adopted.set(instance.id() + ":" + pack.versionId()));

        Path root = Files.createDirectories(folder.resolve("Other").resolve("Pack"));
        Path game = Files.createDirectories(root.resolve(".minecraft"));
        Files.createDirectories(game.resolve("mods"));
        Files.writeString(game.resolve("mods").resolve("a.jar"), "a");
        Files.createDirectories(game.resolve("versions"));
        Files.writeString(root.resolve("instance.cfg"), "name=Pack");
        LauncherImports.Found found = new LauncherImports.Found("prism", "Pack", game.toString(), root.toString(), "1.21.4", ModLoader.FABRIC,
                null, null, 1, null, new LauncherImports.Pack("modrinth", "P", "V", null, null), true, null);
        String launcher = folder.resolve("Other").toString();

        LocalInstance copy = importer.importInstance(found, launcher, LauncherImporter.Mode.COPY);
        assertEquals("a", Files.readString(copy.directory().resolve("mods").resolve("a.jar")));
        assertFalse(Files.exists(copy.directory().resolve("versions")));
        assertEquals(copy.id(), new ImportRegistry(folder.resolve("imports.json")).imported(game.toString()));
        assertEquals(copy.id() + ":V", adopted.get());

        LocalInstance linked = importer.importInstance(found, launcher, LauncherImporter.Mode.LINK);
        assertEquals(game.toAbsolutePath().normalize(), linked.directory().toAbsolutePath().normalize());
        assertThrows(IllegalArgumentException.class, () -> instances.rename(linked.id(), "other"));
        assertThrows(IllegalArgumentException.class, () -> importer.importInstance(found, launcher, LauncherImporter.Mode.LINK));
        assertTrue(instances.delete(linked.id()));
        assertTrue(Files.exists(game.resolve("mods").resolve("a.jar")));
        assertFalse(Files.exists(game.resolve(LocalInstances.INSTANCE_FILE)));

        LocalInstance moved = importer.importInstance(found, launcher, LauncherImporter.Mode.MOVE);
        assertEquals("a", Files.readString(moved.directory().resolve("mods").resolve("a.jar")));
        assertFalse(Files.exists(root));
        assertFalse(instances.isLinked(moved));
    }

    /**
     * @param folder  a game directory of the NEX App 3
     * @param json    its {@code zyneonInstance.json}
     * @throws Exception if a file can't be written
     */
    private static void nexApp3Instance(Path folder, String json) throws Exception {
        Files.createDirectories(folder.resolve("mods"));
        Files.writeString(folder.resolve("zyneonInstance.json"), json);
    }

    /**
     * The NEX App 3 is found through its settings, also with a moved instance folder; official instances name their
     * Zyndex 1 id, Modrinth packs their project, own instances nothing.
     *
     * @throws Exception if a file can't be written
     */
    @Test
    void readsNexApp3Instances() throws Exception {
        Path app = Files.createDirectories(folder.resolve("NEXUS App").resolve("data"));
        Path moved = folder.resolve("elsewhere").resolve("instances");
        Files.writeString(app.resolve("settings.json"), "{\"settings\":{\"minecraft\":{\"path\":" + Json.mapper().writeValueAsString(moved.toString().replace('\\', '/') + "/") + "}}}");
        nexApp3Instance(moved.resolve("official-essentialplus-26-4"), "{\"instance\":{\"info\":{\"name\":\"Essential+ 26.4\",\"version\":\"2.6.0\",\"author\":\"Zyneon Apex\"},"
                + "\"meta\":{\"id\":\"official/essentialplus/26-4\",\"origin\":\"https://zyneonstudios.github.io/nexus-nex/zyndex/index.json\"},"
                + "\"resources\":{\"icon\":\"https://example.org/icon.webp\"},\"versions\":{\"fabric\":\"0.20.1\",\"minecraft\":\"26.4\"}},\"scheme\":\"2024.7\"}");
        nexApp3Instance(moved.resolve("fo"), "{\"instance\":{\"info\":{\"name\":\"FO\",\"version\":\"16.1.0\"},\"meta\":{\"id\":\"modrinth-1KVo5zza\",\"origin\":\"no index\"},"
                + "\"versions\":{\"fabric\":\"0.20.1\",\"minecraft\":\"26.4.1\"}}}");
        nexApp3Instance(moved.resolve("own"), "{\"instance\":{\"info\":{\"name\":\"Own\"},\"meta\":{\"id\":\"own\",\"origin\":\"no index\"},"
                + "\"versions\":{\"minecraft\":\"26.2\",\"neoforge\":\"26.2.0.95\"}}}");
        Files.createDirectories(moved.resolve("not-an-instance").resolve("mods"));

        List<LauncherImports.Found> found = LauncherImports.nexApp3(app.getParent()).instances();
        assertEquals(3, found.size());
        LauncherImports.Found official = found.stream().filter(entry -> entry.name().equals("Essential+ 26.4")).findFirst().orElseThrow();
        assertEquals("26.4", official.minecraft());
        assertEquals(ModLoader.FABRIC, official.loader());
        assertEquals("0.20.1", official.loaderVersion());
        assertEquals("nex", official.pack().source());
        assertEquals("official/essentialplus/26-4", official.pack().projectId());
        assertNull(official.pack().versionId());
        assertEquals("2.6.0", official.pack().versionNumber());
        assertEquals("https://example.org/icon.webp", official.icon());
        LauncherImports.Found modrinth = found.stream().filter(entry -> entry.name().equals("FO")).findFirst().orElseThrow();
        assertEquals("modrinth", modrinth.pack().source());
        assertEquals("1KVo5zza", modrinth.pack().projectId());
        LauncherImports.Found own = found.stream().filter(entry -> entry.name().equals("Own")).findFirst().orElseThrow();
        assertNull(own.pack());
        assertEquals(ModLoader.NEOFORGE, own.loader());
        assertNull(LauncherImports.nexApp3(folder.resolve("missing")));
    }

    /**
     * A copied NEX App 3 instance leaves the files of the old app and its game behind and takes over its values and
     * settings; linked instances stay locked, own ones changeable.
     *
     * @throws Exception if a file can't be written
     */
    @Test
    void importsNexApp3Instances() throws Exception {
        Path game = folder.resolve("old").resolve("pack");
        nexApp3Instance(game, "{\"instance\":{\"info\":{\"name\":\"Pack\",\"version\":\"2.6.0\",\"summary\":\"Short\",\"authors\":[\"Apex\",\"Dev\"]},"
                + "\"meta\":{\"id\":\"official/x\",\"origin\":\"https://zyneonstudios.github.io/nexus-nex/zyndex/index.json\",\"description\":\"Long text\",\"tags\":[\"a\"]},"
                + "\"resources\":{\"background\":\"https://example.org/b.webp\"},\"versions\":{\"fabric\":\"0.20.1\",\"minecraft\":\"26.4\"}}}");
        Files.writeString(game.resolve("mods").resolve("a.jar"), "a");
        Files.writeString(game.resolve("zyneonSettings.json"), "{\"settings\":{\"memory\":4096,\"jvmArgs\":[\"-XX:+UseZGC\"]}}");
        Files.writeString(game.resolve("zyneonContents.json"), "{}");
        Files.writeString(game.resolve("26.4.json"), "{}");
        Files.writeString(game.resolve("fabric-loader-0.20.1-26.4.json"), "{}");
        Files.writeString(game.resolve("client.jar"), "jar");
        Files.writeString(game.resolve("zyneonAbout.md"), "# About");
        Files.writeString(game.resolve("options.txt"), "fov:1");
        LauncherImports.Found found = new LauncherImports.Found(LauncherImports.NEX_APP_3, "Pack", game.toString(), game.toString(), "26.4",
                ModLoader.FABRIC, "0.20.1", null, 1, null, new LauncherImports.Pack("nex", "official/x", null, "2.6.0", "Pack"), true, null);

        LocalInstances instances = new LocalInstances(folder.resolve("instanceFolders.json"), () -> folder.resolve("games"));
        AtomicReference<String> adopted = new AtomicReference<>();
        LauncherImporter importer = new LauncherImporter(instances, new ImportRegistry(folder.resolve("imports.json")),
                (instance, pack) -> adopted.set(pack.projectId() + "@" + pack.versionNumber()));
        LocalInstance copy = importer.importInstance(found, game.getParent().toString(), LauncherImporter.Mode.COPY);
        Path target = copy.directory();
        assertEquals("official/x@2.6.0", adopted.get());
        assertTrue(Files.exists(target.resolve("mods").resolve("a.jar")));
        assertTrue(Files.exists(target.resolve("options.txt")));
        for (String skipped : List.of("zyneonInstance.json", "zyneonSettings.json", "zyneonContents.json", "26.4.json", "fabric-loader-0.20.1-26.4.json", "client.jar")) {
            assertFalse(Files.exists(target.resolve(skipped)), skipped);
        }
        assertTrue(Files.exists(game.resolve("mods").resolve("a.jar")));
        LocalInstance imported = instances.get(copy.id());
        assertEquals("Short", imported.resource().summary());
        assertEquals("Apex", imported.resource().owner());
        assertFalse(imported.editable());
        assertEquals(4096, imported.settings().path("memory").asInt());
        assertEquals("-XX:+UseZGC", imported.settings().path("jvmArguments").asString());

        Path own = folder.resolve("old").resolve("own");
        nexApp3Instance(own, "{\"instance\":{\"info\":{\"name\":\"Own\"},\"meta\":{\"id\":\"own\"},\"versions\":{\"minecraft\":\"26.2\"}}}");
        LauncherImports.Found ownFound = new LauncherImports.Found(LauncherImports.NEX_APP_3, "Own", own.toString(), own.toString(), "26.2",
                ModLoader.VANILLA, null, null, 0, null, null, true, null);
        assertTrue(instances.get(importer.importInstance(ownFound, own.getParent().toString(), LauncherImporter.Mode.COPY).id()).editable());
    }
}

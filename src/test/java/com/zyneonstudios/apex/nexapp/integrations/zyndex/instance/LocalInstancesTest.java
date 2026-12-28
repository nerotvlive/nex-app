package com.zyneonstudios.apex.nexapp.integrations.zyndex.instance;

import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import com.zyneonstudios.apex.nexapp.utils.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the storage of game instances in the local Zyndex.
 */
class LocalInstancesTest {

    /** A folder that is deleted after each test. */
    @TempDir
    Path folder;

    /**
     * @return instances that remember their folders and keep their game directories in the temporary folder
     */
    private LocalInstances open() {
        return new LocalInstances(folder.resolve("instanceFolders.json"), () -> folder.resolve("games"));
    }

    /**
     * An instance keeps its values and survives a restart.
     *
     * @throws IOException if the files can't be written
     */
    @Test
    void createdInstanceIsStoredAsModpack() throws IOException {
        LocalInstance created = open().create("Test", "1.0", "1.21.4", ModLoader.FABRIC, "0.16.9");

        assertEquals("test", created.id());
        LocalInstance reopened = open().get(created.id());
        assertNotNull(reopened);
        assertEquals("Test", reopened.name());
        assertEquals("1.0", reopened.version());
        assertEquals("1.21.4", reopened.minecraftVersion());
        assertEquals(ModLoader.FABRIC, reopened.loader());
        assertEquals("0.16.9", reopened.loaderVersion());
        assertTrue(reopened.editable());
        assertEquals(folder.resolve("games").resolve("test"), reopened.directory());
        assertTrue(Files.isRegularFile(reopened.directory().resolve("nexInstance.json")));
        assertTrue(Files.isRegularFile(reopened.directory().resolve("nexSettings.json")));
        assertEquals(1, open().list().size());
    }

    /**
     * Overridden settings are stored per instance and removed again with {@code null}.
     *
     * @throws IOException if the files can't be written
     */
    @Test
    void settingsAreOverridesOfOneInstance() throws IOException {
        LocalInstances instances = open();
        LocalInstance first = instances.create("First", "1.0", "1.21.4", ModLoader.VANILLA, null);
        LocalInstance second = instances.create("Second", "1.0", "1.21.4", ModLoader.VANILLA, null);

        assertTrue(instances.setSetting(first.id(), "memory", Json.mapper().valueToTree(8192)));

        ObjectNode settings = instances.get(first.id()).settings();
        assertEquals(8192, settings.path("memory").asInt());
        String file = Files.readString(first.directory().resolve("nexSettings.json"));
        assertTrue(file.contains("8192"));
        assertFalse(Files.readString(first.directory().resolve("nexInstance.json")).contains("8192"));
        assertTrue(instances.get(second.id()).settings().isEmpty());

        assertTrue(instances.setSetting(first.id(), "memory", null));
        assertTrue(instances.get(first.id()).settings().isEmpty());
        assertThrows(IllegalArgumentException.class,
                () -> instances.setSetting(first.id(), "memory", Json.mapper().valueToTree(1)));
        assertThrows(IllegalArgumentException.class,
                () -> instances.setSetting(first.id(), "unknown", Json.mapper().valueToTree(1)));
    }

    /**
     * Deleting removes the entry and the game directory, other folders are left alone.
     *
     * @throws IOException if the files can't be written
     */
    @Test
    void deleteRemovesEntryAndFolder() throws IOException {
        LocalInstances instances = open();
        LocalInstance instance = instances.create("Gone", "1.0", "1.21.4", ModLoader.VANILLA, null);
        Path world = Files.createDirectories(instance.directory().resolve("saves").resolve("world"));
        Files.writeString(world.resolve("level.dat"), "data");

        assertTrue(instances.delete(instance.id()));

        assertNull(instances.get(instance.id()));
        assertFalse(Files.exists(instance.directory()));
        assertTrue(Files.isDirectory(folder.resolve("games")));
        assertFalse(instances.delete(instance.id()));
    }

    /**
     * Only ids in the format of a UUID are accepted, so no path can be smuggled in.
     */
    @Test
    void invalidIdsAreRejected() {
        LocalInstances instances = open();

        assertNull(instances.get("../etc"));
        assertNull(instances.get(null));
        assertFalse(LocalInstances.isId("Not-An-Id"));
        assertFalse(LocalInstances.isId("-leading"));
        assertFalse(LocalInstances.isId("double--hyphen"));
        assertFalse(LocalInstances.isId("with space"));
        assertTrue(LocalInstances.isId("my-world-2"));
        assertEquals(List.of(), instances.list());
    }

    /**
     * The id is the name in lowercase with only letters, digits and single hyphens.
     */
    @Test
    void slugKeepsOnlyLettersDigitsAndHyphens() {
        assertEquals("my-new-world", LocalInstances.slug("My New World"));
        assertEquals("mein-welt-a", LocalInstances.slug("  Mein Welt Ä!! "));
        assertEquals("1-21-4-fabric", LocalInstances.slug("1.21.4 (Fabric)"));
        assertEquals("instance", LocalInstances.slug("!!!"));
        assertEquals("instance-con", LocalInstances.slug("CON"));
        assertTrue(LocalInstances.slug("a".repeat(100)).length() <= 48);
    }

    /**
     * A name that is already taken gets a hyphen and eight random characters.
     *
     * @throws IOException if the files can't be written
     */
    @Test
    void takenIdGetsRandomSuffix() throws IOException {
        LocalInstances instances = open();
        LocalInstance first = instances.create("Same Name", "1.0", "1.21.4", ModLoader.VANILLA, null);
        LocalInstance second = instances.create("Same Name", "1.0", "1.21.4", ModLoader.VANILLA, null);

        assertEquals("same-name", first.id());
        assertTrue(second.id().matches("same-name-[a-z0-9]{8}"));
        assertTrue(LocalInstances.isId(second.id()));
        assertEquals(2, instances.list().size());
    }

    /**
     * Names from the internet lose control characters and direction marks and are shortened without splitting an
     * emoji; a name with nothing left becomes "Instance" and still gets a valid id.
     *
     * @throws IOException if the files can't be written
     */
    @Test
    void namesAreCleaned() throws IOException {
        assertEquals("Evil Pack", LocalInstances.cleanText("  Evil\u202E\u0000\n Pack\t ", 64));
        assertEquals("ab", LocalInstances.cleanText("ab\uD83D\uDE00", 2));
        assertEquals("ab\uD83D\uDE00", LocalInstances.cleanText("ab\uD83D\uDE00c", 3));
        assertEquals(64, LocalInstances.cleanText("x".repeat(10_000), 64).length());

        LocalInstances instances = open();
        LocalInstance blank = instances.create("\u202E\u0001  ", "1.0", "1.21.4", ModLoader.VANILLA, null);
        LocalInstance reserved = instances.create("CON", "1.0", "1.21.4", ModLoader.VANILLA, null);
        LocalInstance traversal = instances.create("../../x", "1.0", "1.21.4", ModLoader.VANILLA, null);

        assertEquals("Instance", blank.name());
        assertTrue(LocalInstances.isId(blank.id()));
        assertTrue(LocalInstances.isId(reserved.id()));
        assertTrue(LocalInstances.isId(traversal.id()));
        assertEquals(folder.resolve("games"), traversal.directory().getParent());
    }

    /**
     * A folder that is copied into the instances folder becomes an instance, with the id of its folder.
     *
     * @throws IOException if the files can't be written
     */
    @Test
    void copiedFolderIsDetected() throws IOException {
        LocalInstances instances = open();
        LocalInstance original = instances.create("Original", "1.0", "1.21.4", ModLoader.FABRIC, null);
        Path copy = folder.resolve("games").resolve("copy");
        Files.createDirectories(copy);
        Files.copy(original.directory().resolve("nexInstance.json"), copy.resolve("nexInstance.json"));
        Files.writeString(copy.resolve("nexSettings.json"), "{\"memory\": 6000}");

        LocalInstance detected = instances.get("copy");

        assertNotNull(detected);
        assertEquals("copy", detected.id());
        assertEquals(copy, detected.directory());
        assertEquals(ModLoader.FABRIC, detected.loader());
        assertEquals(6000, detected.settings().path("memory").asInt());
        assertEquals(2, instances.list().size());
    }

    /**
     * An instance whose file is gone is removed, also from the remembered folders.
     *
     * @throws IOException if the files can't be written
     */
    @Test
    void instanceWithoutFileIsRemoved() throws IOException {
        LocalInstances instances = open();
        LocalInstance instance = instances.create("Vanishing", "1.0", "1.21.4", ModLoader.VANILLA, null);
        instances.create("Staying", "1.0", "1.21.4", ModLoader.VANILLA, null);

        Files.delete(instance.directory().resolve("nexInstance.json"));

        assertNull(open().get("vanishing"));
        assertEquals(1, open().list().size());
        assertFalse(Files.readString(folder.resolve("instanceFolders.json")).contains("vanishing"));
    }

    /**
     * Instances in an earlier instances folder are still found after the folder changed.
     *
     * @throws IOException if the files can't be written
     */
    @Test
    void instancesOfAnEarlierFolderAreRemembered() throws IOException {
        Path[] current = {folder.resolve("first")};
        LocalInstances instances = new LocalInstances(folder.resolve("instanceFolders.json"), () -> current[0]);
        instances.create("Old", "1.0", "1.21.4", ModLoader.VANILLA, null);

        current[0] = folder.resolve("second");
        instances.create("New", "1.0", "1.21.4", ModLoader.VANILLA, null);

        assertEquals(2, instances.list().size());
        assertNotNull(instances.get("old"));
    }

    /**
     * Folders with an unusable name or a broken file are ignored.
     *
     * @throws IOException if the files can't be written
     */
    @Test
    void unusableFoldersAreIgnored() throws IOException {
        LocalInstances instances = open();
        LocalInstance good = instances.create("Good", "1.0", "1.21.4", ModLoader.VANILLA, null);
        Path badName = folder.resolve("games").resolve("Bad Name");
        Files.createDirectories(badName);
        Files.copy(good.directory().resolve("nexInstance.json"), badName.resolve("nexInstance.json"));
        Path broken = Files.createDirectories(folder.resolve("games").resolve("broken"));
        Files.writeString(broken.resolve("nexInstance.json"), "{ not json");

        assertEquals(1, instances.list().size());
    }

    /**
     * A loader version stored later goes under the first mod loader of the instance and is used from then on.
     *
     * @throws IOException if the instance can't be created
     */
    @Test
    void storesLoaderVersion() throws IOException {
        LocalInstances instances = open();
        LocalInstance created = instances.create("Forge", "1.0", "1.21.4", ModLoader.FORGE, null);
        assertNull(created.loaderVersion());
        assertTrue(instances.setLoaderVersion(created.id(), "1.21.4-54.0.0"));
        LocalInstance stored = instances.get(created.id());
        assertEquals("1.21.4-54.0.0", stored.loaderVersion());
        assertEquals("1.21.4-54.0.0", stored.modLoaderVersions().get("forge"));
        assertFalse(instances.setLoaderVersion("missing", "1"));
    }

    /**
     * The old description file is renamed, an older new one is replaced and a newer one is kept.
     *
     * @throws IOException if the files can't be written
     */
    @Test
    void migratesAboutFile() throws IOException {
        Path renamed = Files.createDirectories(folder.resolve("renamed"));
        Files.writeString(renamed.resolve(LocalInstances.LEGACY_ABOUT_FILE), "old launcher");
        LocalInstances.migrateAbout(renamed);
        assertEquals("old launcher", Files.readString(renamed.resolve(LocalInstances.ABOUT_FILE)));
        assertFalse(Files.exists(renamed.resolve(LocalInstances.LEGACY_ABOUT_FILE)));

        Path replaced = Files.createDirectories(folder.resolve("replaced"));
        Files.writeString(replaced.resolve(LocalInstances.ABOUT_FILE), "older");
        Files.setLastModifiedTime(replaced.resolve(LocalInstances.ABOUT_FILE), FileTime.fromMillis(1_000_000));
        Files.writeString(replaced.resolve(LocalInstances.LEGACY_ABOUT_FILE), "newer");
        LocalInstances.migrateAbout(replaced);
        assertEquals("newer", Files.readString(replaced.resolve(LocalInstances.ABOUT_FILE)));
        assertFalse(Files.exists(replaced.resolve(LocalInstances.LEGACY_ABOUT_FILE)));

        Path kept = Files.createDirectories(folder.resolve("kept"));
        Files.writeString(kept.resolve(LocalInstances.LEGACY_ABOUT_FILE), "older");
        Files.setLastModifiedTime(kept.resolve(LocalInstances.LEGACY_ABOUT_FILE), FileTime.fromMillis(1_000_000));
        Files.writeString(kept.resolve(LocalInstances.ABOUT_FILE), "newer");
        LocalInstances.migrateAbout(kept);
        assertEquals("newer", Files.readString(kept.resolve(LocalInstances.ABOUT_FILE)));
        assertTrue(Files.exists(kept.resolve(LocalInstances.LEGACY_ABOUT_FILE)));
    }

    /**
     * The description file of an instance is read, an instance without one has none.
     *
     * @throws IOException if the instance can't be created
     */
    @Test
    void readsAboutFile() throws IOException {
        LocalInstances instances = open();
        LocalInstance created = instances.create("About", "1.0", "1.21.4", ModLoader.VANILLA, null);
        assertNull(instances.about(created.id()));
        Files.writeString(created.directory().resolve(LocalInstances.ABOUT_FILE), "# Hello");
        assertEquals("# Hello", instances.about(created.id()));
        assertTrue(instances.writeAbout(created.id(), "# Changed ä"));
        assertEquals("# Changed ä", instances.about(created.id()));
        assertFalse(instances.writeAbout("missing", "x"));
    }

    /**
     * Changes are written to the instance file, a new id renames the game directory.
     *
     * @throws IOException if the instance can't be created or changed
     */
    @Test
    void updatesAndRenames() throws IOException {
        LocalInstances instances = open();
        LocalInstance created = instances.create("Old", "1.0", "1.21.4", ModLoader.VANILLA, null);
        LocalInstance changed = instances.update(created.id(), Json.mapper().readTree("{\"name\": \"New\", \"summary\": \"Short\"}"));
        assertEquals("New", changed.name());
        assertEquals("Short", changed.resource().summary());

        LocalInstance renamed = instances.rename(created.id(), "renamed");
        assertEquals("renamed", renamed.id());
        assertEquals("New", renamed.name());
        assertTrue(Files.isDirectory(folder.resolve("games").resolve("renamed")));
        assertFalse(Files.exists(folder.resolve("games").resolve(created.id())));
        assertNull(instances.get(created.id()));

        LocalInstance other = instances.create("Other", "1.0", "1.21.4", ModLoader.VANILLA, null);
        assertThrows(IllegalArgumentException.class, () -> instances.rename(other.id(), "renamed"));
        assertThrows(IllegalArgumentException.class, () -> instances.rename(other.id(), "Not Valid"));
    }

    /**
     * Pictures are copied into the style folder, replace one of another type and can be removed.
     *
     * @throws IOException if the files can't be written
     */
    @Test
    void storesStyleImages() throws IOException {
        LocalInstances instances = open();
        LocalInstance created = instances.create("Style", "1.0", "1.21.4", ModLoader.VANILLA, null);
        Path png = Files.write(folder.resolve("icon.PNG"), new byte[]{1, 2, 3});
        Path gif = Files.write(folder.resolve("icon.gif"), new byte[]{4, 5});
        Path text = Files.writeString(folder.resolve("icon.txt"), "no");

        assertTrue(instances.setStyleImage(created.id(), "icon", png));
        assertTrue(instances.localStyle(created.id()).containsKey("icon"));
        assertTrue(instances.setStyleImage(created.id(), "icon", gif));
        assertEquals("icon.gif", instances.styleImage(created.id(), "icon").getFileName().toString());
        assertFalse(Files.exists(LocalInstances.styleFolder(created.directory()).resolve("icon.png")));
        assertThrows(IllegalArgumentException.class, () -> instances.setStyleImage(created.id(), "icon", text));
        assertThrows(IllegalArgumentException.class, () -> instances.setStyleImage(created.id(), "cursor", png));

        assertTrue(instances.removeStyleImage(created.id(), "icon"));
        assertTrue(instances.localStyle(created.id()).isEmpty());
        assertNull(instances.styleImage(created.id(), "icon"));
    }

    /**
     * Pictures in the old style folder are moved into the hidden folder of the app.
     *
     * @throws IOException if the files can't be written
     */
    @Test
    void movesTheOldStyleFolder() throws IOException {
        LocalInstances instances = open();
        LocalInstance created = instances.create("Old style", "1.0", "1.21.4", ModLoader.VANILLA, null);
        Path legacy = Files.createDirectories(created.directory().resolve(LocalInstances.LEGACY_STYLE_FOLDER));
        Files.write(legacy.resolve("background.png"), new byte[]{7});

        Path moved = instances.styleImage(created.id(), "background");
        assertEquals(created.directory().resolve(".nex").resolve("style").resolve("background.png"), moved);
        assertFalse(Files.exists(legacy));
    }

    /**
     * A new picture always gets a newer time than the one it replaces, even if its source is older: the page loads
     * the picture by that time, an old time would show the old picture.
     *
     * @throws IOException if the files can't be written
     */
    @Test
    void newPictureGetsANewTime() throws IOException {
        LocalInstances instances = open();
        LocalInstance instance = instances.create("Pictures", "1.0", "1.21.4", ModLoader.VANILLA, null);
        Path first = Files.write(folder.resolve("first.png"), new byte[]{1});
        Path second = Files.write(folder.resolve("second.png"), new byte[]{2});
        Files.setLastModifiedTime(first, FileTime.fromMillis(2_000_000_000_000L));
        Files.setLastModifiedTime(second, FileTime.fromMillis(1_000_000_000_000L));
        assertTrue(instances.setStyleImage(instance.id(), "background", first));
        long before = instances.localStyle(instance.id()).get("background");
        assertTrue(instances.setStyleImage(instance.id(), "background", second));
        long after = instances.localStyle(instance.id()).get("background");
        assertTrue(after > before);
        assertEquals(2, Files.readAllBytes(instances.styleImage(instance.id(), "background"))[0]);
    }
}

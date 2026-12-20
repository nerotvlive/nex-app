package com.zyneonstudios.apex.nexapp.integrations.zyndex.instance;

import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import com.zyneonstudios.apex.nexapp.utils.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
}

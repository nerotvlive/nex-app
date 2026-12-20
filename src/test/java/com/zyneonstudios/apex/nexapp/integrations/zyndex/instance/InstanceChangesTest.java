package com.zyneonstudios.apex.nexapp.integrations.zyndex.instance;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.local.StoredInstance;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import com.zyneonstudios.apex.nexapp.utils.Json;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks how changes of the user are applied to an instance file. */
class InstanceChangesTest {

    /**
     * @return the file of a new Fabric instance that already started once
     */
    private static ObjectNode instance() {
        ObjectNode resource = StoredInstance.create("test", "Test", "1.0", "1.21.4", ModLoader.FABRIC, "0.16.9", 1);
        ((ObjectNode) resource.get("latestVersion")).put("installedVersion", "fabric-loader-0.16.9-1.21.4");
        return resource;
    }

    /**
     * @param json a JSON object
     * @return the parsed object
     */
    private static ObjectNode json(String json) {
        return (ObjectNode) Json.mapper().readTree(json);
    }

    /** Texts, lists and switches of the resource and the version are changed, blank values are removed. */
    @Test
    void changesMetadata() {
        ObjectNode resource = instance();
        boolean reinstall = InstanceChanges.apply(resource, json("""
                {"name": " New name ", "owner": "Zyneon", "contributors": ["a", " b ", "a", ""], "summary": "",
                 "description": "# Hello", "version": "2.0", "versionType": "beta", "minimumJavaVersion": 21,
                 "hidden": true, "environment": "client_only", "additionalTags": ["tag"]}
                """));
        assertFalse(reinstall);
        assertEquals("New name", resource.path("title").asString());
        assertEquals("Zyneon", resource.path("owner").asString());
        assertEquals(2, resource.path("contributors").size());
        assertFalse(resource.has("summary"));
        assertEquals("# Hello", resource.path("description").asString());
        assertTrue(resource.path("hidden").asBoolean());
        assertEquals("CLIENT_ONLY", resource.path("environment").asString());
        assertEquals("2.0", resource.path("latestVersion").path("version").asString());
        assertEquals("BETA", resource.path("latestVersion").path("versionType").asString());
        assertEquals(21, resource.path("latestVersion").path("minimumJavaVersion").asInt());
        assertEquals("fabric-loader-0.16.9-1.21.4", resource.path("latestVersion").path("installedVersion").asString());
    }

    /** A new mod loader drops the old loader version and the installed game, a loader version goes under the new loader. */
    @Test
    void changesGame() {
        ObjectNode resource = instance();
        assertTrue(InstanceChanges.apply(resource, json("{\"loaderVersion\": \"1.21.4-54.0.0\", \"loader\": \"FORGE\"}")));
        ObjectNode version = (ObjectNode) resource.get("latestVersion");
        assertEquals("forge", version.path("modLoaders").path(0).asString());
        assertEquals("1.21.4-54.0.0", version.path("modLoaderVersions").path("forge").asString());
        assertFalse(version.has("installedVersion"));

        assertTrue(InstanceChanges.apply(resource, json("{\"loader\": \"vanilla\"}")));
        assertTrue(resource.path("latestVersion").path("modLoaderVersions").isEmpty());

        assertTrue(InstanceChanges.apply(resource, json("{\"minecraftVersion\": \"1.20.1\"}")));
        assertEquals("1.20.1", resource.path("latestVersion").path("gameVersions").path(0).asString());
    }

    /** The publisher of a local instance follows its owner. */
    @Test
    void publisherFollowsOwner() {
        ObjectNode resource = instance();
        InstanceChanges.apply(resource, json("{\"owner\": \"Zyneon\"}"));
        assertEquals("Zyneon", resource.path("latestVersion").path("publisher").asString());
        InstanceChanges.apply(resource, json("{\"owner\": \"\"}"));
        assertFalse(resource.path("latestVersion").has("publisher"));
    }

    /** Pictures of the style are addresses, they can be removed one by one. */
    @Test
    void changesStyle() {
        ObjectNode resource = instance();
        InstanceChanges.apply(resource, json("{\"style\": {\"iconUrl\": \"https://example.com/icon.png\", \"logoUrl\": \"https://example.com/logo.png\"}}"));
        assertEquals("https://example.com/icon.png", resource.path("style").path("iconUrl").asString());
        InstanceChanges.apply(resource, json("{\"style\": {\"iconUrl\": null}}"));
        assertFalse(resource.path("style").has("iconUrl"));
        assertEquals("https://example.com/logo.png", resource.path("style").path("logoUrl").asString());
        InstanceChanges.apply(resource, json("{\"style\": {\"logoUrl\": \"\"}}"));
        assertTrue(resource.path("style").isNull());
    }

    /** Invalid changes are refused as a whole. */
    @Test
    void refusesInvalidChanges() {
        ObjectNode resource = instance();
        String before = resource.toString();
        assertThrows(IllegalArgumentException.class, () -> InstanceChanges.apply(resource, json("{\"name\": \"ok\", \"unknown\": 1}")));
        assertThrows(IllegalArgumentException.class, () -> InstanceChanges.apply(resource, json("{\"name\": \"ok\", \"name2\": 1}")));
        assertThrows(IllegalArgumentException.class, () -> InstanceChanges.apply(resource, json("{\"name\": \"ok\", \"loader\": \"spigot\"}")));
        assertThrows(IllegalArgumentException.class, () -> InstanceChanges.apply(resource, json("{\"name\": \"ok\", \"style\": {\"iconUrl\": \"javascript:alert(1)\"}}")));
        assertThrows(IllegalArgumentException.class, () -> InstanceChanges.apply(resource, json("{\"name\": \"ok\", \"downloadUrl\": \"file:///etc/passwd\"}")));
        assertThrows(IllegalArgumentException.class, () -> InstanceChanges.apply(resource, json("{\"name\": \"\"}")));
        assertThrows(IllegalArgumentException.class, () -> InstanceChanges.apply(resource, json("{\"name\": \"ok\", \"minimumJavaVersion\": 500}")));
        assertThrows(IllegalArgumentException.class, () -> InstanceChanges.apply(resource, json("{\"name\": \"ok\", \"hidden\": \"yes\"}")));
        assertEquals(before, resource.toString());
    }
}

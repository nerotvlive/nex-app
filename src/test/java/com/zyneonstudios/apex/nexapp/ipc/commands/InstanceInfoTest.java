package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResource;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import com.zyneonstudios.apex.nexapp.utils.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks that the frontend gets every value of an instance. */
class InstanceInfoTest {

    /** The folder of the test instances. */
    @TempDir
    Path folder;

    /**
     * Every value method of {@link LocalInstance}, the interfaces it extends and {@link ZyndexResource} is in the JSON of
     * the frontend.
     *
     * @throws IOException if the instance can't be created
     */
    @Test
    void containsEverySchemaValue() throws IOException {
        LocalInstances instances = new LocalInstances(folder.resolve("instanceFolders.json"), () -> folder.resolve("games"));
        LocalInstance instance = instances.create("Test", "1.0", "1.21.4", ModLoader.FABRIC, "0.16.9");
        JsonNode json = Json.mapper().valueToTree(InstanceCommands.info(instance));
        List<String> missing = new ArrayList<>();
        List<Method> methods = new ArrayList<>(List.of(LocalInstance.class.getMethods()));
        methods.addAll(List.of(ZyndexResource.class.getMethods()));
        for (Method method : methods) {
            String name = method.getName();
            if (method.getParameterCount() > 0 || Modifier.isStatic(method.getModifiers())) continue;
            if (name.equals("target") || name.equals("resource")) continue;
            if (!json.has(name)) missing.add(name);
        }
        assertTrue(missing.isEmpty(), "Missing values: " + missing);
        assertEquals("Test", json.path("name").asString());
        assertEquals("fabric", json.path("modLoaders").path(0).asString());
        assertEquals("0.16.9", json.path("modLoaderVersions").path("fabric").asString());
        assertEquals("MOD_PACK", json.path("type").asString());
        assertEquals(instance.directory().toString(), json.path("directory").asString());
        assertEquals("Test", json.path("title").asString());
        assertEquals("local", json.path("origin").asString());
        assertEquals("1.0", json.path("latestVersion").path("version").asString());
    }
}

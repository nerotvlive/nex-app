package com.zyneonstudios.apex.nexapp.integrations.zyndex.local;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.*;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.types.*;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.Map;

/** Converts the Zyndex resource interfaces to JSON and back into typed, detached resource views. */
public final class ZyndexResourceJson {

    /** Jackson type for loader version requirements. */
    private static final TypeReference<Map<String, String>> STRING_MAP = new TypeReference<>() {};

    /** Prevents instantiation. */
    private ZyndexResourceJson() {
    }

    /**
     * @param resource the resource to serialize
     * @return its JSON representation, including every published version
     */
    public static ObjectNode write(ZyndexResource resource) {
        if (resource instanceof StoredResource stored) return stored.data().deepCopy();
        ObjectNode json = Json.object();
        json.put("title", resource.title());
        json.put("id", resource.id());
        json.put("slug", resource.slug());
        json.put("origin", resource.origin());
        json.put("owner", resource.owner());
        json.put("hidden", resource.hidden());
        put(json, "contributors", resource.contributors());
        json.put("summary", resource.summary());
        json.put("description", resource.description());
        put(json, "additionalTags", resource.additionalTags());
        put(json, "environment", resource.environment());
        put(json, "type", resource.type());
        ZyndexResourceVersion latest = resource.latestVersion();
        json.set("latestVersion", latest == null ? Json.mapper().nullNode() : writeVersion(latest));
        json.set("versions", writeVersions(resource.versions()));
        json.set("betaVersions", writeVersions(resource.betaVersions()));
        json.set("alphaVersions", writeVersions(resource.alphaVersions()));
        ArrayNode categories = Json.array();
        ZyndexResourceCategory[] declaredCategories = resource.categories();
        if (declaredCategories != null) {
            for (ZyndexResourceCategory category : declaredCategories) {
                ObjectNode entry = Json.object();
                entry.put("title", category.title());
                entry.put("id", category.id());
                entry.put("slug", category.slug());
                put(entry, "type", category.type());
                categories.add(entry);
            }
        }
        json.set("categories", categories);
        ZyndexResourceStyle style = resource.style();
        if (style != null) {
            ObjectNode entry = Json.object();
            put(entry, "backgroundUrl", style.backgroundUrl());
            put(entry, "iconUrl", style.iconUrl());
            put(entry, "logoUrl", style.logoUrl());
            put(entry, "thumbnailUrl", style.thumbnailUrl());
            json.set("style", entry);
        } else {
            json.putNull("style");
        }
        return json;
    }

    /**
     * Serializes an array of resource versions.
     *
     * @param versions the versions
     * @return them as JSON array
     */
    private static ArrayNode writeVersions(ZyndexResourceVersion[] versions) {
        ArrayNode array = Json.array();
        if (versions != null) {
            for (ZyndexResourceVersion version : versions) array.add(writeVersion(version));
        }
        return array;
    }

    /**
     * Serializes shared and type-specific version metadata.
     *
     * @param version the version
     * @return it as JSON
     */
    private static ObjectNode writeVersion(ZyndexResourceVersion version) {
        if (version instanceof StoredVersion stored) return stored.data.deepCopy();
        ObjectNode json = Json.object();
        json.put("id", version.id());
        json.put("version", version.version());
        put(json, "versionType", version.versionType());
        put(json, "type", version.type());
        put(json, "downloadUrl", version.downloadUrl());
        json.put("publisher", version.publisher());
        put(json, "gameVersions", version.gameVersions());
        put(json, "dependencies", version.dependencies());
        if (version instanceof ZyndexFile file) {
            json.put("fileName", file.fileName());
            json.put("filePath", file.filePath());
            json.put("fileHash", file.fileHash());
            json.put("fileHashAlgorithm", file.fileHashAlgorithm());
            json.put("fileSize", file.fileSize());
        }
        if (version instanceof ZyndexMinecraftPack pack) {
            json.put("packFormat", pack.packFormat());
            put(json, "minPackFormat", pack.minPackFormat());
            put(json, "maxPackFormat", pack.maxPackFormat());
        }
        if (version instanceof ZyndexModdedFile file) {
            put(json, "modLoaders", file.modLoaders());
            put(json, "modLoaderVersions", file.modLoaderVersions());
        }
        switch (version) {
            case ZyndexDatapack datapack -> put(json, "requiredFeatures", datapack.requiredFeatures());
            case ZyndexResourcepack resourcepack -> json.put("textureResolution", resourcepack.textureResolution());
            case ZyndexMod mod -> {
                put(json, "modIds", mod.modIds());
                json.put("minimumJavaVersion", mod.minimumJavaVersion());
            }
            case ZyndexModpack modpack -> {
                json.put("archiveFormat", modpack.archiveFormat());
                json.put("minimumJavaVersion", modpack.minimumJavaVersion());
                json.put("autoUpdate", modpack.autoUpdate());
                json.put("editable", modpack.editable());
            }
            case ZyndexShaderpack shaderpack -> {
                put(json, "shaderLoaders", shaderpack.shaderLoaders());
                put(json, "shaderLoaderVersions", shaderpack.shaderLoaderVersions());
                json.put("minimumOpenGlVersion", shaderpack.minimumOpenGlVersion());
            }
            case ZyndexWorld world -> {
                json.put("dataVersion", world.dataVersion());
                json.put("worldDirectory", world.worldDirectory());
            }
            default -> {
            }
        }
        return json;
    }

    /**
     * Writes a named property through the shared Jackson mapper.
     *
     * @param json  the object to write into
     * @param name  the property
     * @param value the value
     */
    private static void put(ObjectNode json, String name, Object value) {
        json.set(name, Json.mapper().valueToTree(value));
    }

    /**
     * @param json the stored resource definition
     * @return a detached resource with typed version accessors
     */
    static ZyndexResource read(JsonNode json) {
        if (!(json instanceof ObjectNode object)) {
            throw new IllegalArgumentException("A Zyndex resource must be a JSON object");
        }
        return new StoredResource(object);
    }

    /**
     * Reads a property, providing a fallback for absent or null metadata.
     *
     * @param json     the object
     * @param name     the property
     * @param type     the type to read
     * @param fallback the value if it is absent or {@code null}
     * @param <T>      the type
     * @return the value
     */
    static <T> T value(JsonNode json, String name, Class<T> type, T fallback) {
        JsonNode node = json.get(name);
        if (node == null || node.isNull()) return fallback;
        if (type == String.class && node.isString()) return type.cast(node.asString());
        return Json.mapper().treeToValue(node, type);
    }

    /**
     * Reads an optional map of loader version requirements.
     *
     * @param data the object
     * @param name the property
     * @return the map, empty if it is absent
     */
    static Map<String, String> stringMap(JsonNode data, String name) {
        JsonNode node = data.get(name);
        return node == null || node.isNull() ? Map.of()
                : Json.mapper().convertValue(node, STRING_MAP);
    }

}

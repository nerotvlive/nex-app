package com.zyneonstudios.apex.nexapp.integrations.zyndex.local;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.*;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.types.*;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.net.URL;
import java.util.Map;

import static com.zyneonstudios.apex.nexapp.integrations.zyndex.local.ZyndexResourceJson.stringMap;
import static com.zyneonstudios.apex.nexapp.integrations.zyndex.local.ZyndexResourceJson.value;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceVersionType;

/** Shared metadata for a stored version. */
class StoredVersion implements ZyndexResourceVersion {

    /** The detached version metadata. */
    protected final ObjectNode data;

    /** @param data the stored version metadata */
    StoredVersion(ObjectNode data) {
        this.data = data;
    }

    /** {@inheritDoc} */
    @Override
    public String id() {
        return value(data, "id", String.class, null);
    }

    /** {@inheritDoc} */
    @Override
    public String version() {
        return value(data, "version", String.class, null);
    }

    /** {@inheritDoc} */
    @Override
    public ZyndexResourceVersionType versionType() {
        return value(data, "versionType", ZyndexResourceVersionType.class, ZyndexResourceVersionType.RELEASE);
    }

    /** {@inheritDoc} */
    @Override
    public ZyndexResourceType type() {
        return value(data, "type", ZyndexResourceType.class, ZyndexResourceType.CUSTOM);
    }

    /** {@inheritDoc} */
    @Override
    public URL downloadUrl() {
        return value(data, "downloadUrl", URL.class, null);
    }

    /** {@inheritDoc} */
    @Override
    public String publisher() {
        return value(data, "publisher", String.class, null);
    }

    /** {@inheritDoc} */
    @Override
    public String[] gameVersions() {
        return value(data, "gameVersions", String[].class, new String[0]);
    }

    /** {@inheritDoc} */
    @Override
    public ZyndexResourceDependency[] dependencies() {
        return value(data, "dependencies", ZyndexResourceDependency[].class, new ZyndexResourceDependency[0]);
    }

    /**
     * Reads a version using the resource type and release channel as defaults for older definitions.
     *
     * @param json    the stored version
     * @param type    the type of the resource
     * @param channel the release channel
     * @return the version
     */
    static ZyndexResourceVersion read(JsonNode json, ZyndexResourceType type, ZyndexResourceVersionType channel) {
        if (json == null || json.isNull()) return null;
        if (!(json instanceof ObjectNode object)) {
            throw new IllegalArgumentException("A Zyndex resource version must be a JSON object");
        }
        ZyndexResourceType resourceType = value(object, "type", ZyndexResourceType.class, type);
        ZyndexResourceVersionType versionType = value(object, "versionType", ZyndexResourceVersionType.class, channel);
        ObjectNode data = object;
        if (!resourceType.name().equals(object.path("type").asString(null))
                || !versionType.name().equals(object.path("versionType").asString(null))) {
            data = Json.object().setAll(object);
            data.put("type", resourceType.name());
            data.put("versionType", versionType.name());
        }
        return switch (resourceType) {
            case FILE -> new StoredFile(data);
            case DATAPACK -> new StoredDatapack(data);
            case RESOURCE_PACK -> new StoredResourcepack(data);
            case MOD -> new StoredMod(data);
            case MOD_PACK -> new StoredModpack(data);
            case SHADER_PACK -> new StoredShaderpack(data);
            case WORLD -> new StoredWorld(data);
            case CUSTOM -> new StoredVersion(data);
        };
    }

    /** A stored file version. */
    static class StoredFile extends StoredVersion implements ZyndexFile {

        /** @param data the stored version metadata */
        StoredFile(ObjectNode data) {
            super(data);
        }

        /** {@inheritDoc} */
        @Override
        public String fileName() {
            return value(data, "fileName", String.class, null);
        }

        /** {@inheritDoc} */
        @Override
        public String filePath() {
            return value(data, "filePath", String.class, null);
        }

        /** {@inheritDoc} */
        @Override
        public String fileHash() {
            return value(data, "fileHash", String.class, null);
        }

        /** {@inheritDoc} */
        @Override
        public String fileHashAlgorithm() {
            return value(data, "fileHashAlgorithm", String.class, null);
        }

        /** {@inheritDoc} */
        @Override
        public long fileSize() {
            return data.path("fileSize").asLong(-1);
        }
    }

    /** Shared metadata for stored Minecraft data and resource packs. */
    private static class StoredMinecraftPack extends StoredFile implements ZyndexMinecraftPack {

        /** @param data the stored version metadata */
        private StoredMinecraftPack(ObjectNode data) {
            super(data);
        }

        /** {@inheritDoc} */
        @Override
        public Integer packFormat() {
            return value(data, "packFormat", Integer.class, null);
        }

        /** {@inheritDoc} */
        @Override
        public ZyndexPackFormat minPackFormat() {
            return value(data, "minPackFormat", ZyndexPackFormat.class, null);
        }

        /** {@inheritDoc} */
        @Override
        public ZyndexPackFormat maxPackFormat() {
            return value(data, "maxPackFormat", ZyndexPackFormat.class, null);
        }
    }

    /** A stored data pack version. */
    private static final class StoredDatapack extends StoredMinecraftPack implements ZyndexDatapack {

        /** @param data the stored version metadata */
        private StoredDatapack(ObjectNode data) {
            super(data);
        }

        /** {@inheritDoc} */
        @Override
        public String[] requiredFeatures() {
            return value(data, "requiredFeatures", String[].class, new String[0]);
        }
    }

    /** A stored resource pack version. */
    private static final class StoredResourcepack extends StoredMinecraftPack implements ZyndexResourcepack {

        /** @param data the stored version metadata */
        private StoredResourcepack(ObjectNode data) {
            super(data);
        }

        /** {@inheritDoc} */
        @Override
        public Integer textureResolution() {
            return value(data, "textureResolution", Integer.class, null);
        }
    }

    /** File metadata shared by mods, modpacks and worlds. */
    abstract static class StoredModdedFile extends StoredFile implements ZyndexModdedFile {

        /** @param data the stored version metadata */
        StoredModdedFile(ObjectNode data) {
            super(data);
        }

        /** {@inheritDoc} */
        @Override
        public String[] modLoaders() {
            return value(data, "modLoaders", String[].class, new String[0]);
        }

        /** {@inheritDoc} */
        @Override
        public Map<String, String> modLoaderVersions() {
            return stringMap(data, "modLoaderVersions");
        }
    }

    /** A stored mod version. */
    private static final class StoredMod extends StoredModdedFile implements ZyndexMod {

        /** @param data the stored version metadata */
        private StoredMod(ObjectNode data) {
            super(data);
        }

        /** {@inheritDoc} */
        @Override
        public String[] modIds() {
            return value(data, "modIds", String[].class, new String[0]);
        }

        /** {@inheritDoc} */
        @Override
        public Integer minimumJavaVersion() {
            return value(data, "minimumJavaVersion", Integer.class, null);
        }
    }

    /** A stored modpack version. */
    static class StoredModpack extends StoredModdedFile implements ZyndexModpack {

        /** @param data the stored version metadata */
        StoredModpack(ObjectNode data) {
            super(data);
        }

        /** {@inheritDoc} */
        @Override
        public String archiveFormat() {
            return value(data, "archiveFormat", String.class, null);
        }

        /** {@inheritDoc} */
        @Override
        public Integer minimumJavaVersion() {
            return value(data, "minimumJavaVersion", Integer.class, null);
        }

        /** {@inheritDoc} */
        @Override
        public boolean autoUpdate() {
            return data.path("autoUpdate").asBoolean(false);
        }

        /** {@inheritDoc} */
        @Override
        public boolean editable() {
            return data.path("editable").asBoolean(false);
        }
    }

    /** A stored shader pack version. */
    private static final class StoredShaderpack extends StoredFile implements ZyndexShaderpack {

        /** @param data the stored version metadata */
        private StoredShaderpack(ObjectNode data) {
            super(data);
        }

        /** {@inheritDoc} */
        @Override
        public String[] shaderLoaders() {
            return value(data, "shaderLoaders", String[].class, new String[0]);
        }

        /** {@inheritDoc} */
        @Override
        public Map<String, String> shaderLoaderVersions() {
            return stringMap(data, "shaderLoaderVersions");
        }

        /** {@inheritDoc} */
        @Override
        public String minimumOpenGlVersion() {
            return value(data, "minimumOpenGlVersion", String.class, null);
        }
    }

    /** A stored world version. */
    private static final class StoredWorld extends StoredModdedFile implements ZyndexWorld {

        /** @param data the stored version metadata */
        private StoredWorld(ObjectNode data) {
            super(data);
        }

        /** {@inheritDoc} */
        @Override
        public Integer dataVersion() {
            return value(data, "dataVersion", Integer.class, null);
        }

        /** {@inheritDoc} */
        @Override
        public String worldDirectory() {
            return value(data, "worldDirectory", String.class, null);
        }
    }
}

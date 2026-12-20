package com.zyneonstudios.apex.nexapp.integrations.zyndex.local;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResource;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.nio.file.Path;
import java.util.Locale;

/**
 * A game instance stored as a modpack resource in the local Zyndex. The resource holds the name, its latest version
 * holds everything else: the modpack values of Zyndex and the extra values {@code created}, {@code lastPlayed} and
 * {@code settings}.
 */
public final class StoredInstance extends StoredVersion.StoredModpack implements LocalInstance {

    /** The origin of resources that were created by this app. */
    public static final String ORIGIN = "local";

    /** The owner of a new instance when nobody is signed in. */
    public static final String ANONYMOUS_OWNER = "Anonymous";

    /** The resource object of the index. */
    private final ObjectNode resource;

    /**
     * @param resource the resource object of the index
     * @param version  its latest version
     */
    private StoredInstance(ObjectNode resource, ObjectNode version) {
        super(version);
        this.resource = resource;
    }

    /**
     * @param resource a resource of the local index
     * @return the instance, {@code null} if the resource isn't an instance of this app
     */
    public static LocalInstance of(ZyndexResource resource) {
        if (!(resource instanceof StoredResource stored)) {
            return null;
        }
        ObjectNode data = stored.data();
        if (!ORIGIN.equals(data.path("origin").asString(null))) {
            return null;
        }
        if (!"MOD_PACK".equals(data.path("type").asString(null))) {
            return null;
        }
        if (!(data.get("latestVersion") instanceof ObjectNode version)) {
            return null;
        }
        return new StoredInstance(data, version);
    }

    /**
     * @param resource the resource object, for example read from a {@code nexInstance.json}
     * @return the resource, ready to be added to an index
     */
    public static ZyndexResource read(ObjectNode resource) {
        return new StoredResource(resource);
    }

    /**
     * Builds the content of the {@code nexInstance.json} of a new instance. The game directory and the settings are
     * not stored there: the directory is the folder of the file and the settings are in the {@code nexSettings.json}
     * next to it.
     *
     * @param id               the id, also used as slug and as name of the folder, see {@code LocalInstances}
     * @param name             the name shown in the library
     * @param version          the version of the instance
     * @param minecraftVersion the Minecraft version
     * @param loader           the mod loader
     * @param loaderVersion    the version of the mod loader, {@code null} for the recommended one
     * @param created          the creation time in milliseconds since the epoch
     * @return the resource object, owned by {@link #ANONYMOUS_OWNER}
     */
    public static ObjectNode create(String id, String name, String version, String minecraftVersion,
                                    ModLoader loader, String loaderVersion, long created) {
        return create(id, name, version, minecraftVersion, loader, loaderVersion, ANONYMOUS_OWNER, created);
    }

    /**
     * Builds the content of the {@code nexInstance.json} of a new instance, see
     * {@link #create(String, String, String, String, ModLoader, String, long)}.
     *
     * @param id               the id, also used as slug and as name of the folder, see {@code LocalInstances}
     * @param name             the name shown in the library
     * @param version          the version of the instance
     * @param minecraftVersion the Minecraft version
     * @param loader           the mod loader
     * @param loaderVersion    the version of the mod loader, {@code null} for the recommended one
     * @param owner            the owner, also the publisher of the version; {@link #ANONYMOUS_OWNER} if blank
     * @param created          the creation time in milliseconds since the epoch
     * @return the resource object
     */
    public static ObjectNode create(String id, String name, String version, String minecraftVersion,
                                    ModLoader loader, String loaderVersion, String owner, long created) {
        String ownerName = owner == null || owner.isBlank() ? ANONYMOUS_OWNER : owner.strip();
        String loaderName = loader.name().toLowerCase(Locale.ROOT);

        ObjectNode versionNode = Json.object();
        versionNode.put("id", id);
        versionNode.put("version", version);
        versionNode.put("versionType", "RELEASE");
        versionNode.put("publisher", ownerName);
        versionNode.put("type", "MOD_PACK");
        versionNode.putArray("gameVersions").add(minecraftVersion);
        versionNode.putArray("dependencies");
        versionNode.put("fileSize", -1);
        versionNode.putArray("modLoaders").add(loaderName);
        ObjectNode loaderVersions = versionNode.putObject("modLoaderVersions");
        if (loaderVersion != null) {
            loaderVersions.put(loaderName, loaderVersion);
        }
        versionNode.put("editable", true);
        versionNode.put("autoUpdate", false);
        versionNode.put("created", created);

        ObjectNode resourceNode = Json.object();
        resourceNode.put("title", name);
        resourceNode.put("id", id);
        resourceNode.put("slug", id);
        resourceNode.put("origin", ORIGIN);
        resourceNode.put("owner", ownerName);
        resourceNode.put("hidden", false);
        resourceNode.put("type", "MOD_PACK");
        resourceNode.set("latestVersion", versionNode);
        resourceNode.putArray("versions");
        resourceNode.putArray("betaVersions");
        resourceNode.putArray("alphaVersions");
        return resourceNode;
    }

    /** {@inheritDoc} */
    @Override
    public String name() {
        return resource.path("title").asString("");
    }

    /** {@inheritDoc} */
    @Override
    public ZyndexResource resource() {
        return new StoredResource(resource.deepCopy());
    }

    /** {@inheritDoc} */
    @Override
    public String minecraftVersion() {
        String[] versions = gameVersions();
        if (versions.length == 0) {
            return "";
        }
        return versions[0];
    }

    /** {@inheritDoc} */
    @Override
    public ModLoader loader() {
        String[] loaders = modLoaders();
        if (loaders.length == 0) {
            return ModLoader.VANILLA;
        }
        try {
            return ModLoader.valueOf(loaders[0].toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return ModLoader.VANILLA;
        }
    }

    /** {@inheritDoc} */
    @Override
    public String loaderVersion() {
        String[] loaders = modLoaders();
        if (loaders.length == 0) {
            return null;
        }
        return modLoaderVersions().get(loaders[0]);
    }

    /** {@inheritDoc} */
    @Override
    public Path directory() {
        return Path.of(filePath());
    }

    /** {@inheritDoc} */
    @Override
    public long created() {
        return data.path("created").asLong(0);
    }

    /** {@inheritDoc} */
    @Override
    public Long lastPlayed() {
        JsonNode played = data.get("lastPlayed");
        if (played == null || !played.isIntegralNumber()) {
            return null;
        }
        return played.asLong();
    }

    /** {@inheritDoc} */
    @Override
    public String installedVersion() {
        String version = data.path("installedVersion").asString(null);
        if (version == null || version.isBlank()) {
            return null;
        }
        return version;
    }

    /** {@inheritDoc} */
    @Override
    public ObjectNode settings() {
        if (data.get("settings") instanceof ObjectNode settings) {
            return settings.deepCopy();
        }
        return Json.object();
    }
}

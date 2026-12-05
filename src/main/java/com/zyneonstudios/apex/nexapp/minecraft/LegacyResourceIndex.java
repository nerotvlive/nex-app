package com.zyneonstudios.apex.nexapp.minecraft;

import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

/**
 * A read-only view of installed official audio assets in the comma-separated format used before Alpha 1.1.2_01.
 * Only named, content-addressed assets from the installed index can be served.
 */
final class LegacyResourceIndex {

    /** Maximum size of an individual legacy audio asset. */
    private static final long MAX_AUDIO_SIZE = 32L * 1024 * 1024;

    /** Empty index for versions without legacy resources. */
    static final LegacyResourceIndex EMPTY = new LegacyResourceIndex(Map.of());

    /** Allowed resource names and their shared files. */
    private final Map<String, Resource> resources;

    /**
     * An installed, content-addressed audio asset.
     *
     * @param file the shared asset object
     * @param size its expected size
     */
    record Resource(Path file, long size) {
        /** @return whether the original asset remains available */
        boolean available() {
            try {
                return Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && Files.size(file) == size;
            } catch (IOException e) {
                return false;
            }
        }
    }

    /**
     * @param resources exact resource names and files
     */
    private LegacyResourceIndex(Map<String, Resource> resources) {
        this.resources = Map.copyOf(resources);
    }

    /**
     * Builds the legacy audio index from the same installed files used by the normal asset installer.
     *
     * @param paths shared Minecraft paths
     * @param version resolved game version
     * @return the available official audio resources
     * @throws IOException if the installed asset index cannot be read
     */
    static LegacyResourceIndex load(MinecraftPaths paths, ResolvedVersion version) throws IOException {
        Path file = paths.assets().resolve("indexes").resolve(version.assetsId() + ".json");
        if (!Files.isRegularFile(file)) return EMPTY;
        Map<String, Resource> entries = new TreeMap<>();
        for (Map.Entry<String, JsonNode> entry : Nodes.read(file).path("objects").properties()) {
            String name = entry.getKey();
            if (!name.matches("(sound|newsound|music|newmusic|streaming)/[A-Za-z0-9_ /.-]+\\.(?:ogg|mus)") ||
                    name.contains("..") || name.contains("//")) continue;
            String hash = Nodes.text(entry.getValue(), "hash");
            long size = Nodes.number(entry.getValue(), "size", -1);
            if (hash == null || !hash.matches("[0-9a-f]{40}") || size <= 0 || size > MAX_AUDIO_SIZE) continue;
            Resource resource = new Resource(paths.assets().resolve("objects").resolve(hash.substring(0, 2)).resolve(hash), size);
            if (resource.available()) entries.put(name, resource);
        }
        return new LegacyResourceIndex(entries);
    }

    /**
     * @return the original line-based resource listing format: name,size,timestamp
     */
    byte[] listing() {
        StringBuilder result = new StringBuilder();
        new TreeMap<>(resources).forEach((name, resource) -> {
            if (resource.available()) result.append(name).append(',').append(resource.size()).append(",0\n");
        });
        return result.toString().getBytes(StandardCharsets.US_ASCII);
    }

    /**
     * @param name exact relative resource name from the listing
     * @return the installed asset, or null if it is not listed
     */
    Resource resource(String name) {
        Resource resource = resources.get(name);
        return resource != null && resource.available() ? resource : null;
    }
}

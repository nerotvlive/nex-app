package com.zyneonstudios.apex.nexapp.minecraft;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Mojang's list of every Minecraft version. The last downloaded copy is kept, so installed versions can also be
 * listed while offline.
 *
 * @param latestRelease  the id of the newest release
 * @param latestSnapshot the id of the newest snapshot
 * @param versions       all versions, newest first
 */
public record VersionManifest(String latestRelease, String latestSnapshot, List<GameVersion> versions) {

    private static final Logger LOGGER = Logger.get("Minecraft");
    private static final String URL = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";

    /**
     * Downloads the manifest and falls back to the cached copy if Mojang can't be reached.
     *
     * @param paths the shared Minecraft directory
     * @return the manifest
     * @throws IOException if it can't be downloaded and there is no cached copy
     */
    static VersionManifest load(MinecraftPaths paths) throws IOException {
        Path cache = paths.versions().resolve("version_manifest_v2.json");
        JsonNode node;
        try {
            String text = Downloader.text(URL);
            node = Nodes.parse(text, URL);
            Files.createDirectories(cache.getParent());
            Files.writeString(cache, text);
        } catch (IOException e) {
            if (!Files.isRegularFile(cache)) throw e;
            LOGGER.warn("Using the cached version manifest: " + e.getMessage());
            node = Nodes.read(cache);
        }
        List<GameVersion> versions = new ArrayList<>();
        for (JsonNode version : Nodes.array(node, "versions")) {
            String id = Nodes.text(version, "id");
            if (id == null) continue;
            versions.add(new GameVersion(id, Nodes.text(version, "type"), Nodes.text(version, "url"), Nodes.text(version, "sha1"), Nodes.text(version, "releaseTime")));
        }
        JsonNode latest = node.path("latest");
        return new VersionManifest(Nodes.text(latest, "release"), Nodes.text(latest, "snapshot"), List.copyOf(versions));
    }

    /**
     * @param id a version id
     * @return the version, empty if Mojang doesn't know it
     */
    public Optional<GameVersion> find(String id) {
        return versions.stream().filter(version -> version.id().equals(id)).findFirst();
    }

    /**
     * @return only the full releases, newest first
     */
    public List<GameVersion> releases() {
        return versions.stream().filter(GameVersion::isRelease).toList();
    }
}

package com.zyneonstudios.apex.nexapp.minecraft;

import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Installs Fabric and Quilt. Both meta servers deliver a ready version file that inherits from the vanilla version.
 */
final class FabricInstaller {

    /** The meta server of Fabric. */
    private static final String FABRIC_META = "https://meta.fabricmc.net/v2";
    /** The meta server of Quilt. */
    private static final String QUILT_META = "https://meta.quiltmc.org/v3";

    /** Only static methods. */
    private FabricInstaller() {
    }

    /**
     * @param loader {@link ModLoader#FABRIC} or {@link ModLoader#QUILT}
     * @return the base URL of the meta server
     */
    static String meta(ModLoader loader) {
        return loader == ModLoader.QUILT ? QUILT_META : FABRIC_META;
    }

    /**
     * Writes the version file of a loader version.
     *
     * @param paths            the shared Minecraft directory
     * @param loader           {@link ModLoader#FABRIC} or {@link ModLoader#QUILT}
     * @param minecraftVersion the Minecraft version
     * @param loaderVersion    the loader version
     * @return the id of the written version
     * @throws IOException if the meta server doesn't know the combination
     */
    static String install(MinecraftPaths paths, ModLoader loader, String minecraftVersion, String loaderVersion) throws IOException {
        String url = meta(loader) + "/versions/loader/" + encode(minecraftVersion) + "/" + encode(loaderVersion) + "/profile/json";
        JsonNode profile = Downloader.json(url);
        String id = Nodes.text(profile, "id");
        if (id == null || id.contains("/") || id.contains("\\") || id.contains("..")) throw new GameInstallException("Invalid " + loader + " profile from " + url);
        Nodes.write(paths.versionJson(id), profile);
        return id;
    }

    /**
     * @param value a path segment
     * @return the segment encoded for a URL
     */
    static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}

package com.zyneonstudios.apex.nexapp.minecraft;

import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lists the versions of the mod loaders for a Minecraft version.
 */
public final class LoaderVersions {

    /** A version in Maven metadata. */
    private static final Pattern MAVEN_VERSION = Pattern.compile("<version>([^<]+)</version>");
    /** The recommended and latest Forge versions. */
    private static final String FORGE_PROMOTIONS = "https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json";
    /** The NeoForge versions. */
    private static final String NEOFORGE_VERSIONS = "https://maven.neoforged.net/api/maven/versions/releases/net/neoforged/";

    /** Only static methods. */
    private LoaderVersions() {
    }

    /**
     * @param loader           the mod loader
     * @param minecraftVersion the Minecraft version
     * @return the loader versions, newest first, empty for {@link ModLoader#VANILLA}
     * @throws IOException if the version list can't be loaded
     */
    static List<String> list(ModLoader loader, String minecraftVersion) throws IOException {
        return switch (loader) {
            case VANILLA -> List.of();
            case FABRIC, QUILT -> {
                List<String> versions = new ArrayList<>();
                for (JsonNode entry : fabricEntries(loader, minecraftVersion)) {
                    String version = Nodes.text(entry.path("loader"), "version");
                    if (version != null) versions.add(version);
                }
                yield newestFirst(versions);
            }
            case FORGE -> {
                String metadata = Downloader.text(ForgeInstaller.FORGE_MAVEN + "net/minecraftforge/forge/maven-metadata.xml");
                List<String> versions = new ArrayList<>();
                Matcher matcher = MAVEN_VERSION.matcher(metadata);
                while (matcher.find()) {
                    if (matcher.group(1).startsWith(minecraftVersion + "-")) versions.add(matcher.group(1));
                }
                yield newestFirst(versions);
            }
            case NEOFORGE -> {
                boolean legacy = minecraftVersion.equals("1.20.1");
                JsonNode response = Downloader.json(NEOFORGE_VERSIONS + (legacy ? "forge" : "neoforge"));
                String prefix = legacy ? "1.20.1-" : neoForgePrefix(minecraftVersion);
                List<String> versions = new ArrayList<>();
                for (JsonNode version : Nodes.array(response, "versions")) {
                    if (version.isString() && version.stringValue().startsWith(prefix)) versions.add(version.stringValue());
                }
                yield newestFirst(versions);
            }
        };
    }

    /**
     * Picks the version to install if none is given: the recommended Forge version, the newest stable Fabric version,
     * the newest Quilt version (Quilt publishes almost only betas, and its list isn't sorted) and the newest NeoForge
     * version that isn't a beta.
     *
     * @param loader           the mod loader
     * @param minecraftVersion the Minecraft version
     * @return the loader version
     * @throws IOException if there is no version for this Minecraft version
     */
    static String recommended(ModLoader loader, String minecraftVersion) throws IOException {
        switch (loader) {
            case QUILT -> {
                List<String> versions = list(loader, minecraftVersion);
                if (!versions.isEmpty()) return versions.getFirst();
            }
            case FABRIC -> {
                List<JsonNode> entries = fabricEntries(loader, minecraftVersion);
                for (JsonNode entry : entries) {
                    JsonNode info = entry.path("loader");
                    String version = Nodes.text(info, "version");
                    boolean stable = info.has("stable") ? Nodes.flag(info, "stable") : version != null && !version.contains("-");
                    if (version != null && stable) return version;
                }
            }
            case FORGE -> {
                try {
                    JsonNode promos = Downloader.json(FORGE_PROMOTIONS).path("promos");
                    String version = Nodes.text(promos, minecraftVersion + "-recommended");
                    if (version == null) version = Nodes.text(promos, minecraftVersion + "-latest");
                    if (version != null) return forgeVersion(minecraftVersion, version);
                } catch (IOException ignored) {
                }
            }
            case NEOFORGE -> {
                for (String version : list(loader, minecraftVersion)) {
                    if (!version.contains("beta") && !version.contains("alpha")) return version;
                }
            }
            case VANILLA -> {
                return null;
            }
        }
        List<String> versions = list(loader, minecraftVersion);
        if (versions.isEmpty()) throw new GameInstallException("No " + loader + " version for Minecraft " + minecraftVersion);
        return versions.getFirst();
    }

    /**
     * Completes a Forge version to its Maven name. Old Forge versions carry a branch suffix, for example
     * {@code 1.7.10-10.13.4.1614-1.7.10}, so {@code 10.13.4.1614} alone wouldn't be found.
     *
     * @param minecraftVersion the Minecraft version
     * @param version          the Forge version with or without the Minecraft version
     * @return the version as listed in the Forge Maven repository, or the given one if the list can't be loaded
     */
    static String forgeVersion(String minecraftVersion, String version) {
        String full = version.startsWith(minecraftVersion + "-") ? version : minecraftVersion + "-" + version;
        try {
            List<String> versions = list(ModLoader.FORGE, minecraftVersion);
            if (versions.contains(full)) return full;
            for (String candidate : versions) {
                if (candidate.startsWith(full + "-")) return candidate;
            }
        } catch (IOException ignored) {
        }
        return full;
    }

    /**
     * Filters the Mojang manifest using a loader's published game versions or Maven metadata.
     *
     * @param loader the selected mod loader
     * @param versions Minecraft versions in manifest order
     * @return supported Minecraft versions in manifest order
     * @throws IOException if loader metadata cannot be loaded
     */
    static List<GameVersion> games(ModLoader loader, List<GameVersion> versions) throws IOException {
        return switch (loader) {
            case VANILLA -> versions;
            case FABRIC, QUILT -> {
                JsonNode response = Downloader.json(FabricInstaller.meta(loader) + "/versions/game");
                if (!response.isArray()) throw new IOException("Invalid game version list for " + loader);
                Set<String> ids = new HashSet<>();
                for (JsonNode entry : response) {
                    String id = Nodes.text(entry, "version");
                    if (id != null) ids.add(id);
                }
                yield versions.stream().filter(version -> ids.contains(version.id())).toList();
            }
            case FORGE -> {
                Set<String> ids = new HashSet<>();
                String metadata = Downloader.text(ForgeInstaller.FORGE_MAVEN + "net/minecraftforge/forge/maven-metadata.xml");
                Matcher matcher = MAVEN_VERSION.matcher(metadata);
                while (matcher.find()) ids.add(matcher.group(1));
                yield versions.stream().filter(version -> ids.stream().anyMatch(id -> id.startsWith(version.id() + "-"))).toList();
            }
            case NEOFORGE -> {
                List<JsonNode> modern = Nodes.array(Downloader.json(NEOFORGE_VERSIONS + "neoforge"), "versions");
                List<JsonNode> legacy = Nodes.array(Downloader.json(NEOFORGE_VERSIONS + "forge"), "versions");
                yield versions.stream().filter(version -> {
                    String id = version.id();
                    if (id.equals("1.20.1")) {
                        return legacy.stream().anyMatch(entry -> entry.isString() && entry.stringValue().startsWith("1.20.1-"));
                    }
                    if (!id.matches("\\d+\\.\\d+(?:\\.\\d+)?")) return false;
                    String prefix = neoForgePrefix(id);
                    return modern.stream().anyMatch(entry -> entry.isString() && entry.stringValue().startsWith(prefix));
                }).toList();
            }
        };
    }

    /**
     * @param loader           {@link ModLoader#FABRIC} or {@link ModLoader#QUILT}
     * @param minecraftVersion the Minecraft version
     * @return the loader entries of the meta server
     * @throws IOException if it can't be reached
     */
    private static List<JsonNode> fabricEntries(ModLoader loader, String minecraftVersion) throws IOException {
        JsonNode response = Downloader.json(FabricInstaller.meta(loader) + "/versions/loader/" + FabricInstaller.encode(minecraftVersion));
        List<JsonNode> entries = new ArrayList<>();
        if (response.isArray()) for (JsonNode entry : response) entries.add(entry);
        return entries;
    }

    /**
     * NeoForge numbers its versions after the Minecraft version without the leading {@code 1.}: Minecraft 1.21.1 is
     * NeoForge 21.1.x and Minecraft 1.21 is 21.0.x. Since the year based Minecraft versions all three parts are kept.
     *
     * @param minecraftVersion the Minecraft version
     * @return the prefix of the matching NeoForge versions
     */
    static String neoForgePrefix(String minecraftVersion) {
        String[] parts = minecraftVersion.split("\\.");
        if (minecraftVersion.startsWith("1.")) {
            return (parts.length > 1 ? parts[1] : "0") + "." + (parts.length > 2 ? parts[2] : "0") + ".";
        }
        return parts[0] + "." + (parts.length > 1 ? parts[1] : "0") + "." + (parts.length > 2 ? parts[2] : "0") + ".";
    }

    /**
     * @param versions loader versions
     * @return them sorted, newest first
     */
    private static List<String> newestFirst(List<String> versions) {
        List<String> sorted = new ArrayList<>(versions);
        sorted.sort(Comparator.comparing((String version) -> version, LoaderVersions::compare).reversed());
        return sorted;
    }

    /**
     * Compares versions part by part, numbers numerically.
     *
     * @param a a version
     * @param b another version
     * @return a negative number if {@code a} is older
     */
    public static int compare(String a, String b) {
        String[] left = a.split("[.\\-+_]");
        String[] right = b.split("[.\\-+_]");
        for (int i = 0; i < Math.max(left.length, right.length); i++) {
            String l = i < left.length ? left[i] : "";
            String r = i < right.length ? right[i] : "";
            boolean lNumber = l.matches("\\d+");
            boolean rNumber = r.matches("\\d+");
            int result;
            if (l.isEmpty()) result = rNumber ? -1 : 1;
            else if (r.isEmpty()) result = lNumber ? 1 : -1;
            else if (lNumber && rNumber) result = new java.math.BigInteger(l).compareTo(new java.math.BigInteger(r));
            else if (lNumber != rNumber) result = lNumber ? 1 : -1;
            else result = l.compareTo(r);
            if (result != 0) return result;
        }
        return 0;
    }
}

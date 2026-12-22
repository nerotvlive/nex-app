package com.zyneonstudios.apex.nexapp.minecraft;

import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * An installed version together with the versions it inherits from, for example a Fabric version and the vanilla
 * version below it. Values of the child override those of its parents, libraries and arguments are combined.
 */
final class ResolvedVersion {

    /** The id of the version. */
    private final String id;
    /** The ids of the chain, the version first. */
    private final List<String> ids;
    /** The version files of the chain, the version first. */
    private final List<JsonNode> chain;

    /**
     * @param id    the id of the version
     * @param ids   the ids of the chain
     * @param chain the version files of the chain
     */
    private ResolvedVersion(String id, List<String> ids, List<JsonNode> chain) {
        this.id = id;
        this.ids = List.copyOf(ids);
        this.chain = List.copyOf(chain);
    }

    /**
     * Reads a version and its parents from the version directory.
     *
     * @param paths the shared Minecraft directory
     * @param id    the version id
     * @return the version
     * @throws IOException if a version file is missing, invalid or the inheritance loops
     */
    static ResolvedVersion load(MinecraftPaths paths, String id) throws IOException {
        List<String> ids = new ArrayList<>();
        List<JsonNode> chain = new ArrayList<>();
        String current = id;
        while (current != null) {
            if (ids.contains(current)) throw new GameInstallException("Version " + id + " inherits from itself");
            Path file = paths.versionJson(current);
            if (!Files.isRegularFile(file)) throw new GameInstallException("Version " + current + " is not installed");
            JsonNode node = Nodes.read(file);
            ids.add(current);
            chain.add(node);
            current = Nodes.text(node, "inheritsFrom");
        }
        return new ResolvedVersion(id, ids, chain);
    }

    /**
     * @return the id of the version itself
     */
    String id() {
        return id;
    }

    /**
     * @return the id of the version at the bottom of the chain, normally the vanilla version
     */
    String rootId() {
        return ids.getLast();
    }

    /**
     * @return the id of the version whose client jar is used
     */
    String jarId() {
        String jar = first("jar");
        return jar != null ? jar : rootId();
    }

    /**
     * @param versionId an id in the chain
     * @return its version file or {@code null}
     */
    JsonNode node(String versionId) {
        int index = ids.indexOf(versionId);
        return index < 0 ? null : chain.get(index);
    }

    /**
     * @param key a property
     * @return its first text value along the chain, {@code null} if none
     */
    private String first(String key) {
        for (JsonNode node : chain) {
            String value = Nodes.text(node, key);
            if (value != null) return value;
        }
        return null;
    }

    /**
     * @param key a property
     * @return its first object value along the chain, {@code null} if none
     */
    private JsonNode firstObject(String key) {
        for (JsonNode node : chain) {
            JsonNode value = node.get(key);
            if (value != null && value.isObject()) return value;
        }
        return null;
    }

    /**
     * @return the main class
     */
    String mainClass() {
        return first("mainClass");
    }

    /**
     * @return the version type, {@code release} if none is given
     */
    String type() {
        String type = first("type");
        return type == null ? "release" : type;
    }

    /**
     * @return the Java major version the game needs, 8 for old versions that don't say
     */
    int javaMajor() {
        JsonNode java = firstObject("javaVersion");
        return (int) Nodes.number(java, "majorVersion", 8);
    }

    /**
     * @return the reference to the asset index or {@code null}
     */
    JsonNode assetIndex() {
        return firstObject("assetIndex");
    }

    /**
     * @return the id of the asset index
     */
    String assetsId() {
        String id = Nodes.text(assetIndex(), "id");
        if (id == null) id = first("assets");
        return id == null ? "legacy" : id;
    }

    /**
     * @return the client logging configuration or {@code null}
     */
    JsonNode logging() {
        JsonNode logging = firstObject("logging");
        JsonNode client = logging == null ? null : logging.get("client");
        return client != null && client.isObject() ? client : null;
    }

    /**
     * @return the game arguments of old versions as one text, {@code null} for new versions
     */
    String minecraftArguments() {
        return first("minecraftArguments");
    }

    /**
     * @param kind {@code game} or {@code jvm}
     * @return the arguments of all versions in the chain, parents first
     */
    List<JsonNode> arguments(String kind) {
        List<JsonNode> arguments = new ArrayList<>();
        for (JsonNode node : chain.reversed()) arguments.addAll(Nodes.array(node.path("arguments"), kind));
        return arguments;
    }

    /**
     * @return {@code true} if the vanilla version brings its own JVM arguments (1.13 and newer)
     */
    boolean hasJvmArguments() {
        return chain.getLast().path("arguments").path("jvm").isArray();
    }

    /**
     * @param feature a launcher feature
     * @return {@code true} if a game argument depends on the feature
     */
    boolean usesFeature(String feature) {
        for (JsonNode argument : arguments("game")) {
            for (JsonNode rule : Nodes.array(argument, "rules")) {
                if (rule.path("features").has(feature)) return true;
            }
        }
        return false;
    }

    /**
     * Collects the library entries that apply to this system. Entries of the child come first and replace entries of
     * its parents with the same group, artifact and classifier. Inside one version file every entry is kept, because
     * versions like 1.16.5 list the same artifact once for the class path and once for its natives.
     *
     * @return the library entries
     */
    List<JsonNode> libraryEntries() {
        List<JsonNode> libraries = new ArrayList<>();
        Set<String> overridden = new HashSet<>();
        for (JsonNode node : chain) {
            Set<String> keys = new HashSet<>();
            for (JsonNode library : Nodes.array(node, "libraries")) {
                if (!Rules.allowed(library.get("rules"), Map.of())) continue;
                if (library.has("clientreq") && !Nodes.flag(library, "clientreq")) continue;
                String name = Nodes.text(library, "name");
                if (name == null) continue;
                try {
                    String key = MavenArtifact.parse(name).key() + (library.has("natives") ? "#natives" : "");
                    if (overridden.contains(key)) continue;
                    keys.add(key);
                    libraries.add(library);
                } catch (IllegalArgumentException ignored) {
                }
            }
            overridden.addAll(keys);
        }
        return List.copyOf(libraries);
    }

    /**
     * @param paths the shared Minecraft directory
     * @return every library file of this version for this system
     */
    List<Library> libraries(MinecraftPaths paths) {
        List<Library> files = new ArrayList<>();
        for (JsonNode entry : libraryEntries()) files.addAll(Library.of(paths, entry));
        return files;
    }

    /**
     * Old versions only ship x64 natives, which don't load in an ARM Java. Windows and macOS on ARM can still run
     * them with an emulated x64 Java.
     *
     * @return {@code true} if the game needs an x64 Java on this system
     */
    boolean needsX64Java() {
        if (!Platform.canEmulateX64()) return false;
        for (JsonNode entry : libraryEntries()) {
            String name = Nodes.text(entry, "name");
            if (name != null && name.startsWith("org.lwjgl") && name.contains("arm64")) return false;
        }
        return true;
    }
}

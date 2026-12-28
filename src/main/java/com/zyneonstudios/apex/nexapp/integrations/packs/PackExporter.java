package com.zyneonstudios.apex.nexapp.integrations.packs;

import com.zyneonstudios.apex.nexapp.integrations.content.ContentCache;
import com.zyneonstudios.apex.nexapp.integrations.content.ContentPlatforms;
import com.zyneonstudios.apex.nexapp.integrations.content.ContentPreferences;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.local.ZyndexResourceJson;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Writes an instance as a modpack file: a Modrinth {@code .mrpack}, a CurseForge {@code .zip} or a NEX
 * {@code .nexpack}. Files a platform knows are only referenced, everything else goes into {@code overrides/}.
 * <p>
 * A {@code .nexpack} is a zip with {@value #NEXPACK_INDEX}: the instance values, the link of a modpack instance and
 * the referenced files, each with {@code path}, {@code source}, {@code projectId}, {@code versionId}, {@code sha1},
 * {@code size} and for Modrinth the download {@code url}.
 */
public final class PackExporter {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("PackExporter");

    /** The index of a {@code .nexpack}. */
    public static final String NEXPACK_INDEX = "nexpack.json";

    /** The format version of {@value #NEXPACK_INDEX}. */
    public static final int NEXPACK_FORMAT = 1;

    /** The folders whose files a platform may know. */
    private static final List<String> CONTENT_FOLDERS = List.of("mods", "resourcepacks", "shaderpacks");

    /** What is taken from the game directory, besides the content folders. */
    private static final List<String> EXTRA_ENTRIES = List.of("config", "defaultconfigs", "kubejs", "scripts",
            "options.txt", "servers.dat");

    /** The description file of an instance, taken into a {@code .nexpack} by default. */
    private static final String ABOUT_FILE = "nexAbout.md";

    /**
     * The pictures of an instance ({@link LocalInstances#styleFolder}), taken into a {@code .nexpack} by default under
     * this name, which an import moves back into the hidden folder.
     */
    private static final String STYLE_FOLDER = LocalInstances.LEGACY_STYLE_FOLDER;

    /**
     * The file types that are compressed already (region files, archives, pictures, sounds). They go into the pack
     * without compressing them again: that costs most of the time of an export and saves almost nothing.
     */
    private static final Set<String> COMPRESSED = Set.of("mca", "mcr", "mcc", "zip", "jar", "gz", "xz", "7z", "png",
            "jpg", "jpeg", "webp", "ogg", "mp3");

    /** What is never exported: the files of the app, of the launcher and of the game that are made again. */
    private static final Set<String> NEVER = Set.of("nexInstance.json", "nexSettings.json", "nexLinked", ".nex", "logs",
            "crash-reports", "natives", "versions", "libraries", "assets", ".fabric", ".quilt", ".mixin.out", "debug",
            "usercache.json", "usernamecache.json", "command_history.txt");

    /**
     * An entry of the game directory as the export dialog lists it.
     *
     * @param name     the file or folder name
     * @param folder   {@code true} for a folder
     * @param size     the size in bytes, of all files for a folder
     * @param selected {@code true} if it is exported by default
     */
    public record Entry(String name, boolean folder, long size, boolean selected) {
    }

    /**
     * @param directory the game directory
     * @param format    the format
     * @return the entries of the game directory that can be exported, the default ones selected
     * @throws IOException if the folder can't be read
     */
    public static List<Entry> entries(Path directory, Format format) throws IOException {
        return entries(directory, format, null);
    }

    /**
     * Lists a folder for the export dialog.
     *
     * @param directory the game directory
     * @param format    the format
     * @param path      a folder in the game directory with {@code /}, {@code null} or empty for the game directory
     * @return the entries of the folder that can be exported; in the game directory the default ones are selected,
     * inside a folder all of them
     * @throws IOException if the folder can't be read
     * @throws IllegalArgumentException if the path leaves the game directory or names something that is never exported
     */
    public static List<Entry> entries(Path directory, Format format, String path) throws IOException {
        boolean top = path == null || path.isEmpty();
        Set<String> defaults = new java.util.HashSet<>(defaultRoots(format));
        Path style = LocalInstances.styleFolder(directory);
        Path folder = top ? directory : source(directory, checked(path));
        List<Entry> entries = new ArrayList<>();
        if (Files.isDirectory(folder)) {
            try (Stream<Path> children = Files.list(folder)) {
                for (Path child : children.toList()) {
                    String name = child.getFileName().toString();
                    if (top && (NEVER.contains(name) || name.equals(STYLE_FOLDER) || name.endsWith(".log"))) continue;
                    if (!top && name.endsWith(".disabled")) continue;
                    boolean isFolder = Files.isDirectory(child);
                    entries.add(new Entry(name, isFolder, size(child), !top || defaults.contains(name)));
                }
            }
        }
        if (top && Files.isDirectory(style)) {
            entries.add(new Entry(STYLE_FOLDER, true, size(style), defaults.contains(STYLE_FOLDER)));
        }
        entries.sort(java.util.Comparator.comparing((Entry entry) -> !entry.folder()).thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
        return entries;
    }

    /**
     * @param file a file or folder
     * @return its size in bytes, of all files that are exported for a folder
     * @throws IOException if it can't be read
     */
    private static long size(Path file) throws IOException {
        if (!Files.isDirectory(file)) return Files.size(file);
        try (Stream<Path> files = Files.walk(file)) {
            return files.filter(Files::isRegularFile).filter(entry -> !entry.getFileName().toString().endsWith(".disabled"))
                    .mapToLong(entry -> entry.toFile().length()).sum();
        }
    }

    /**
     * @param path a path in the game directory with {@code /}
     * @return the path if it stays in the game directory and is no file of the app, the launcher or the game
     * @throws IllegalArgumentException otherwise
     */
    static String checked(String path) {
        String[] parts = path.split("/", -1);
        for (String part : parts) {
            if (part.isEmpty() || part.equals(".") || part.equals("..") || part.contains("\\") || part.contains(":")) {
                throw new IllegalArgumentException("Invalid path " + path);
            }
        }
        if (NEVER.contains(parts[0])) throw new IllegalArgumentException("Never exported: " + parts[0]);
        return path;
    }

    /**
     * @param format the format
     * @return the entries exported when the user chose none
     */
    private static List<String> defaultRoots(Format format) {
        List<String> roots = new ArrayList<>(CONTENT_FOLDERS);
        roots.addAll(EXTRA_ENTRIES);
        if (format == Format.NEXPACK) {
            roots.add(ABOUT_FILE);
            roots.add(STYLE_FOLDER);
        }
        return roots;
    }

    /** The modpack formats. */
    public enum Format {

        /** A Modrinth {@code .mrpack}. */
        MRPACK(".mrpack"),

        /** A CurseForge {@code .zip} with {@code manifest.json}. */
        CURSEFORGE(".zip"),

        /** A NEX {@code .nexpack}. */
        NEXPACK(".nexpack");

        /** The file extension with the dot. */
        private final String extension;

        /**
         * @param extension the file extension with the dot
         */
        Format(String extension) {
            this.extension = extension;
        }

        /**
         * @return the file extension with the dot
         */
        public String extension() {
            return extension;
        }

        /**
         * @param name a format name like {@code mrpack}, {@code curseforge} or {@code nexpack}
         * @return the format, {@code null} if it is unknown
         */
        public static Format of(String name) {
            if (name == null) return null;
            for (Format format : values()) {
                if (format.name().equalsIgnoreCase(name)) return format;
            }
            return null;
        }
    }

    /**
     * What was written.
     *
     * @param file       the pack file
     * @param referenced how many files are only referenced
     * @param included   how many files are inside the pack
     */
    public record Result(Path file, int referenced, int included) {
    }

    /**
     * A file a platform knows.
     *
     * @param source    the platform
     * @param projectId the project
     * @param versionId the version (Modrinth) or file (CurseForge)
     * @param url       the download address, {@code null} for CurseForge
     * @param sha1      the SHA-1
     * @param sha512    the SHA-512, {@code null} for CurseForge
     * @param size      the size in bytes
     */
    private record Known(String source, String projectId, String versionId, String url, String sha1, String sha512, long size) {
    }

    /** The cache with the hashes of the files. */
    private final ContentCache cache;

    /**
     * @param cache the cache with the hashes of the files
     */
    public PackExporter(ContentCache cache) {
        this.cache = cache;
    }

    /**
     * Writes the pack.
     *
     * @param instance      the instance
     * @param loaderVersion the version of the mod loader, {@code null} for Vanilla
     * @param format        the format
     * @param target        the file to write
     * @return what was written
     * @throws IOException if a file can't be read or written
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public Result export(LocalInstance instance, String loaderVersion, Format format, Path target) throws IOException, InterruptedException {
        return export(instance, loaderVersion, format, target, null);
    }

    /**
     * Writes the pack with the chosen entries of the game directory.
     *
     * @param instance      the instance
     * @param loaderVersion the version of the mod loader, {@code null} for Vanilla
     * @param format        the format
     * @param target        the file to write
     * @param include       the files and folders to take, paths with {@code /}, {@code null} for the default ones
     * @return what was written
     * @throws IOException if a file can't be read or written
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public Result export(LocalInstance instance, String loaderVersion, Format format, Path target, List<String> include)
            throws IOException, InterruptedException {
        Path directory = instance.directory();
        List<String> roots = new ArrayList<>();
        for (String name : include == null ? defaultRoots(format) : include) {
            try {
                roots.add(checked(name));
            } catch (IllegalArgumentException e) {
                LOGGER.debug("Not exported: " + e.getMessage());
            }
        }
        List<String> paths = collect(directory, roots);
        Map<String, String> hashes = new LinkedHashMap<>();
        for (String path : paths) {
            if (isContent(path)) hashes.put(path, cache.hashes(directory.resolve(path)).sha1());
        }
        Map<String, Known> modrinth = format == Format.CURSEFORGE ? Map.of() : modrinth(hashes);
        Map<String, Known> curseforge = format == Format.MRPACK ? Map.of() : curseforge(directory, hashes);
        ContentPreferences preferences = new ContentPreferences(directory);
        Map<String, Known> referenced = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : hashes.entrySet()) {
            Known chosen = choose(entry.getValue(), modrinth.get(entry.getValue()), curseforge.get(entry.getValue()), preferences);
            if (chosen != null) referenced.put(entry.getKey(), chosen);
        }
        ObjectNode index = switch (format) {
            case MRPACK -> mrpackIndex(instance, loaderVersion, referenced);
            case CURSEFORGE -> curseforgeManifest(instance, loaderVersion, referenced);
            case NEXPACK -> nexpackIndex(instance, loaderVersion, referenced);
        };
        String indexName = switch (format) {
            case MRPACK -> "modrinth.index.json";
            case CURSEFORGE -> "manifest.json";
            case NEXPACK -> NEXPACK_INDEX;
        };
        Path temp = target.resolveSibling(target.getFileName() + ".tmp");
        int included = 0;
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(temp))) {
            zip.putNextEntry(new ZipEntry(indexName));
            zip.write(Json.mapper().writerWithDefaultPrettyPrinter().writeValueAsString(index).getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            for (String path : paths) {
                if (referenced.containsKey(path)) continue;
                zip.setLevel(compressed(path) ? Deflater.NO_COMPRESSION : Deflater.DEFAULT_COMPRESSION);
                zip.putNextEntry(new ZipEntry("overrides/" + path));
                copy(source(directory, path), zip);
                zip.closeEntry();
                included++;
            }
        } catch (IOException e) {
            Files.deleteIfExists(temp);
            throw e;
        }
        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        LOGGER.info("Exported " + instance.id() + " as " + format + " with " + referenced.size() + " referenced and " + included + " included files");
        return new Result(target, referenced.size(), included);
    }

    /**
     * @param directory the game directory
     * @param roots     the files and folders to take, with {@code /}
     * @return the paths of the files to export, with {@code /}
     * @throws IOException if a folder can't be read
     */
    private static List<String> collect(Path directory, List<String> roots) throws IOException {
        Set<String> paths = new java.util.TreeSet<>();
        for (String root : roots) {
            Path start = source(directory, root);
            if (Files.isRegularFile(start)) {
                if (!root.endsWith(".disabled")) paths.add(root);
                continue;
            }
            if (!Files.isDirectory(start)) continue;
            try (Stream<Path> files = Files.walk(start)) {
                files.filter(Files::isRegularFile).forEach(file -> {
                    String path = root + "/" + start.relativize(file).toString().replace('\\', '/');
                    if (!path.endsWith(".disabled")) paths.add(path);
                });
            }
        }
        return new ArrayList<>(paths);
    }

    /**
     * @param directory the game directory
     * @param path      a path in the pack, without {@code overrides/}
     * @return the file it is read from, pictures come from {@link LocalInstances#styleFolder}
     */
    private static Path source(Path directory, String path) {
        String prefix = STYLE_FOLDER + "/";
        if (path.equals(STYLE_FOLDER)) return LocalInstances.styleFolder(directory);
        if (path.startsWith(prefix)) return LocalInstances.styleFolder(directory).resolve(path.substring(prefix.length()));
        return directory.resolve(path);
    }

    /**
     * @param path a path in the game directory
     * @return {@code true} for a file directly in a content folder that a platform may know
     */
    private static boolean isContent(String path) {
        int slash = path.indexOf('/');
        if (slash <= 0 || path.indexOf('/', slash + 1) >= 0) return false;
        String lower = path.toLowerCase(Locale.ROOT);
        return CONTENT_FOLDERS.contains(path.substring(0, slash)) && (lower.endsWith(".jar") || lower.endsWith(".zip"));
    }

    /**
     * @param sha1       the SHA-1 of the file
     * @param modrinth   what Modrinth knows, {@code null} if nothing
     * @param curseforge what CurseForge knows, {@code null} if nothing
     * @param preferences the platforms the user chose
     * @return the reference to write, {@code null} if the file goes into the pack
     */
    private static Known choose(String sha1, Known modrinth, Known curseforge, ContentPreferences preferences) {
        if (modrinth == null) return curseforge;
        if (curseforge == null) return modrinth;
        return ContentPlatforms.CURSEFORGE.equals(preferences.source(sha1)) ? curseforge : modrinth;
    }

    /**
     * @param hashes the SHA-1 by path
     * @return what Modrinth knows, by SHA-1; empty if it can't be reached
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private static Map<String, Known> modrinth(Map<String, String> hashes) throws InterruptedException {
        Map<String, Known> known = new HashMap<>();
        if (hashes.isEmpty()) return known;
        try {
            ObjectNode versions = ContentPlatforms.modrinth().versionsByHashes(Set.copyOf(hashes.values()));
            for (Map.Entry<String, JsonNode> entry : versions.properties()) {
                JsonNode version = entry.getValue();
                for (JsonNode file : version.path("files")) {
                    String sha1 = file.path("hashes").path("sha1").asString("");
                    String url = file.path("url").asString("");
                    if (!sha1.equalsIgnoreCase(entry.getKey()) || !PackInstaller.allowedHost(url)) continue;
                    known.put(entry.getKey().toLowerCase(Locale.ROOT), new Known(ContentPlatforms.MODRINTH,
                            version.path("project_id").asString(""), version.path("id").asString(""), url, sha1.toLowerCase(Locale.ROOT),
                            file.path("hashes").path("sha512").asString(""), file.path("size").asLong(-1)));
                }
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Modrinth couldn't be asked for the files of the pack: " + e.getMessage());
        }
        return lowerKeys(known, hashes);
    }

    /**
     * @param directory the game directory
     * @param hashes    the SHA-1 by path
     * @return what CurseForge knows, by SHA-1; empty if it can't be reached
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private Map<String, Known> curseforge(Path directory, Map<String, String> hashes) throws InterruptedException {
        Map<String, Known> known = new HashMap<>();
        if (hashes.isEmpty()) return known;
        try {
            Map<Long, String> byFingerprint = new HashMap<>();
            Map<String, Long> sizes = new HashMap<>();
            for (Map.Entry<String, String> entry : hashes.entrySet()) {
                Path file = directory.resolve(entry.getKey());
                byFingerprint.put(cache.murmur(file), entry.getValue());
                sizes.put(entry.getValue(), Files.size(file));
            }
            for (JsonNode match : ContentPlatforms.curseforge().fingerprints(byFingerprint.keySet())) {
                JsonNode file = match.path("file");
                String sha1 = byFingerprint.get(file.path("fileFingerprint").asLong());
                if (sha1 == null) continue;
                known.put(sha1.toLowerCase(Locale.ROOT), new Known(ContentPlatforms.CURSEFORGE, String.valueOf(match.path("id").asLong()),
                        String.valueOf(file.path("id").asLong()), null, sha1.toLowerCase(Locale.ROOT), null, sizes.getOrDefault(sha1, -1L)));
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("CurseForge couldn't be asked for the files of the pack: " + e.getMessage());
        }
        return lowerKeys(known, hashes);
    }

    /**
     * @param known  the matches by lowercase SHA-1
     * @param hashes the SHA-1 by path as the cache gives it
     * @return the matches by the SHA-1 as the cache gives it
     */
    private static Map<String, Known> lowerKeys(Map<String, Known> known, Map<String, String> hashes) {
        Map<String, Known> result = new HashMap<>();
        for (String sha1 : hashes.values()) {
            Known match = known.get(sha1.toLowerCase(Locale.ROOT));
            if (match != null) result.put(sha1, match);
        }
        return result;
    }

    /**
     * @param instance      the instance
     * @param loaderVersion the version of the mod loader
     * @param referenced    the referenced files by path
     * @return {@code modrinth.index.json}
     */
    private static ObjectNode mrpackIndex(LocalInstance instance, String loaderVersion, Map<String, Known> referenced) {
        ObjectNode index = Json.object();
        index.put("formatVersion", 1);
        index.put("game", "minecraft");
        index.put("versionId", nonBlank(instance.version(), "1.0"));
        index.put("name", instance.name());
        String summary = instance.resource().summary();
        if (summary != null && !summary.isBlank()) index.put("summary", summary);
        ArrayNode files = index.putArray("files");
        for (Map.Entry<String, Known> entry : referenced.entrySet()) {
            Known file = entry.getValue();
            ObjectNode node = files.addObject();
            node.put("path", entry.getKey());
            ObjectNode hashes = node.putObject("hashes");
            hashes.put("sha1", file.sha1());
            if (file.sha512() != null && !file.sha512().isBlank()) hashes.put("sha512", file.sha512());
            node.putArray("downloads").add(file.url());
            node.put("fileSize", file.size());
        }
        ObjectNode dependencies = index.putObject("dependencies");
        dependencies.put("minecraft", instance.minecraftVersion());
        String key = switch (instance.loader()) {
            case FABRIC -> "fabric-loader";
            case QUILT -> "quilt-loader";
            case FORGE -> "forge";
            case NEOFORGE -> "neoforge";
            case VANILLA -> null;
        };
        if (key != null && loaderVersion != null) dependencies.put(key, loaderVersion);
        return index;
    }

    /**
     * @param instance      the instance
     * @param loaderVersion the version of the mod loader
     * @param referenced    the referenced files by path
     * @return {@code manifest.json}
     */
    private static ObjectNode curseforgeManifest(LocalInstance instance, String loaderVersion, Map<String, Known> referenced) {
        ObjectNode manifest = Json.object();
        ObjectNode minecraft = manifest.putObject("minecraft");
        minecraft.put("version", instance.minecraftVersion());
        ArrayNode loaders = minecraft.putArray("modLoaders");
        if (instance.loader() != ModLoader.VANILLA && loaderVersion != null) {
            ObjectNode loader = loaders.addObject();
            loader.put("id", instance.loader().name().toLowerCase(Locale.ROOT) + "-" + loaderVersion);
            loader.put("primary", true);
        }
        manifest.put("manifestType", "minecraftModpack");
        manifest.put("manifestVersion", 1);
        manifest.put("name", instance.name());
        manifest.put("version", nonBlank(instance.version(), "1.0"));
        String owner = instance.resource().owner();
        manifest.put("author", owner == null ? "" : owner);
        ArrayNode files = manifest.putArray("files");
        for (Known file : referenced.values()) {
            ObjectNode node = files.addObject();
            node.put("projectID", Long.parseLong(file.projectId()));
            node.put("fileID", Long.parseLong(file.versionId()));
            node.put("required", true);
        }
        manifest.put("overrides", "overrides");
        return manifest;
    }

    /**
     * @param instance      the instance
     * @param loaderVersion the version of the mod loader
     * @param referenced    the referenced files by path
     * @return {@value #NEXPACK_INDEX}
     */
    private static ObjectNode nexpackIndex(LocalInstance instance, String loaderVersion, Map<String, Known> referenced) {
        ObjectNode index = Json.object();
        index.put("format", NEXPACK_FORMAT);
        index.put("name", instance.name());
        index.put("version", nonBlank(instance.version(), "1.0"));
        String summary = instance.resource().summary();
        if (summary != null) index.put("summary", summary);
        String owner = instance.resource().owner();
        if (owner != null) index.put("owner", owner);
        index.put("minecraft", instance.minecraftVersion());
        index.put("loader", instance.loader().name());
        if (loaderVersion != null) index.put("loaderVersion", loaderVersion);
        index.set("metadata", metadata(instance));
        PackLink link = PackLink.read(instance.directory());
        if (link != null) {
            ObjectNode node = index.putObject("link");
            node.put("source", link.source());
            node.put("projectId", link.projectId());
            node.put("versionId", link.versionId());
            node.put("versionNumber", link.versionNumber());
            node.put("title", link.title());
            if (link.url() != null) node.put("url", link.url());
            if (link.iconUrl() != null) node.put("iconUrl", link.iconUrl());
        }
        ArrayNode files = index.putArray("files");
        for (Map.Entry<String, Known> entry : referenced.entrySet()) {
            Known file = entry.getValue();
            ObjectNode node = files.addObject();
            node.put("path", entry.getKey());
            node.put("source", file.source());
            node.put("projectId", file.projectId());
            node.put("versionId", file.versionId());
            node.put("sha1", file.sha1());
            node.put("size", file.size());
            if (file.url() != null) node.put("url", file.url());
        }
        return index;
    }

    /**
     * @param instance the instance
     * @return its metadata as {@code instances.update} takes it: summary, description, contributors, tags,
     * environment and picture addresses
     */
    private static ObjectNode metadata(LocalInstance instance) {
        ObjectNode resource = ZyndexResourceJson.write(instance.resource());
        ObjectNode metadata = Json.object();
        for (String field : List.of("summary", "description", "contributors", "additionalTags", "environment")) {
            JsonNode value = resource.get(field);
            if (value != null && !value.isNull()) metadata.set(field, value);
        }
        JsonNode style = resource.get("style");
        if (style instanceof ObjectNode) metadata.set("style", style);
        return metadata;
    }

    /**
     * @param path a path in the pack, with {@code /}
     * @return {@code true} if the file is compressed already, see {@link #COMPRESSED}
     */
    static boolean compressed(String path) {
        int dot = path.lastIndexOf('.');
        return dot > path.lastIndexOf('/') && COMPRESSED.contains(path.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    /**
     * @param file   the file to copy
     * @param output the stream to copy it to
     * @throws IOException if it can't be read
     */
    private static void copy(Path file, OutputStream output) throws IOException {
        Files.copy(file, output);
    }

    /**
     * @param value    a value
     * @param fallback the value if it is blank
     * @return the value or the fallback
     */
    private static String nonBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}

package com.zyneonstudios.apex.nexapp.integrations.content;

import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * What a file says about itself: the metadata of Fabric, Quilt, Forge, NeoForge and old Forge mods
 * ({@code fabric.mod.json}, {@code quilt.mod.json}, {@code META-INF/mods.toml}, {@code META-INF/neoforge.mods.toml},
 * {@code mcmod.info}) or of resource packs ({@code pack.mcmeta}, {@code pack.png}).
 *
 * @param name        the name, {@code null} if the file doesn't tell
 * @param version     the version, {@code null} if the file doesn't tell
 * @param authors     the authors, maybe empty
 * @param description the description, {@code null} if the file doesn't tell
 * @param icon        the icon as PNG, {@code null} without one
 */
public record LocalMetadata(String name, String version, List<String> authors, String description, byte[] icon) {

    /** The largest icon that is kept. */
    private static final int MAX_ICON = 512 * 1024;

    /** The largest metadata file that is read. */
    private static final int MAX_TEXT = 256 * 1024;

    /** Metadata without anything. */
    public static final LocalMetadata EMPTY = new LocalMetadata(null, null, List.of(), null, null);

    /**
     * Reads the metadata of a file or folder. Never throws: broken files give {@link #EMPTY}.
     *
     * @param file a jar or zip file or a resource pack folder
     * @return the metadata
     */
    public static LocalMetadata read(Path file) {
        try {
            if (Files.isDirectory(file)) {
                return folder(file);
            }
            try (ZipFile zip = new ZipFile(file.toFile())) {
                return archive(zip);
            }
        } catch (IOException | RuntimeException e) {
            return EMPTY;
        }
    }

    /**
     * @param folder a resource or shader pack folder
     * @return its metadata
     * @throws IOException if a file can't be read
     */
    private static LocalMetadata folder(Path folder) throws IOException {
        Path meta = folder.resolve("pack.mcmeta");
        String description = null;
        if (Files.isRegularFile(meta) && Files.size(meta) <= MAX_TEXT) {
            description = packDescription(Json.mapper().readTree(Files.readString(meta)));
        }
        Path png = folder.resolve("pack.png");
        byte[] icon = null;
        if (Files.isRegularFile(png) && Files.size(png) <= MAX_ICON) {
            icon = Files.readAllBytes(png);
        }
        return new LocalMetadata(null, null, List.of(), description, icon);
    }

    /**
     * @param zip a jar or zip file
     * @return its metadata
     * @throws IOException if an entry can't be read
     */
    private static LocalMetadata archive(ZipFile zip) throws IOException {
        String fabric = text(zip, "fabric.mod.json");
        if (fabric != null) {
            return fabric(zip, Json.mapper().readTree(fabric));
        }
        String quilt = text(zip, "quilt.mod.json");
        if (quilt != null) {
            return quilt(zip, Json.mapper().readTree(quilt).path("quilt_loader").path("metadata"), Json.mapper().readTree(quilt));
        }
        String toml = text(zip, "META-INF/neoforge.mods.toml");
        if (toml == null) {
            toml = text(zip, "META-INF/mods.toml");
        }
        if (toml != null) {
            return forge(zip, toml);
        }
        String info = text(zip, "mcmod.info");
        if (info != null) {
            JsonNode root = Json.mapper().readTree(info);
            JsonNode mod = root.isArray() ? root.path(0) : root.path("modList").path(0);
            return new LocalMetadata(string(mod, "name"), string(mod, "version"), list(mod.path("authorList")),
                    string(mod, "description"), icon(zip, string(mod, "logoFile")));
        }
        String meta = text(zip, "pack.mcmeta");
        String description = meta == null ? null : packDescription(Json.mapper().readTree(meta));
        return new LocalMetadata(null, null, List.of(), description, icon(zip, "pack.png"));
    }

    /**
     * @param zip  the jar
     * @param root the {@code fabric.mod.json}
     * @return its metadata
     * @throws IOException if the icon can't be read
     */
    private static LocalMetadata fabric(ZipFile zip, JsonNode root) throws IOException {
        List<String> authors = new ArrayList<>();
        for (JsonNode author : root.path("authors")) {
            String name = author.isString() ? author.asString() : author.path("name").asString("");
            if (!name.isBlank()) authors.add(name);
        }
        return new LocalMetadata(string(root, "name"), string(root, "version"), authors, string(root, "description"),
                icon(zip, iconPath(root.path("icon"))));
    }

    /**
     * @param zip      the jar
     * @param metadata the {@code metadata} of the {@code quilt.mod.json}
     * @param root     the whole {@code quilt.mod.json}
     * @return its metadata
     * @throws IOException if the icon can't be read
     */
    private static LocalMetadata quilt(ZipFile zip, JsonNode metadata, JsonNode root) throws IOException {
        List<String> authors = new ArrayList<>();
        metadata.path("contributors").properties().forEach(entry -> authors.add(entry.getKey()));
        return new LocalMetadata(string(metadata, "name"), string(root.path("quilt_loader"), "version"), authors,
                string(metadata, "description"), icon(zip, iconPath(metadata.path("icon"))));
    }

    /**
     * @param zip  the jar
     * @param toml the {@code mods.toml} or {@code neoforge.mods.toml}
     * @return its metadata
     * @throws IOException if the icon or manifest can't be read
     */
    private static LocalMetadata forge(ZipFile zip, String toml) throws IOException {
        Toml values = Toml.firstMod(toml);
        String version = values.get("version");
        if (version != null && version.contains("${")) {
            version = manifestVersion(zip);
        }
        List<String> authors = new ArrayList<>();
        String authorText = values.get("authors");
        if (authorText != null) {
            for (String author : authorText.split(",")) {
                if (!author.isBlank()) authors.add(author.trim());
            }
        }
        return new LocalMetadata(values.get("displayName"), version, authors, values.get("description"), icon(zip, values.get("logoFile")));
    }

    /**
     * @param zip the jar
     * @return the {@code Implementation-Version} of its manifest, {@code null} without one
     * @throws IOException if the manifest can't be read
     */
    private static String manifestVersion(ZipFile zip) throws IOException {
        ZipEntry entry = zip.getEntry("META-INF/MANIFEST.MF");
        if (entry == null) return null;
        try (InputStream input = zip.getInputStream(entry)) {
            return new Manifest(input).getMainAttributes().getValue("Implementation-Version");
        }
    }

    /**
     * @param icon the {@code icon} of a Fabric or Quilt mod: a path or sizes mapped to paths
     * @return the path of the largest icon up to 256 pixels, else the largest, {@code null} without one
     */
    private static String iconPath(JsonNode icon) {
        if (icon.isString()) return icon.asString();
        String best = null;
        int bestSize = -1;
        for (var entry : icon.properties()) {
            int size;
            try {
                size = Integer.parseInt(entry.getKey());
            } catch (NumberFormatException e) {
                continue;
            }
            if (betterIcon(size, bestSize)) {
                bestSize = size;
                best = entry.getValue().asString(null);
            }
        }
        return best;
    }

    /**
     * @param size     the size of a candidate icon
     * @param bestSize the size of the best icon so far, negative without one
     * @return {@code true} if the candidate is better: the largest up to 256 pixels, else the smallest above
     */
    private static boolean betterIcon(int size, int bestSize) {
        if (bestSize < 0) return true;
        if (size <= 256) {
            return bestSize > 256 || size > bestSize;
        }
        return bestSize > 256 && size < bestSize;
    }

    /**
     * @param zip  an archive
     * @param path a path in it, may start with a slash, {@code null} for none
     * @return the bytes of a PNG at that path, {@code null} if there is none or it is too large
     * @throws IOException if the entry can't be read
     */
    private static byte[] icon(ZipFile zip, String path) throws IOException {
        if (path == null || path.isBlank()) return null;
        String name = path.startsWith("/") ? path.substring(1) : path;
        ZipEntry entry = zip.getEntry(name);
        if (entry == null || entry.isDirectory() || entry.getSize() > MAX_ICON) return null;
        try (InputStream input = zip.getInputStream(entry)) {
            byte[] bytes = input.readNBytes(MAX_ICON + 1);
            if (bytes.length > MAX_ICON || bytes.length < 8 || (bytes[0] & 0xff) != 0x89 || bytes[1] != 'P') return null;
            return bytes;
        }
    }

    /**
     * @param zip  an archive
     * @param name an entry
     * @return the entry as UTF-8 text, {@code null} if it is missing or too large
     * @throws IOException if the entry can't be read
     */
    private static String text(ZipFile zip, String name) throws IOException {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null || entry.isDirectory()) return null;
        try (InputStream input = zip.getInputStream(entry)) {
            byte[] bytes = input.readNBytes(MAX_TEXT + 1);
            if (bytes.length > MAX_TEXT) return null;
            String value = new String(bytes, StandardCharsets.UTF_8);
            return value.startsWith("\uFEFF") ? value.substring(1) : value;
        }
    }

    /**
     * @param meta a {@code pack.mcmeta}
     * @return the description of the pack as plain text, {@code null} without one
     */
    private static String packDescription(JsonNode meta) {
        String text = componentText(meta.path("pack").path("description"));
        return text.isBlank() ? null : text.replaceAll("§.", "").trim();
    }

    /**
     * @param component a text component: a string, an object with {@code text} and {@code extra} or an array
     * @return its plain text
     */
    private static String componentText(JsonNode component) {
        if (component.isString()) return component.asString();
        StringBuilder text = new StringBuilder();
        if (component.isArray()) {
            component.forEach(part -> text.append(componentText(part)));
            return text.toString();
        }
        text.append(component.path("text").asString(""));
        component.path("extra").forEach(part -> text.append(componentText(part)));
        return text.toString();
    }

    /**
     * @param node a JSON object
     * @param name a field
     * @return the field as trimmed text, {@code null} if it is missing or blank
     */
    private static String string(JsonNode node, String name) {
        String value = node.path(name).asString("").trim();
        return value.isEmpty() ? null : value;
    }

    /**
     * @param array a JSON array of strings
     * @return the strings that aren't blank
     */
    private static List<String> list(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(value -> {
            String text = value.asString("").trim();
            if (!text.isEmpty()) values.add(text);
        });
        return values;
    }

    /**
     * The values of the first {@code [[mods]]} table of a {@code mods.toml}, plus top level values such as
     * {@code logoFile}. Only plain string values are read; this is no full TOML parser.
     */
    static final class Toml {

        /** The values found, the first table wins over the top level. */
        private final java.util.Map<String, String> values = new java.util.HashMap<>();

        /**
         * Creates an empty document.
         */
        Toml() {
        }

        /**
         * @param text a {@code mods.toml}
         * @return its values
         */
        static Toml firstMod(String text) {
            Toml toml = new Toml();
            String[] lines = text.replace("\r", "").split("\n");
            int section = 0;
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i].trim();
                if (line.startsWith("[[")) {
                    section = line.equals("[[mods]]") && section == 0 ? 1 : 2;
                    continue;
                }
                if (line.startsWith("[")) {
                    section = 2;
                    continue;
                }
                if (section == 2) continue;
                int equals = line.indexOf('=');
                if (equals <= 0 || line.startsWith("#")) continue;
                String key = line.substring(0, equals).trim();
                String rest = line.substring(equals + 1).trim();
                StringBuilder value = new StringBuilder();
                String quote = tripleQuote(rest);
                if (quote != null) {
                    String after = rest.substring(3);
                    int end = after.indexOf(quote);
                    if (end >= 0) {
                        value.append(after, 0, end);
                    } else {
                        value.append(after);
                        while (++i < lines.length) {
                            int close = lines[i].indexOf(quote);
                            if (close >= 0) {
                                value.append('\n').append(lines[i], 0, close);
                                break;
                            }
                            value.append('\n').append(lines[i]);
                        }
                    }
                } else if (rest.startsWith("\"") || rest.startsWith("'")) {
                    char mark = rest.charAt(0);
                    int end = rest.indexOf(mark, 1);
                    value.append(end > 0 ? rest.substring(1, end) : rest.substring(1));
                } else {
                    continue;
                }
                if (section == 1 || !toml.values.containsKey(key)) {
                    toml.values.put(key, value.toString().trim());
                }
            }
            return toml;
        }

        /**
         * @param value the text after the equals sign
         * @return the triple quote the value starts with, {@code null} if it starts with none
         */
        private static String tripleQuote(String value) {
            if (value.startsWith("'''")) return "'''";
            if (value.startsWith("\"\"\"")) return "\"\"\"";
            return null;
        }

        /**
         * @param key a key
         * @return its value, {@code null} if it is missing or blank
         */
        String get(String key) {
            String value = values.get(key);
            return value == null || value.isBlank() ? null : value;
        }
    }
}

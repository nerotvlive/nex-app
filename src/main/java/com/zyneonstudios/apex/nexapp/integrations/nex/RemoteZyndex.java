package com.zyneonstudios.apex.nexapp.integrations.nex;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Http;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * A pack index in the Zyndex 2 format on the web: an {@code index.json} with every project and what a search needs,
 * and one file per project with its versions. Files are kept in memory for ten minutes and on disk, so the index still
 * shows when the server can't be reached.
 */
public final class RemoteZyndex {

    /** The format of the files this reader understands. */
    public static final int FORMAT_VERSION = 2;

    /** The lists of versions of a project, by channel. */
    public static final Map<String, String> CHANNELS = Map.of("release", "versions", "beta", "betaVersions", "alpha", "alphaVersions");

    /** The largest index or project file that is read, in bytes. */
    static final int MAX_FILE = 8 * 1024 * 1024;

    /** How long a loaded file is used again without asking the server, in milliseconds. */
    static final long FRESH = 10L * 60 * 1000;

    /** The logger. */
    private static final Logger LOGGER = Logger.get("RemoteZyndex");

    /**
     * Loads a JSON file.
     */
    @FunctionalInterface
    public interface Fetcher {

        /**
         * @param url the address of the file
         * @return the JSON object
         * @throws IOException if the file can't be loaded or is no JSON object
         * @throws InterruptedException if the thread is interrupted while it waits
         */
        ObjectNode get(String url) throws IOException, InterruptedException;
    }

    /**
     * A file in memory.
     *
     * @param loaded when it was loaded, in milliseconds
     * @param json   its content
     */
    private record Loaded(long loaded, ObjectNode json) {
    }

    /** The address of {@code index.json}. */
    private final String indexUrl;

    /** The folder the files are kept in, {@code null} to keep them only in memory. */
    private final Path cache;

    /** Loads the files. */
    private final Fetcher fetcher;

    /** The current time in milliseconds. */
    private final LongSupplier clock;

    /** The files in memory, by address. */
    private final Map<String, Loaded> files = new ConcurrentHashMap<>();

    /**
     * @param indexUrl the address of {@code index.json}, has to be {@code https}
     * @param cache    the folder the files are kept in, {@code null} to keep them only in memory
     * @throws IllegalArgumentException if the address isn't {@code https}
     */
    public RemoteZyndex(String indexUrl, Path cache) {
        this(indexUrl, cache, RemoteZyndex::download, System::currentTimeMillis);
    }

    /**
     * @param indexUrl the address of {@code index.json}, has to be {@code https}
     * @param cache    the folder the files are kept in, {@code null} to keep them only in memory
     * @param fetcher  loads the files
     * @param clock    the current time in milliseconds
     * @throws IllegalArgumentException if the address isn't {@code https}
     */
    RemoteZyndex(String indexUrl, Path cache, Fetcher fetcher, LongSupplier clock) {
        this.indexUrl = secure(indexUrl);
        this.cache = cache;
        this.fetcher = fetcher;
        this.clock = clock;
    }

    /**
     * @return the address of {@code index.json}
     */
    public String indexUrl() {
        return indexUrl;
    }

    /**
     * Loads the index.
     *
     * @param force {@code true} to ask the server even if the index was loaded a short while ago
     * @return the index
     * @throws IOException if it can't be loaded, isn't kept on disk and isn't in the Zyndex 2 format
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public ObjectNode index(boolean force) throws IOException, InterruptedException {
        return load(indexUrl, force);
    }

    /**
     * Loads a project.
     *
     * @param id the id or slug of the project
     * @return the project file, {@code null} if the index has no such project
     * @throws IOException if the index or the project file can't be loaded
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public ObjectNode project(String id) throws IOException, InterruptedException {
        JsonNode entry = entry(index(false), id);
        if (entry == null) return null;
        ObjectNode project = load(resolve(entry.path("project").asString("")), false);
        if (!entry.path("id").asString("").equals(project.path("id").asString(""))) {
            throw new IOException("The project file names another project");
        }
        return project;
    }

    /**
     * @param index the index
     * @param id    the id or slug of a project
     * @return its entry in the index, {@code null} if there is none
     */
    static JsonNode entry(ObjectNode index, String id) {
        if (id == null || id.isBlank()) return null;
        for (JsonNode resource : index.path("resources")) {
            if (id.equals(resource.path("id").asString(null))) return resource;
        }
        for (JsonNode resource : index.path("resources")) {
            if (id.equals(resource.path("slug").asString(null))) return resource;
        }
        return null;
    }

    /**
     * @param project a project file
     * @param id      the id of a version
     * @return the version and its channel, {@code null} if the project has no such version
     */
    public static Version version(ObjectNode project, String id) {
        for (Map.Entry<String, String> channel : CHANNELS.entrySet()) {
            for (JsonNode version : project.path(channel.getValue())) {
                if (version instanceof ObjectNode node && node.path("id").asString("").equals(id)) {
                    return new Version(channel.getKey(), node);
                }
            }
        }
        return null;
    }

    /**
     * @param project a project file
     * @return all versions of the project, of every channel
     */
    public static List<Version> versions(ObjectNode project) {
        List<Version> all = new ArrayList<>();
        for (Map.Entry<String, String> channel : CHANNELS.entrySet()) {
            for (JsonNode version : project.path(channel.getValue())) {
                if (version instanceof ObjectNode node) all.add(new Version(channel.getKey(), node));
            }
        }
        all.sort((a, b) -> b.json().path("published").asString("").compareTo(a.json().path("published").asString("")));
        return all;
    }

    /**
     * A version of a project.
     *
     * @param channel {@code release}, {@code beta} or {@code alpha}
     * @param json    the version as the project file has it
     */
    public record Version(String channel, ObjectNode json) {
    }

    /**
     * @param path an address relative to {@code index.json}, or an absolute one
     * @return the absolute address
     * @throws IOException if the address is invalid or isn't {@code https}
     */
    String resolve(String path) throws IOException {
        if (path.isBlank()) throw new IOException("The index names no project file");
        try {
            return secure(new URI(indexUrl).resolve(new URI(path)).toString());
        } catch (URISyntaxException | IllegalArgumentException e) {
            throw new IOException("Invalid project address: " + path);
        }
    }

    /**
     * @param url an address
     * @return the address
     * @throws IllegalArgumentException if it isn't {@code https}
     */
    static String secure(String url) {
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Invalid address");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) throw new IllegalArgumentException("Only https addresses are allowed");
        return uri.toString();
    }

    /**
     * Loads a file: from memory if it is fresh, else from the server; if the server fails, the copy on disk is used.
     *
     * @param url   the address
     * @param force {@code true} to ask the server in any case
     * @return the file
     * @throws IOException if it can't be loaded and no copy exists
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private ObjectNode load(String url, boolean force) throws IOException, InterruptedException {
        Loaded known = files.get(url);
        long now = clock.getAsLong();
        if (!force && known != null && now - known.loaded() < FRESH) return known.json();
        try {
            ObjectNode json = fetcher.get(url);
            check(json);
            files.put(url, new Loaded(now, json));
            store(url, json);
            return json;
        } catch (IOException e) {
            ObjectNode kept = known != null ? known.json() : stored(url);
            if (kept == null) throw e;
            LOGGER.warn("Using the kept copy of " + url + ": " + e.getMessage());
            files.put(url, new Loaded(now, kept));
            return kept;
        }
    }

    /**
     * @param json an index or project file
     * @throws IOException if it isn't in the Zyndex 2 format
     */
    private static void check(ObjectNode json) throws IOException {
        if (json.path("formatVersion").asInt(0) != FORMAT_VERSION) throw new IOException("The file isn't in the Zyndex 2 format");
    }

    /**
     * @param url an address
     * @return the file the copy of the address is kept in, {@code null} without a cache folder
     */
    private Path cacheFile(String url) {
        if (cache == null) return null;
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(url.getBytes(StandardCharsets.UTF_8));
            return cache.resolve(HexFormat.of().formatHex(hash, 0, 16) + ".json");
        } catch (NoSuchAlgorithmException e) {
            return null;
        }
    }

    /**
     * Keeps a copy of a file on disk; failures are only logged.
     *
     * @param url  the address
     * @param json the file
     */
    private void store(String url, ObjectNode json) {
        Path file = cacheFile(url);
        if (file == null) return;
        try {
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Json.mapper().writeValue(temporary.toFile(), json);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | JacksonException e) {
            LOGGER.debug("Couldn't keep a copy of " + url + ": " + e.getMessage());
        }
    }

    /**
     * @param url an address
     * @return the copy kept on disk, {@code null} if there is none or it is broken
     */
    private ObjectNode stored(String url) {
        Path file = cacheFile(url);
        if (file == null || !Files.isRegularFile(file)) return null;
        try {
            return Json.mapper().readTree(file.toFile()) instanceof ObjectNode node && node.path("formatVersion").asInt(0) == FORMAT_VERSION ? node : null;
        } catch (JacksonException e) {
            return null;
        }
    }

    /**
     * Loads a JSON object from the web, at most {@link #MAX_FILE} bytes.
     *
     * @param url the address
     * @return the object
     * @throws IOException if the request fails, the file is too large or is no JSON object
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private static ObjectNode download(String url) throws IOException, InterruptedException {
        HttpResponse<byte[]> response = Http.client().send(Http.request(url).header("Accept", "application/json").GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() / 100 != 2) throw new IOException("HTTP " + response.statusCode() + " from " + url);
        if (response.body().length > MAX_FILE) throw new IOException("The file is too large");
        try {
            if (Json.mapper().readTree(response.body()) instanceof ObjectNode node) return node;
        } catch (JacksonException e) {
            throw new IOException("The file is no JSON", e);
        }
        throw new IOException("The file is no JSON object");
    }
}

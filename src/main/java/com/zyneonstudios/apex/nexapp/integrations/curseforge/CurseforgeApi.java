package com.zyneonstudios.apex.nexapp.integrations.curseforge;

import com.zyneonstudios.apex.nexapp.utils.Http;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * A client of the CurseForge API for Minecraft. It sends the API key, checks and limits what the page may ask for and
 * trims the answers to what the search shows, a project of the full answer is several kilobytes. The lists of
 * categories and Minecraft versions rarely change and are kept in memory for {@link #CACHE_TTL}.
 */
public final class CurseforgeApi {

    /** The base URL of the CurseForge API. */
    public static final String DEFAULT_URL = "https://api.curseforge.com/v1";

    /** The game id of Minecraft at CurseForge. */
    public static final int MINECRAFT_GAME_ID = 432;

    /** The largest page the API serves. */
    public static final int MAX_PAGE_SIZE = 50;

    /** The API only reaches the first results: the index plus the page size may not exceed this. */
    public static final int MAX_RESULT_WINDOW = 10_000;

    /** The longest search text that is passed on. */
    public static final int MAX_SEARCH_LENGTH = 128;

    /** The most values a list parameter may have. */
    public static final int MAX_LIST_SIZE = 50;

    /** The most ids or fingerprints sent in one bulk request. */
    public static final int MAX_BULK = 200;

    /** How long the lists of categories and versions are reused. */
    private static final Duration CACHE_TTL = Duration.ofHours(12);

    /** How long a loaded project with its description is reused. */
    private static final Duration PROJECT_TTL = Duration.ofMinutes(10);

    /** How long a request may take. */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);

    /** The largest sort field the API knows. */
    private static final int MAX_SORT_FIELD = 12;

    /** The base URL below which the endpoints are. */
    private final String baseUrl;

    /** Gives the API key, an empty text without one. */
    private final Supplier<String> apiKey;

    /** Gives the current time in milliseconds, replaced in tests. */
    private final LongSupplier clock;

    /** The answers that are reused, by path. */
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    /** The projects that are reused, by id, see {@link #PROJECT_TTL}. */
    private final Map<Long, Cached> projects = new ConcurrentHashMap<>();

    /** The projects that are loading, by id, so a project is never loaded twice at the same time. */
    private final Map<Long, CompletableFuture<ObjectNode>> loadingProjects = new ConcurrentHashMap<>();

    /**
     * An answer that is kept.
     *
     * @param time   when it was loaded, in milliseconds
     * @param answer the answer
     */
    private record Cached(long time, JsonNode answer) {
    }

    /**
     * A search of projects. Every value is checked when the query is created.
     *
     * @param searchFilter the text to search for in names and authors, {@code null} or empty for none
     * @param classId      the kind of project: {@code 6} mods, {@code 4471} modpacks, {@code 12} resource packs,
     *                     {@code 6552} shaders, {@code 17} worlds; {@code null} for all
     * @param categoryIds  the categories a project has one of, may be empty
     * @param gameVersions the Minecraft versions a project supports one of, may be empty
     * @param modLoaders   the mod loaders ({@code 1} Forge, {@code 4} Fabric, {@code 5} Quilt, {@code 6} NeoForge) a
     *                     project supports one of, may be empty
     * @param sortField    the sort field of the API ({@code 1} to {@code 12}), {@code null} for its default
     * @param descending   {@code true} to sort the highest value first
     * @param index        the number of results to skip
     * @param pageSize     the number of results to load, {@code 1} to {@code 50}
     */
    public record Search(String searchFilter, Integer classId, List<Integer> categoryIds, List<String> gameVersions,
                         List<Integer> modLoaders, Integer sortField, boolean descending, int index, int pageSize) {

        /**
         * Checks the values.
         *
         * @throws IllegalArgumentException if a value is out of its range
         */
        public Search {
            if (searchFilter != null && searchFilter.length() > MAX_SEARCH_LENGTH) {
                throw new IllegalArgumentException("The search text is too long");
            }
            categoryIds = checked(categoryIds);
            gameVersions = checked(gameVersions);
            modLoaders = checked(modLoaders);
            if (classId != null && classId <= 0) {
                throw new IllegalArgumentException("Invalid classId");
            }
            if (sortField != null && (sortField < 1 || sortField > MAX_SORT_FIELD)) {
                throw new IllegalArgumentException("Invalid sortField");
            }
            if (index < 0 || pageSize < 1 || pageSize > MAX_PAGE_SIZE || index + pageSize > MAX_RESULT_WINDOW) {
                throw new IllegalArgumentException("Invalid index or pageSize");
            }
        }

        /**
         * @param values a list parameter, may be {@code null}
         * @param <T>    the type of the values
         * @return the list, empty for {@code null}
         * @throws IllegalArgumentException if it has too many values
         */
        private static <T> List<T> checked(List<T> values) {
            if (values == null) {
                return List.of();
            }
            if (values.size() > MAX_LIST_SIZE) {
                throw new IllegalArgumentException("Too many values");
            }
            return List.copyOf(values);
        }
    }

    /** A request to CurseForge that failed. */
    public static final class CurseforgeException extends IOException {

        /** The HTTP status of the answer, {@code 0} if there was none. */
        private final int status;

        /**
         * @param status  the HTTP status of the answer, {@code 0} if there was none
         * @param message what went wrong
         */
        public CurseforgeException(int status, String message) {
            super(message);
            this.status = status;
        }

        /**
         * @return the HTTP status of the answer, {@code 0} if there was none; {@code 401} stands for a missing API key
         */
        public int status() {
            return status;
        }
    }

    /**
     * @param baseUrl the base URL of the API
     * @param apiKey  gives the API key, an empty text without one
     */
    public CurseforgeApi(String baseUrl, Supplier<String> apiKey) {
        this(baseUrl, apiKey, System::currentTimeMillis);
    }

    /**
     * @param baseUrl the base URL of the API
     * @param apiKey  gives the API key, an empty text without one
     * @param clock   gives the current time in milliseconds
     */
    CurseforgeApi(String baseUrl, Supplier<String> apiKey, LongSupplier clock) {
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.clock = clock;
    }

    /**
     * Searches projects.
     *
     * @param search the search
     * @return {@code data}: the trimmed projects, {@code pagination}: where the page is and how many projects match
     * @throws CurseforgeException if the request failed
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public ObjectNode search(Search search) throws IOException, InterruptedException {
        StringBuilder path = new StringBuilder("/mods/search?gameId=" + MINECRAFT_GAME_ID);
        if (search.classId() != null) {
            path.append("&classId=").append(search.classId());
        }
        if (search.searchFilter() != null && !search.searchFilter().isBlank()) {
            path.append("&searchFilter=").append(encode(search.searchFilter().strip()));
        }
        if (!search.categoryIds().isEmpty()) {
            path.append("&categoryIds=").append(encode(Json.mapper().writeValueAsString(search.categoryIds())));
        }
        if (!search.gameVersions().isEmpty()) {
            path.append("&gameVersions=").append(encode(Json.mapper().writeValueAsString(search.gameVersions())));
        }
        if (!search.modLoaders().isEmpty()) {
            path.append("&modLoaderTypes=").append(encode(Json.mapper().writeValueAsString(search.modLoaders())));
        }
        if (search.sortField() != null) {
            path.append("&sortField=").append(search.sortField());
            path.append("&sortOrder=").append(search.descending() ? "desc" : "asc");
        }
        path.append("&index=").append(search.index()).append("&pageSize=").append(search.pageSize());

        JsonNode answer = send(path.toString());
        ObjectNode result = Json.object();
        ArrayNode projects = result.putArray("data");
        for (JsonNode project : answer.path("data")) {
            projects.add(trimmed(project));
        }
        ObjectNode pagination = result.putObject("pagination");
        pagination.put("index", answer.path("pagination").path("index").asInt(search.index()));
        pagination.put("pageSize", answer.path("pagination").path("pageSize").asInt(search.pageSize()));
        pagination.put("resultCount", answer.path("pagination").path("resultCount").asInt(projects.size()));
        pagination.put("totalCount", answer.path("pagination").path("totalCount").asInt(0));
        return result;
    }

    /**
     * Loads one project with its description. A project loaded within {@link #PROJECT_TTL} is reused, and callers that
     * ask for a project that is loading wait for that load instead of starting another one.
     *
     * @param id the id of the project
     * @return the trimmed project as {@link #trimmed(JsonNode)} gives it, with {@code screenshots}, {@code links} and
     * {@code description} (HTML, empty if CurseForge has none); a copy the caller may change
     * @throws CurseforgeException if the project can't be loaded
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public ObjectNode project(long id) throws IOException, InterruptedException {
        if (id <= 0) {
            throw new IllegalArgumentException("Invalid id");
        }
        Cached kept = projects.get(id);
        if (kept != null && clock.getAsLong() - kept.time() < PROJECT_TTL.toMillis()) {
            return (ObjectNode) kept.answer().deepCopy();
        }
        CompletableFuture<ObjectNode> mine = new CompletableFuture<>();
        CompletableFuture<ObjectNode> running = loadingProjects.putIfAbsent(id, mine);
        if (running != null) {
            return (ObjectNode) await(running).deepCopy();
        }
        try {
            ObjectNode node = loadProject(id);
            projects.put(id, new Cached(clock.getAsLong(), node));
            mine.complete(node);
            return (ObjectNode) node.deepCopy();
        } catch (IOException | InterruptedException | RuntimeException e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            loadingProjects.remove(id);
        }
    }

    /**
     * Waits for a load that runs on another thread.
     *
     * @param future the load
     * @param <T>    the type of the result
     * @return the result
     * @throws IOException if the load failed with it, other failures are wrapped in one
     * @throws InterruptedException if the load or the waiting thread was interrupted
     */
    private static <T> T await(CompletableFuture<T> future) throws IOException, InterruptedException {
        try {
            return future.get();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException io) {
                throw io;
            }
            if (e.getCause() instanceof InterruptedException interrupted) {
                throw interrupted;
            }
            if (e.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IOException("Loading failed", e.getCause());
        }
    }

    /**
     * Loads one project and, at the same time, its description from CurseForge.
     *
     * @param id the id of the project
     * @return the project, see {@link #project(long)}
     * @throws CurseforgeException if the project can't be loaded
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private ObjectNode loadProject(long id) throws IOException, InterruptedException {
        CompletableFuture<String> description = new CompletableFuture<>();
        Thread.ofVirtual().name("curseforge-description-" + id).start(() -> {
            try {
                description.complete(description(id));
            } catch (Throwable e) {
                description.completeExceptionally(e);
            }
        });
        JsonNode project = send("/mods/" + id).path("data");
        ObjectNode node = trimmed(project);
        ArrayNode screenshots = node.putArray("screenshots");
        for (JsonNode screenshot : project.path("screenshots")) {
            ObjectNode entry = screenshots.addObject();
            entry.put("title", screenshot.path("title").asString(""));
            entry.put("thumbnailUrl", screenshot.path("thumbnailUrl").asString(""));
            entry.put("url", screenshot.path("url").asString(""));
        }
        ObjectNode links = node.putObject("links");
        for (String name : List.of("websiteUrl", "wikiUrl", "issuesUrl", "sourceUrl")) {
            links.put(name, project.path("links").path(name).asString(""));
        }
        node.put("description", await(description));
        return node;
    }

    /**
     * Loads one page of the files (versions) of a project, the newest first.
     *
     * @param id    the id of the project
     * @param index the index of the first file
     * @return {@code files} (each with id, displayName, fileName, releaseType 1 release / 2 beta / 3 alpha, fileDate,
     * downloadCount, fileLength, gameVersions, which mixes Minecraft versions and loader names, and dependencies with
     * modId and relationType 1 embedded / 2 optional / 3 required / 4 tool / 5 incompatible / 6 include),
     * {@code index} and {@code totalCount}
     * @throws CurseforgeException if the files can't be loaded
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public ObjectNode files(long id, int index) throws IOException, InterruptedException {
        if (id <= 0 || index < 0 || index + MAX_PAGE_SIZE > MAX_RESULT_WINDOW) {
            throw new IllegalArgumentException("Invalid id or index");
        }
        JsonNode answer = send("/mods/" + id + "/files?index=" + index + "&pageSize=" + MAX_PAGE_SIZE);
        ObjectNode node = Json.mapper().createObjectNode();
        ArrayNode files = node.putArray("files");
        for (JsonNode file : answer.path("data")) {
            ObjectNode entry = files.addObject();
            entry.put("id", file.path("id").asLong());
            entry.put("displayName", file.path("displayName").asString(""));
            entry.put("fileName", file.path("fileName").asString(""));
            entry.put("releaseType", file.path("releaseType").asInt(1));
            entry.put("fileDate", file.path("fileDate").asString(""));
            entry.put("downloadCount", file.path("downloadCount").asLong());
            entry.put("fileLength", file.path("fileLength").asLong());
            ArrayNode versions = entry.putArray("gameVersions");
            for (JsonNode version : file.path("gameVersions")) {
                versions.add(version.asString(""));
            }
            ArrayNode dependencies = entry.putArray("dependencies");
            for (JsonNode dependency : file.path("dependencies")) {
                ObjectNode item = dependencies.addObject();
                item.put("modId", dependency.path("modId").asLong());
                item.put("relationType", dependency.path("relationType").asInt());
            }
        }
        node.put("index", index);
        node.put("totalCount", answer.path("pagination").path("totalCount").asInt(files.size()));
        return node;
    }

    /**
     * Finds the files CurseForge knows by their fingerprint ({@link CurseforgeFingerprint}).
     *
     * @param fingerprints the fingerprints
     * @return the exact matches, each with {@code id} (the project) and {@code file} (the file of the API)
     * @throws CurseforgeException if the request failed
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public ArrayNode fingerprints(Collection<Long> fingerprints) throws IOException, InterruptedException {
        ArrayNode result = Json.array();
        for (List<Long> chunk : chunks(fingerprints)) {
            ObjectNode body = Json.object();
            ArrayNode list = body.putArray("fingerprints");
            chunk.forEach(list::add);
            JsonNode answer = post("/fingerprints/" + MINECRAFT_GAME_ID, body);
            answer.path("data").path("exactMatches").forEach(result::add);
        }
        return result;
    }

    /**
     * @param ids project ids
     * @return the projects of the API, untrimmed, in any order
     * @throws CurseforgeException if the request failed
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public ArrayNode mods(Collection<Long> ids) throws IOException, InterruptedException {
        ArrayNode result = Json.array();
        for (List<Long> chunk : chunks(ids)) {
            ObjectNode body = Json.object();
            ArrayNode list = body.putArray("modIds");
            chunk.forEach(list::add);
            body.put("filterPcOnly", true);
            JsonNode answer = post("/mods", body);
            answer.path("data").forEach(result::add);
        }
        return result;
    }

    /**
     * Loads files of a project that fit a Minecraft version and mod loader, newest first.
     *
     * @param id          the project
     * @param gameVersion the Minecraft version, {@code null} for any
     * @param loaderType  the mod loader type of CurseForge (1 Forge, 4 Fabric, 5 Quilt, 6 NeoForge), {@code null} for any
     * @param index       the index of the first file
     * @return the files of the API, untrimmed, and {@code totalCount}
     * @throws CurseforgeException if the request failed
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public ObjectNode modFiles(long id, String gameVersion, Integer loaderType, int index) throws IOException, InterruptedException {
        if (id <= 0 || index < 0 || index + MAX_PAGE_SIZE > MAX_RESULT_WINDOW) {
            throw new IllegalArgumentException("Invalid id or index");
        }
        StringBuilder path = new StringBuilder("/mods/").append(id).append("/files?index=").append(index).append("&pageSize=").append(MAX_PAGE_SIZE);
        if (gameVersion != null && !gameVersion.isBlank()) {
            path.append("&gameVersion=").append(encode(gameVersion));
        }
        if (loaderType != null) {
            path.append("&modLoaderType=").append(loaderType);
        }
        JsonNode answer = send(path.toString());
        ObjectNode node = Json.object();
        ArrayNode files = node.putArray("files");
        answer.path("data").forEach(files::add);
        node.put("totalCount", answer.path("pagination").path("totalCount").asInt(files.size()));
        return node;
    }

    /**
     * @param slug    the slug of a project
     * @param classId the class of the project, for example 6 for mods
     * @return the project as {@link #trimmed(JsonNode)} gives it, {@code null} if there is none with that slug
     * @throws CurseforgeException if the request failed
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public ObjectNode findBySlug(String slug, int classId) throws IOException, InterruptedException {
        if (slug == null || slug.isBlank() || slug.length() > MAX_SEARCH_LENGTH) return null;
        JsonNode answer = send("/mods/search?gameId=" + MINECRAFT_GAME_ID + "&classId=" + classId + "&slug=" + encode(slug.strip()) + "&pageSize=1");
        JsonNode first = answer.path("data").path(0);
        if (first.isMissingNode() || first.isNull()) return null;
        return trimmed(first);
    }

    /**
     * @param ids file ids
     * @return the files of the API, untrimmed, in any order
     * @throws CurseforgeException if the request failed
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public ArrayNode filesById(Collection<Long> ids) throws IOException, InterruptedException {
        ArrayNode result = Json.array();
        for (List<Long> chunk : chunks(ids)) {
            ObjectNode body = Json.object();
            ArrayNode list = body.putArray("fileIds");
            chunk.forEach(list::add);
            JsonNode answer = post("/mods/files", body);
            answer.path("data").forEach(result::add);
        }
        return result;
    }

    /**
     * @param modId  the project
     * @param fileId the file
     * @return the file of the API, untrimmed
     * @throws CurseforgeException if the request failed, {@code 404} if there is no such file
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public JsonNode file(long modId, long fileId) throws IOException, InterruptedException {
        return send("/mods/" + modId + "/files/" + fileId).path("data");
    }

    /**
     * @param values values to send
     * @param <T>    the type of the values
     * @return the values in pieces of at most {@link #MAX_BULK}
     */
    private static <T> List<List<T>> chunks(Collection<T> values) {
        List<List<T>> chunks = new ArrayList<>();
        List<T> current = new ArrayList<>();
        for (T value : values) {
            current.add(value);
            if (current.size() == MAX_BULK) {
                chunks.add(current);
                current = new ArrayList<>();
            }
        }
        if (!current.isEmpty()) {
            chunks.add(current);
        }
        return chunks;
    }

    /**
     * Loads the description of a project.
     *
     * @param id the id of the project
     * @return the description as HTML, empty if CurseForge has none or answers with an error other than a missing key
     * @throws CurseforgeException if the API key is missing or wrong
     * @throws IOException if CurseForge can't be reached
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private String description(long id) throws IOException, InterruptedException {
        try {
            return send("/mods/" + id + "/description").path("data").asString("");
        } catch (CurseforgeException e) {
            if (e.status() == 401) {
                throw e;
            }
            return "";
        }
    }

    /**
     * Loads the categories of a kind of project. The answer is kept for {@link #CACHE_TTL}.
     *
     * @param classId the kind of project, see {@link Search#classId()}
     * @return the categories directly below the kind of project, each with {@code id}, {@code name}, {@code slug} and
     * {@code iconUrl}
     * @throws CurseforgeException if the request failed
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public ArrayNode categories(int classId) throws IOException, InterruptedException {
        if (classId <= 0) {
            throw new IllegalArgumentException("Invalid classId");
        }
        JsonNode answer = cached("/categories?gameId=" + MINECRAFT_GAME_ID + "&classId=" + classId);
        ArrayNode categories = Json.array();
        for (JsonNode category : answer.path("data")) {
            if (category.path("isClass").asBoolean(false) || category.path("parentCategoryId").asInt(classId) != classId) {
                continue;
            }
            ObjectNode node = categories.addObject();
            node.put("id", category.path("id").asInt());
            node.put("name", category.path("name").asString(""));
            node.put("slug", category.path("slug").asString(""));
            node.put("iconUrl", category.path("iconUrl").asString(""));
        }
        return categories;
    }

    /**
     * Loads the Minecraft versions. The answer is kept for {@link #CACHE_TTL}.
     *
     * @return the versions, each with {@code version} and {@code date}
     * @throws CurseforgeException if the request failed
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public ArrayNode versions() throws IOException, InterruptedException {
        JsonNode answer = cached("/minecraft/version");
        ArrayNode versions = Json.array();
        Set<String> seen = new LinkedHashSet<>();
        for (JsonNode version : answer.path("data")) {
            String name = version.path("versionString").asString("");
            if (name.isEmpty() || !seen.add(name)) {
                continue;
            }
            ObjectNode node = versions.addObject();
            node.put("version", name);
            node.put("date", version.path("dateModified").asString(""));
        }
        return versions;
    }

    /**
     * @param project a project of the API
     * @return the fields of it the search shows
     */
    static ObjectNode trimmed(JsonNode project) {
        ObjectNode node = Json.object();
        node.put("id", project.path("id").asLong());
        node.put("name", project.path("name").asString(""));
        node.put("slug", project.path("slug").asString(""));
        node.put("summary", project.path("summary").asString(""));
        node.put("downloadCount", project.path("downloadCount").asLong());
        node.put("classId", project.path("classId").asInt());
        node.put("dateCreated", project.path("dateCreated").asString(""));
        node.put("dateModified", project.path("dateModified").asString(""));
        node.put("websiteUrl", project.path("links").path("websiteUrl").asString(""));
        ObjectNode logo = node.putObject("logo");
        logo.put("thumbnailUrl", project.path("logo").path("thumbnailUrl").asString(""));
        logo.put("url", project.path("logo").path("url").asString(""));
        ArrayNode authors = node.putArray("authors");
        for (JsonNode author : project.path("authors")) {
            authors.add(author.path("name").asString(""));
        }
        ArrayNode categories = node.putArray("categories");
        for (JsonNode category : project.path("categories")) {
            ObjectNode entry = categories.addObject();
            entry.put("id", category.path("id").asInt());
            entry.put("name", category.path("name").asString(""));
        }
        Set<String> versions = new LinkedHashSet<>();
        Set<Integer> loaders = new LinkedHashSet<>();
        for (JsonNode file : project.path("latestFilesIndexes")) {
            String version = file.path("gameVersion").asString("");
            if (!version.isEmpty()) {
                versions.add(version);
            }
            if (file.hasNonNull("modLoader")) {
                loaders.add(file.path("modLoader").asInt());
            }
        }
        ArrayNode versionNodes = node.putArray("gameVersions");
        versions.forEach(versionNodes::add);
        ArrayNode loaderNodes = node.putArray("modLoaders");
        loaders.forEach(loaderNodes::add);
        return node;
    }

    /**
     * @param path the path with query of an answer that changes rarely
     * @return the answer, from memory if it is younger than {@link #CACHE_TTL}
     * @throws CurseforgeException if the request failed
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private JsonNode cached(String path) throws IOException, InterruptedException {
        Cached kept = cache.get(path);
        long now = clock.getAsLong();
        if (kept != null && now - kept.time() < CACHE_TTL.toMillis()) {
            return kept.answer();
        }
        JsonNode answer = send(path);
        cache.put(path, new Cached(now, answer));
        return answer;
    }

    /**
     * Sends a request to the API.
     *
     * @param path the path with query below the base URL
     * @return the JSON answer
     * @throws CurseforgeException if there is no API key, the request failed or the API answered with an error
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private JsonNode send(String path) throws IOException, InterruptedException {
        return send(path, null);
    }

    /**
     * Sends a POST request with a JSON body to the API.
     *
     * @param path the path below the base URL
     * @param body the body
     * @return the JSON answer
     * @throws CurseforgeException if there is no API key, the request failed or the API answered with an error
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private JsonNode post(String path, JsonNode body) throws IOException, InterruptedException {
        return send(path, body);
    }

    /**
     * Sends a request to the API.
     *
     * @param path the path with query below the base URL
     * @param body the JSON body of a POST request, {@code null} for a GET request
     * @return the JSON answer
     * @throws CurseforgeException if there is no API key, the request failed or the API answered with an error
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private JsonNode send(String path, JsonNode body) throws IOException, InterruptedException {
        String key = apiKey.get();
        if (key == null || key.isBlank()) {
            throw new CurseforgeException(401, "This build has no CurseForge API key");
        }
        try {
            HttpRequest.Builder builder = Http.request(baseUrl + path)
                    .timeout(REQUEST_TIMEOUT)
                    .header("Accept", "application/json")
                    .header("x-api-key", key);
            if (body == null) {
                builder.GET();
            } else {
                builder.header("Content-Type", "application/json");
                builder.POST(HttpRequest.BodyPublishers.ofString(Json.mapper().writeValueAsString(body)));
            }
            HttpRequest request = builder.build();
            HttpResponse<String> response = Http.client().send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new CurseforgeException(response.statusCode(), "CurseForge answered with status " + response.statusCode());
            }
            return Json.mapper().readTree(response.body());
        } catch (JacksonException e) {
            throw new CurseforgeException(0, "CurseForge sent an invalid answer");
        }
    }

    /**
     * @param value a value of a query parameter
     * @return the value, encoded for a URL
     */
    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}

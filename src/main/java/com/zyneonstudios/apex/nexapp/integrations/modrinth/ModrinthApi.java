package com.zyneonstudios.apex.nexapp.integrations.modrinth;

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
import java.util.List;

/**
 * The Modrinth API v2, only the calls the app needs: versions by file hash, projects and teams in bulk and the
 * versions of a project. Every request is sent with a user agent that names the app, as Modrinth asks for it.
 */
public final class ModrinthApi {

    /** The API that is used when nothing else is given. */
    public static final String DEFAULT_URL = "https://api.modrinth.com/v2";

    /** The most ids or hashes sent in one request. */
    public static final int MAX_BULK = 100;

    /** How long a request may take. */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);

    /** The API base without a slash at the end. */
    private final String baseUrl;

    /** The user agent of every request. */
    private final String userAgent;

    /**
     * A failed request.
     */
    public static final class ModrinthException extends IOException {

        /** The HTTP status, {@code 0} if there was no answer or it was no JSON. */
        private final int status;

        /**
         * @param status  the HTTP status, {@code 0} without one
         * @param message what went wrong
         */
        public ModrinthException(int status, String message) {
            super(message);
            this.status = status;
        }

        /**
         * @return the HTTP status, {@code 0} without one
         */
        public int status() {
            return status;
        }
    }

    /**
     * @param baseUrl   the API base, for example {@link #DEFAULT_URL}
     * @param userAgent the user agent, for example {@code ZyneonStudios/NEX-App/4.0}
     */
    public ModrinthApi(String baseUrl, String userAgent) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.userAgent = userAgent;
    }

    /**
     * Finds the versions that contain files with the given SHA-1 hashes.
     *
     * @param hashes SHA-1 hashes as lower case hex
     * @return an object with one version per known hash, keyed by the hash; unknown hashes are missing
     * @throws ModrinthException if the request failed
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public ObjectNode versionsByHashes(Collection<String> hashes) throws IOException, InterruptedException {
        ObjectNode result = Json.object();
        for (List<String> chunk : chunks(hashes)) {
            ObjectNode body = Json.object();
            ArrayNode list = body.putArray("hashes");
            chunk.forEach(list::add);
            body.put("algorithm", "sha1");
            JsonNode answer = post("/version_files", body);
            answer.properties().forEach(entry -> result.set(entry.getKey(), entry.getValue()));
        }
        return result;
    }

    /**
     * Finds the newest version of the projects of the given files that fits a mod loader and Minecraft version.
     *
     * @param hashes       SHA-1 hashes of the installed files
     * @param loaders      the loaders the version has to support, empty for any
     * @param gameVersions the Minecraft versions the version has to support, empty for any
     * @return an object with the newest version per hash, keyed by the hash; files without a fitting version are missing
     * @throws ModrinthException if the request failed
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public ObjectNode latestByHashes(Collection<String> hashes, List<String> loaders, List<String> gameVersions) throws IOException, InterruptedException {
        ObjectNode result = Json.object();
        for (List<String> chunk : chunks(hashes)) {
            ObjectNode body = Json.object();
            ArrayNode list = body.putArray("hashes");
            chunk.forEach(list::add);
            body.put("algorithm", "sha1");
            ArrayNode loaderNodes = body.putArray("loaders");
            loaders.forEach(loaderNodes::add);
            ArrayNode versionNodes = body.putArray("game_versions");
            gameVersions.forEach(versionNodes::add);
            JsonNode answer = post("/version_files/update", body);
            answer.properties().forEach(entry -> result.set(entry.getKey(), entry.getValue()));
        }
        return result;
    }

    /**
     * @param ids project ids or slugs
     * @return the projects that exist, in any order
     * @throws ModrinthException if the request failed
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public ArrayNode projects(Collection<String> ids) throws IOException, InterruptedException {
        ArrayNode result = Json.mapper().createArrayNode();
        for (List<String> chunk : chunks(ids)) {
            JsonNode answer = get("/projects?ids=" + encode(Json.mapper().writeValueAsString(chunk)));
            answer.forEach(result::add);
        }
        return result;
    }

    /**
     * @param ids team ids
     * @return one array of members per existing team, in any order
     * @throws ModrinthException if the request failed
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public ArrayNode teams(Collection<String> ids) throws IOException, InterruptedException {
        ArrayNode result = Json.mapper().createArrayNode();
        for (List<String> chunk : chunks(ids)) {
            JsonNode answer = get("/teams?ids=" + encode(Json.mapper().writeValueAsString(chunk)));
            answer.forEach(result::add);
        }
        return result;
    }

    /**
     * @param projectId    the project id or slug
     * @param loaders      the loaders a version has to support, empty for any
     * @param gameVersions the Minecraft versions a version has to support, empty for any
     * @return the versions of the project, newest first, without changelogs
     * @throws ModrinthException if the request failed
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public ArrayNode versions(String projectId, List<String> loaders, List<String> gameVersions) throws IOException, InterruptedException {
        StringBuilder path = new StringBuilder("/project/").append(encode(projectId)).append("/version?include_changelog=false");
        if (!loaders.isEmpty()) {
            path.append("&loaders=").append(encode(Json.mapper().writeValueAsString(loaders)));
        }
        if (!gameVersions.isEmpty()) {
            path.append("&game_versions=").append(encode(Json.mapper().writeValueAsString(gameVersions)));
        }
        JsonNode answer = get(path.toString());
        if (answer instanceof ArrayNode array) {
            return array;
        }
        return Json.mapper().createArrayNode();
    }

    /**
     * @param idOrSlug a project id or slug
     * @return the project, {@code null} if there is none
     * @throws ModrinthException if the request failed
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public JsonNode project(String idOrSlug) throws IOException, InterruptedException {
        try {
            return get("/project/" + encode(idOrSlug));
        } catch (ModrinthException e) {
            if (e.status() == 404) return null;
            throw e;
        }
    }

    /**
     * @param query       the search text
     * @param projectType the project type, for example {@code mod}
     * @param limit       how many hits at most
     * @return the hits of the search
     * @throws ModrinthException if the request failed
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public JsonNode search(String query, String projectType, int limit) throws IOException, InterruptedException {
        String facets = "[[\"project_type:" + projectType + "\"]]";
        return get("/search?query=" + encode(query) + "&facets=" + encode(facets) + "&limit=" + limit).path("hits");
    }

    /**
     * @param id a version id
     * @return the version
     * @throws ModrinthException if the request failed, {@code 404} if there is no such version
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public JsonNode version(String id) throws IOException, InterruptedException {
        return get("/version/" + encode(id));
    }

    /**
     * @param values values to send
     * @return the values in pieces of at most {@link #MAX_BULK}
     */
    private static List<List<String>> chunks(Collection<String> values) {
        List<List<String>> chunks = new ArrayList<>();
        List<String> current = new ArrayList<>();
        for (String value : values) {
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
     * @param path the path with query below the base URL
     * @return the JSON answer
     * @throws ModrinthException if the request failed or the answer is no JSON
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private JsonNode get(String path) throws IOException, InterruptedException {
        return send(builder(path).GET().build());
    }

    /**
     * @param path the path below the base URL
     * @param body the JSON body
     * @return the JSON answer
     * @throws ModrinthException if the request failed or the answer is no JSON
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private JsonNode post(String path, JsonNode body) throws IOException, InterruptedException {
        HttpRequest request = builder(path)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(Json.mapper().writeValueAsString(body)))
                .build();
        return send(request);
    }

    /**
     * @param path the path with query below the base URL
     * @return a request builder with timeout, user agent and JSON accept header
     */
    private HttpRequest.Builder builder(String path) {
        return Http.request(baseUrl + path)
                .timeout(REQUEST_TIMEOUT)
                .header("User-Agent", userAgent)
                .header("Accept", "application/json");
    }

    /**
     * @param request the request
     * @return the JSON answer
     * @throws ModrinthException if the request failed or the answer is no JSON
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private JsonNode send(HttpRequest request) throws IOException, InterruptedException {
        HttpResponse<String> response;
        try {
            response = Http.client().send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new ModrinthException(0, "Modrinth can't be reached: " + e.getMessage());
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new ModrinthException(response.statusCode(), "Modrinth answered with status " + response.statusCode());
        }
        try {
            return Json.mapper().readTree(response.body());
        } catch (JacksonException e) {
            throw new ModrinthException(0, "Modrinth sent an invalid answer");
        }
    }

    /**
     * @param value a value of a query parameter or path segment
     * @return the value, encoded for a URL
     */
    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}

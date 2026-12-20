package com.zyneonstudios.apex.nexapp.integrations.curseforge;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks the requests, the trimming and the caching of the CurseForge client against a local server. */
class CurseforgeApiTest {

    /** A project the way the API sends it, with more than the search needs. */
    private static final String PROJECT = """
            {"id":238222,"name":"Just Enough Items","slug":"jei","summary":"View items","downloadCount":1234567,
             "classId":6,"dateCreated":"2015-01-01T00:00:00Z","dateModified":"2026-01-01T00:00:00Z",
             "links":{"websiteUrl":"https://www.curseforge.com/minecraft/mc-mods/jei"},
             "logo":{"thumbnailUrl":"https://media.forgecdn.net/t.png","url":"https://media.forgecdn.net/l.png"},
             "authors":[{"id":1,"name":"mezz","url":"x"}],"categories":[{"id":409,"name":"Technology","slug":"t"}],
             "latestFiles":[{"id":1,"fileName":"big"}],
             "latestFilesIndexes":[{"gameVersion":"1.20.1","modLoader":1},{"gameVersion":"1.20.1","modLoader":4},{"gameVersion":"1.19.2"}]}
            """;

    /** The requests the test server got: path with decoded query. */
    private final List<String> requests = Collections.synchronizedList(new ArrayList<>());

    /** The API keys the test server got. */
    private final List<String> keys = new ArrayList<>();

    /**
     * @param handler answers by path
     * @return the started server
     * @throws Exception if it can't be started
     */
    private HttpServer server() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.add(URLDecoder.decode(exchange.getRequestURI().toString(), StandardCharsets.UTF_8));
            keys.add(exchange.getRequestHeaders().getFirst("x-api-key"));
            String path = exchange.getRequestURI().getPath();
            String body = switch (path) {
                case "/mods/search" -> "{\"data\":[" + PROJECT + "],\"pagination\":{\"index\":24,\"pageSize\":24,\"resultCount\":1,\"totalCount\":77}}";
                case "/mods/238222" -> "{\"data\":" + PROJECT + "}";
                case "/mods/238222/files" -> "{\"data\":[{\"id\":5,\"displayName\":\"JEI 1.0\",\"fileName\":\"jei.jar\",\"releaseType\":2,"
                        + "\"fileDate\":\"2024-01-01T00:00:00Z\",\"downloadCount\":3,\"fileLength\":10,\"gameVersions\":[\"1.20.1\",\"Forge\"]}],"
                        + "\"pagination\":{\"index\":0,\"pageSize\":50,\"resultCount\":1,\"totalCount\":61}}";
                case "/mods/238222/description" -> "{\"data\":\"<p>Hello</p>\"}";
                case "/categories" -> "{\"data\":[{\"id\":6,\"name\":\"Mods\",\"slug\":\"mc-mods\",\"isClass\":true,\"parentCategoryId\":0},"
                        + "{\"id\":409,\"name\":\"Technology\",\"slug\":\"technology\",\"iconUrl\":\"i\",\"parentCategoryId\":6},"
                        + "{\"id\":999,\"name\":\"Deep\",\"slug\":\"deep\",\"parentCategoryId\":409}]}";
                case "/minecraft/version" -> "{\"data\":[{\"versionString\":\"1.21\",\"dateModified\":\"2024-06-13T00:00:00Z\"},{\"versionString\":\"1.21\"},{\"versionString\":\"24w01a\",\"dateModified\":\"2024-01-01T00:00:00Z\"}]}";
                default -> "{}";
            };
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        return server;
    }

    /**
     * A search sends the key and the filters and gives back trimmed projects.
     *
     * @throws Exception if the server or the client fails
     */
    @Test
    void searchesAndTrims() throws Exception {
        HttpServer server = server();
        try {
            CurseforgeApi api = new CurseforgeApi("http://127.0.0.1:" + server.getAddress().getPort(), () -> "secret");
            JsonNode result = api.search(new CurseforgeApi.Search(" jei ", 6, List.of(409, 410), List.of("1.20.1"),
                    List.of(1, 4), 6, true, 24, 24));

            String request = requests.getFirst();
            assertTrue(request.contains("gameId=432"), request);
            assertTrue(request.contains("classId=6"), request);
            assertTrue(request.contains("searchFilter=jei&"), request);
            assertTrue(request.contains("categoryIds=[409,410]"), request);
            assertTrue(request.contains("gameVersions=[\"1.20.1\"]"), request);
            assertTrue(request.contains("modLoaderTypes=[1,4]"), request);
            assertTrue(request.contains("sortField=6&sortOrder=desc"), request);
            assertTrue(request.contains("index=24&pageSize=24"), request);
            assertEquals("secret", keys.getFirst());

            JsonNode project = result.path("data").get(0);
            assertEquals("Just Enough Items", project.path("name").asString());
            assertEquals("mezz", project.path("authors").get(0).asString());
            assertEquals(409, project.path("categories").get(0).path("id").asInt());
            assertEquals("[\"1.20.1\",\"1.19.2\"]", project.path("gameVersions").toString());
            assertEquals("[1,4]", project.path("modLoaders").toString());
            assertTrue(project.path("latestFiles").isMissingNode());
            assertEquals(77, result.path("pagination").path("totalCount").asInt());
        } finally {
            server.stop(0);
        }
    }

    /**
     * Categories and versions are trimmed and asked for only once while they are fresh.
     *
     * @throws Exception if the server or the client fails
     */
    @Test
    void cachesLists() throws Exception {
        HttpServer server = server();
        try {
            AtomicLong now = new AtomicLong(1_000);
            CurseforgeApi api = new CurseforgeApi("http://127.0.0.1:" + server.getAddress().getPort(), () -> "secret", now::get);
            JsonNode categories = api.categories(6);
            assertEquals(1, categories.size());
            assertEquals("Technology", categories.get(0).path("name").asString());
            assertEquals(categories, api.categories(6));
            assertEquals(1, requests.size());

            JsonNode versions = api.versions();
            assertEquals(2, versions.size());
            assertEquals("1.21", versions.get(0).path("version").asString());
            api.versions();
            assertEquals(2, requests.size());

            now.addAndGet(13L * 60 * 60 * 1000);
            api.categories(6);
            assertEquals(3, requests.size());
        } finally {
            server.stop(0);
        }
    }

    /**
     * A project comes with its description and links.
     *
     * @throws Exception if the server or the client fails
     */
    @Test
    void loadsProject() throws Exception {
        HttpServer server = server();
        try {
            CurseforgeApi api = new CurseforgeApi("http://127.0.0.1:" + server.getAddress().getPort(), () -> "secret");
            JsonNode project = api.project(238222);
            assertEquals("Just Enough Items", project.path("name").asString());
            assertEquals("<p>Hello</p>", project.path("description").asString());
            assertEquals("https://www.curseforge.com/minecraft/mc-mods/jei", project.path("links").path("websiteUrl").asString());
            assertTrue(project.path("screenshots").isArray());
            assertTrue(requests.contains("/mods/238222/description"));
            assertThrows(IllegalArgumentException.class, () -> api.project(0));
            api.project(238222);
            assertEquals(1, requests.stream().filter("/mods/238222"::equals).count());
        } finally {
            server.stop(0);
        }
    }

    /**
     * The files of a project come trimmed, with the total count.
     *
     * @throws Exception if the server or the client fails
     */
    @Test
    void loadsFiles() throws Exception {
        HttpServer server = server();
        try {
            CurseforgeApi api = new CurseforgeApi("http://127.0.0.1:" + server.getAddress().getPort(), () -> "secret");
            JsonNode files = api.files(238222, 0);
            assertEquals(61, files.path("totalCount").asInt());
            assertEquals("JEI 1.0", files.path("files").path(0).path("displayName").asString());
            assertEquals(2, files.path("files").path(0).path("releaseType").asInt());
            assertEquals("Forge", files.path("files").path(0).path("gameVersions").path(1).asString());
            assertTrue(requests.contains("/mods/238222/files?index=0&pageSize=50"));
            assertThrows(IllegalArgumentException.class, () -> api.files(238222, -1));
        } finally {
            server.stop(0);
        }
    }

    /** Without an API key nothing is sent. */
    @Test
    void needsApiKey() {
        CurseforgeApi api = new CurseforgeApi("http://127.0.0.1:1", () -> "");
        CurseforgeApi.CurseforgeException failure = assertThrows(CurseforgeApi.CurseforgeException.class, api::versions);
        assertEquals(401, failure.status());
    }

    /** Values outside their range are refused before a request is made. */
    @Test
    void checksValues() {
        assertThrows(IllegalArgumentException.class, () -> new CurseforgeApi.Search("x", 6, null, null, null, 13, true, 0, 24));
        assertThrows(IllegalArgumentException.class, () -> new CurseforgeApi.Search("x", 6, null, null, null, null, true, 0, 51));
        assertThrows(IllegalArgumentException.class, () -> new CurseforgeApi.Search("x", 6, null, null, null, null, true, 9_990, 24));
        assertThrows(IllegalArgumentException.class, () -> new CurseforgeApi.Search("x".repeat(129), 6, null, null, null, null, true, 0, 24));
        assertThrows(IllegalArgumentException.class, () -> new CurseforgeApi.Search("x", 0, null, null, null, null, true, 0, 24));
        new CurseforgeApi.Search(null, null, null, null, null, null, true, 0, 50);
    }
}

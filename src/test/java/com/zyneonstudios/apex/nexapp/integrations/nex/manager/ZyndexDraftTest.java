package com.zyneonstudios.apex.nexapp.integrations.nex.manager;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.zyneonstudios.apex.nexapp.utils.Json;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the draft of a Zyndex against a small fake of the GitHub API.
 */
class ZyndexDraftTest {

    /** A folder for packs. */
    @TempDir
    Path folder;

    /** The fake GitHub. */
    private HttpServer server;

    /** The files of the branch, by path. */
    private final Map<String, byte[]> files = new HashMap<>();

    /** The commit the branch points to. */
    private String head = "c0";

    /** The trees that were written. */
    private final List<JsonNode> trees = new ArrayList<>();

    /** The blobs that were written, by sha. */
    private final Map<String, byte[]> blobs = new HashMap<>();

    /** The uploaded release files, by name. */
    private final Map<String, Long> assets = new HashMap<>();

    /** The created releases, by tag. */
    private final Map<String, Long> releases = new HashMap<>();

    /** The connection of the tests. */
    private final ZyndexConnections.Connection connection = new ZyndexConnections.Connection("00000001", "owner", "repo", "main", "zyndex",
            "https://owner.github.io/repo/zyndex/");

    /**
     * Starts the fake GitHub with an index of one project.
     *
     * @throws IOException if the server can't start
     */
    @BeforeEach
    void start() throws IOException {
        ObjectNode index = Json.object().put("formatVersion", 2).put("id", "test").put("title", "Test").put("owner", "Owner");
        index.putArray("resources").addObject().put("id", "old").put("project", "projects/old.json");
        files.put("zyndex/index.json", Json.mapper().writeValueAsBytes(index));
        ObjectNode project = Json.object().put("formatVersion", 2).put("id", "old").put("title", "Old").put("type", "MOD_PACK");
        project.putArray("versions");
        files.put("zyndex/projects/old.json", Json.mapper().writeValueAsBytes(project));
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    /**
     * Stops the fake GitHub.
     */
    @AfterEach
    void stop() {
        server.stop(0);
    }

    /**
     * Answers a request like GitHub.
     *
     * @param exchange the request
     * @throws IOException if the answer can't be sent
     */
    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        byte[] body = exchange.getRequestBody().readAllBytes();
        assertEquals("Bearer secret", exchange.getRequestHeaders().getFirst("Authorization"));
        String prefix = "/repos/owner/repo";
        Object answer = null;
        if (path.equals(prefix + "/git/ref/heads/main")) {
            answer = Json.object().set("object", Json.object().put("sha", head));
        } else if (path.startsWith(prefix + "/contents/")) {
            byte[] file = files.get(path.substring((prefix + "/contents/").length()));
            if (file != null) answer = file;
        } else if (path.startsWith(prefix + "/git/commits/") && method.equals("GET")) {
            answer = Json.object().set("tree", Json.object().put("sha", "t-" + head));
        } else if (path.equals(prefix + "/git/blobs")) {
            String sha = "b" + blobs.size();
            blobs.put(sha, Base64.getDecoder().decode(Json.mapper().readTree(body).path("content").asString()));
            answer = Json.object().put("sha", sha);
        } else if (path.equals(prefix + "/git/trees")) {
            trees.add(Json.mapper().readTree(body));
            answer = Json.object().put("sha", "t" + trees.size());
        } else if (path.equals(prefix + "/git/commits")) {
            answer = Json.object().put("sha", "c" + trees.size());
        } else if (path.equals(prefix + "/git/refs/heads/main") && method.equals("PATCH")) {
            head = Json.mapper().readTree(body).path("sha").asString();
            answer = Json.object();
        } else if (path.startsWith(prefix + "/releases/tags/")) {
            Long id = releases.get(path.substring((prefix + "/releases/tags/").length()));
            if (id != null) answer = Json.object().put("id", id).set("assets", Json.array());
        } else if (path.equals(prefix + "/releases") && method.equals("POST")) {
            long id = releases.size() + 1;
            releases.put(Json.mapper().readTree(body).path("tag_name").asString(), id);
            answer = Json.object().put("id", id).set("assets", Json.array());
        } else if (path.matches(prefix + "/releases/\\d+/assets")) {
            String name = exchange.getRequestURI().getQuery().replace("name=", "");
            assets.put(name, (long) body.length);
            answer = Json.object().put("size", body.length);
        }
        byte[] bytes = answer == null ? "{\"message\":\"Not Found\"}".getBytes(StandardCharsets.UTF_8)
                : answer instanceof byte[] raw ? raw : Json.mapper().writeValueAsBytes(answer);
        exchange.sendResponseHeaders(answer == null ? 404 : 200, bytes.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(bytes);
        }
    }

    /**
     * @return a client for the fake GitHub
     */
    private GitHubClient client() {
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        return new GitHubClient("secret", base, base, HttpClient.newHttpClient());
    }

    /**
     * @param name      the file name
     * @param version   the pack version
     * @param minecraft the Minecraft version
     * @return a small {@code .nexpack} with an icon
     * @throws IOException if it can't be written
     */
    private Path pack(String name, String version, String minecraft) throws IOException {
        Path file = folder.resolve(name);
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
            zip.putNextEntry(new ZipEntry("nexpack.json"));
            ObjectNode index = Json.object().put("format", 1).put("name", "Pack " + minecraft).put("version", version).put("minecraft", minecraft)
                    .put("loader", "FABRIC").put("loaderVersion", "0.20.1").put("summary", "A pack").put("owner", "Me");
            index.putObject("metadata").put("description", "Long text").put("environment", "CLIENT_ONLY");
            zip.write(Json.mapper().writeValueAsBytes(index));
            zip.putNextEntry(new ZipEntry("overrides/nexStyle/icon.png"));
            zip.write(new byte[]{1, 2, 3});
        }
        return file;
    }

    /**
     * Loads the index, adds a new project from a pack, changes and removes projects and publishes everything with one
     * commit after uploading the pack.
     *
     * @throws Exception if the test fails
     */
    @Test
    void publishesWithOneCommit() throws Exception {
        ZyndexDraft draft = ZyndexDraft.load(connection, client(), () -> 1_000_000L);
        assertFalse(draft.dirty());
        assertEquals(1, draft.state().path("projects").size());
        String version = draft.addVersion("essential", "Essential+", pack("a.nexpack", "2.7.0", "26.4.1"), "release", "First");
        assertEquals("2.7.0-26.4.1-fabric", version);
        assertThrows(IllegalArgumentException.class, () -> draft.addVersion("essential", null, pack("b.nexpack", "2.7.0", "26.4.1"), "release", ""));
        draft.saveProject(Json.object().put("id", "essential").put("hidden", true).put("summary", "FPS"));
        assertThrows(IllegalArgumentException.class, () -> draft.saveProject(Json.object().put("id", "essential").put("slug", "old")));
        draft.removeProject("old");
        assertTrue(draft.dirty());
        ZyndexDraft.Published published = draft.publish("Publish");
        assertEquals(1, published.uploaded());
        assertNotNull(assets.get("essential-2.7.0-26.4.1.nexpack"));
        assertNotNull(releases.get("essential-2.7.0-26.4.1"));
        assertEquals(published.commit(), head);
        assertFalse(draft.dirty());
        JsonNode tree = trees.getFirst();
        assertEquals("t-c0", tree.path("base_tree").asString());
        Map<String, JsonNode> entries = new HashMap<>();
        tree.path("tree").forEach(entry -> entries.put(entry.path("path").asString(), entry.path("sha")));
        assertTrue(entries.get("zyndex/projects/old.json").isNull());
        assertNotNull(entries.get("zyndex/projects/essential.json"));
        assertNotNull(entries.get("zyndex/images/essential/icon.png"));
        JsonNode index = Json.mapper().readTree(blobs.get(entries.get("zyndex/index.json").asString()));
        assertEquals(1, index.path("resources").size());
        JsonNode resource = index.path("resources").get(0);
        assertEquals("essential", resource.path("id").asString());
        assertTrue(resource.path("hidden").asBoolean());
        assertEquals("2.7.0", resource.path("latestVersion").asString());
        assertEquals("26.4.1", resource.path("gameVersions").get(0).asString());
        assertEquals("https://owner.github.io/repo/zyndex/images/essential/icon.png", resource.path("style").path("iconUrl").asString());
        JsonNode project = Json.mapper().readTree(blobs.get(entries.get("zyndex/projects/essential.json").asString()));
        assertEquals("https://github.com/owner/repo/releases/download/essential-2.7.0-26.4.1/essential-2.7.0-26.4.1.nexpack",
                project.path("versions").get(0).path("downloadUrl").asString());
    }

    /**
     * A publish is refused if the branch moved on since the index was loaded.
     *
     * @throws Exception if the test fails
     */
    @Test
    void refusesAChangedBranch() throws Exception {
        ZyndexDraft draft = ZyndexDraft.load(connection, client(), System::currentTimeMillis);
        draft.saveProject(Json.object().put("id", "old").put("title", "New"));
        head = "c9";
        GitHubClient.GitHubException error = assertThrows(GitHubClient.GitHubException.class, () -> draft.publish(""));
        assertEquals(409, error.status());
        assertTrue(trees.isEmpty());
    }
}

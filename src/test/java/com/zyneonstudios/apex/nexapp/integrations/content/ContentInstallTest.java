package com.zyneonstudios.apex.nexapp.integrations.content;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.zyneonstudios.apex.nexapp.integrations.modrinth.ModrinthApi;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import com.zyneonstudios.apex.nexapp.utils.Json;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks installing content from Modrinth: dependencies, installing again, changing the version and failed downloads.
 * A fake Modrinth serves the versions and their files.
 */
class ContentInstallTest {

    /** A temporary folder per test. */
    @TempDir
    Path folder;

    /** The fake Modrinth. */
    private HttpServer server;

    /** The versions the fake Modrinth knows, by id. */
    private final Map<String, ObjectNode> versions = new LinkedHashMap<>();

    /** The files the fake Modrinth serves, by file name. */
    private final Map<String, byte[]> files = new LinkedHashMap<>();

    /** The base address of the fake Modrinth. */
    private String base;

    /** The instance the content is installed into. */
    private LocalInstance instance;

    /** The manager under test. */
    private ContentManager manager;

    /**
     * Starts the fake Modrinth and creates a Fabric instance.
     *
     * @throws IOException if the server or the instance can't be created
     */
    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::answer);
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        ContentPlatforms.modrinth(new ModrinthApi(base, "test"));
        LocalInstances instances = new LocalInstances(folder.resolve("instanceFolders.json"), () -> folder.resolve("games"));
        instance = instances.create("Test", "1.0", "1.21.4", ModLoader.FABRIC, "0.16.9");
        manager = new ContentManager(new ContentCache(folder.resolve("cache")));
    }

    /** Stops the fake Modrinth. */
    @AfterEach
    void stop() {
        server.stop(0);
    }

    /**
     * Answers like Modrinth: single versions, the versions of a project, versions by file hash, projects, teams and
     * the files themselves.
     *
     * @param exchange the request
     * @throws IOException if the answer can't be sent
     */
    private void answer(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        byte[] body;
        if (path.startsWith("/files/")) {
            body = files.getOrDefault(path.substring("/files/".length()), new byte[0]);
        } else if (path.startsWith("/version/")) {
            body = Json.mapper().writeValueAsBytes(versions.getOrDefault(path.substring("/version/".length()), Json.object()));
        } else if (path.startsWith("/project/") && path.endsWith("/version")) {
            String project = path.substring("/project/".length(), path.length() - "/version".length());
            ArrayNode list = Json.mapper().createArrayNode();
            versions.values().stream().filter(version -> version.path("project_id").asString().equals(project)).forEach(list::add);
            body = Json.mapper().writeValueAsBytes(list);
        } else if (path.equals("/version_files")) {
            JsonNode request = Json.mapper().readTree(exchange.getRequestBody());
            ObjectNode result = Json.object();
            for (JsonNode hash : request.path("hashes")) {
                for (ObjectNode version : versions.values()) {
                    if (version.path("files").get(0).path("hashes").path("sha1").asString().equals(hash.asString())) {
                        result.set(hash.asString(), version);
                    }
                }
            }
            body = Json.mapper().writeValueAsBytes(result);
        } else if (path.equals("/projects")) {
            String query = java.net.URLDecoder.decode(exchange.getRequestURI().getRawQuery(), StandardCharsets.UTF_8);
            ArrayNode list = Json.mapper().createArrayNode();
            for (JsonNode id : Json.mapper().readTree(query.substring(query.indexOf('=') + 1))) {
                list.addObject().put("id", id.asString()).put("slug", id.asString().toLowerCase()).put("title", "Project " + id.asString())
                        .put("project_type", "mod").put("team", "T");
            }
            body = Json.mapper().writeValueAsBytes(list);
        } else if (path.equals("/teams")) {
            body = "[[]]".getBytes(StandardCharsets.UTF_8);
        } else {
            body = "{}".getBytes(StandardCharsets.UTF_8);
        }
        exchange.sendResponseHeaders(200, body.length == 0 ? -1 : body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    /**
     * @param bytes some bytes
     * @return their SHA-1 as lowercase hex
     * @throws NoSuchAlgorithmException never, every JVM has SHA-1
     */
    private static String sha1(byte[] bytes) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes));
    }

    /**
     * Adds a version with one file to the fake Modrinth.
     *
     * @param id           the version
     * @param project      its project
     * @param type         release, beta or alpha
     * @param fileName     the name of its file
     * @param dependencies the required dependencies, project ids
     * @return the version, to change it further
     * @throws NoSuchAlgorithmException never
     */
    private ObjectNode version(String id, String project, String type, String fileName, String... dependencies) throws NoSuchAlgorithmException {
        byte[] content = (project + " " + id).getBytes(StandardCharsets.UTF_8);
        files.put(fileName, content);
        ObjectNode version = Json.object();
        version.put("id", id);
        version.put("project_id", project);
        version.put("version_number", id);
        version.put("version_type", type);
        version.put("date_published", "2026-01-01T00:00:00Z");
        ObjectNode file = version.putArray("files").addObject();
        file.put("filename", fileName);
        file.put("url", base + "/files/" + fileName);
        file.put("primary", true);
        file.put("size", content.length);
        file.putObject("hashes").put("sha1", sha1(content));
        ArrayNode list = version.putArray("dependencies");
        for (String dependency : dependencies) list.addObject().put("project_id", dependency).put("dependency_type", "required");
        list.addObject().put("project_id", "OPTIONAL").put("dependency_type", "optional");
        versions.put(id, version);
        return version;
    }

    /**
     * @return the names of the files in the mods folder
     * @throws IOException if it can't be listed
     */
    private List<String> mods() throws IOException {
        try (Stream<Path> paths = Files.list(ContentManager.folder(instance, ContentKind.MODS))) {
            return paths.map(path -> path.getFileName().toString()).sorted().toList();
        }
    }

    /**
     * Installing a project takes the newest release that fits and its required dependencies, not the optional ones.
     * Installing it again skips it.
     *
     * @throws Exception if the install fails
     */
    @Test
    void installsWithDependencies() throws Exception {
        version("V2B", "P1", "beta", "mod-2.0-beta.jar", "P2");
        version("V1", "P1", "release", "mod-1.0.jar", "P2");
        version("D1", "P2", "release", "dep-1.0.jar");
        version("O1", "OPTIONAL", "release", "optional.jar");
        ContentManager.Installed installed = manager.install(instance, ContentKind.MODS, ContentPlatforms.MODRINTH, "P1", null, false);
        assertEquals(List.of("mod-1.0.jar", "dep-1.0.jar"), installed.files());
        assertEquals(List.of("dep-1.0.jar", "mod-1.0.jar"), mods());
        assertEquals("P1 V1", Files.readString(ContentManager.folder(instance, ContentKind.MODS).resolve("mod-1.0.jar")));

        ContentManager.Installed again = manager.install(instance, ContentKind.MODS, ContentPlatforms.MODRINTH, "P1", null, false);
        assertEquals(List.of(), again.files());
        assertEquals(List.of("P1"), again.skipped());
        assertEquals(List.of("dep-1.0.jar", "mod-1.0.jar"), mods());
    }

    /**
     * Installing again with another version replaces the file of the project, the installed dependency stays as it is.
     *
     * @throws Exception if the install fails
     */
    @Test
    void reinstallReplacesTheFile() throws Exception {
        version("V1", "P1", "release", "mod-1.0.jar", "P2");
        version("V2", "P1", "release", "mod-2.0.jar", "P2");
        version("D1", "P2", "release", "dep-1.0.jar");
        manager.install(instance, ContentKind.MODS, ContentPlatforms.MODRINTH, "P1", "V1", false);
        Path dependency = ContentManager.folder(instance, ContentKind.MODS).resolve("dep-1.0.jar");
        Files.writeString(dependency, "P2 D1");
        ContentManager.Installed installed = manager.install(instance, ContentKind.MODS, ContentPlatforms.MODRINTH, "P1", "V2", true);
        assertEquals(List.of("mod-2.0.jar"), installed.files());
        assertEquals(List.of("P2"), installed.skipped());
        assertEquals(List.of("dep-1.0.jar", "mod-2.0.jar"), mods());
    }

    /**
     * Changing the version of a disabled file keeps it disabled and removes the old file.
     *
     * @throws Exception if the change fails
     */
    @Test
    void changingTheVersionKeepsAFileDisabled() throws Exception {
        version("V1", "P1", "release", "mod-1.0.jar");
        version("V2", "P1", "release", "mod-2.0.jar");
        manager.install(instance, ContentKind.MODS, ContentPlatforms.MODRINTH, "P1", "V1", false);
        String disabled = manager.setEnabled(instance, ContentKind.MODS, "mod-1.0.jar", false);
        assertEquals("mod-1.0.jar" + ContentKind.DISABLED_SUFFIX, disabled);
        String changed = manager.setVersion(instance, ContentKind.MODS, disabled, ContentPlatforms.MODRINTH, "P1", "V2");
        assertEquals("mod-2.0.jar" + ContentKind.DISABLED_SUFFIX, changed);
        assertEquals(List.of("mod-2.0.jar" + ContentKind.DISABLED_SUFFIX), mods());
    }

    /**
     * A download that doesn't match its checksum is refused: the old file stays and nothing is left in the staging
     * folder.
     *
     * @throws Exception if the setup fails
     */
    @Test
    void refusesAWrongChecksum() throws Exception {
        version("V1", "P1", "release", "mod-1.0.jar");
        ObjectNode broken = version("V2", "P1", "release", "mod-2.0.jar");
        ((ObjectNode) broken.path("files").get(0).path("hashes")).put("sha1", "0".repeat(40));
        manager.install(instance, ContentKind.MODS, ContentPlatforms.MODRINTH, "P1", "V1", false);
        assertThrows(IOException.class, () -> manager.setVersion(instance, ContentKind.MODS, "mod-1.0.jar", ContentPlatforms.MODRINTH, "P1", "V2"));
        assertEquals(List.of("mod-1.0.jar"), mods());
        Path staging = LocalInstances.dataFolder(instance.directory()).resolve("downloads");
        try (Stream<Path> left = Files.list(staging)) {
            assertEquals(0, left.count());
        }
    }

    /**
     * A file name from the platform that would leave the folder or hide the file is refused before anything is
     * downloaded.
     *
     * @throws Exception if the setup fails
     */
    @Test
    void refusesUnsafeFileNames() throws Exception {
        version("V1", "P1", "release", "../escape.jar");
        version("V2", "P2", "release", ".hidden.jar");
        assertThrows(IOException.class, () -> manager.install(instance, ContentKind.MODS, ContentPlatforms.MODRINTH, "P1", "V1", false));
        assertThrows(IOException.class, () -> manager.install(instance, ContentKind.MODS, ContentPlatforms.MODRINTH, "P2", "V2", false));
        assertFalse(Files.exists(ContentManager.folder(instance, ContentKind.MODS).resolveSibling("escape.jar")));
        assertTrue(mods().isEmpty());
    }

    /**
     * A version of another project is refused, so a wrong id never replaces a file with something else.
     *
     * @throws Exception if the setup fails
     */
    @Test
    void refusesAVersionOfAnotherProject() throws Exception {
        version("V1", "P1", "release", "mod-1.0.jar");
        version("X1", "OTHER", "release", "other.jar");
        manager.install(instance, ContentKind.MODS, ContentPlatforms.MODRINTH, "P1", "V1", false);
        assertThrows(IllegalStateException.class, () -> manager.setVersion(instance, ContentKind.MODS, "mod-1.0.jar", ContentPlatforms.MODRINTH, "P1", "X1"));
        assertEquals(List.of("mod-1.0.jar"), mods());
    }
}

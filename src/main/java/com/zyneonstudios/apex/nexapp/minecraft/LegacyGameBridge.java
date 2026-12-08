package com.zyneonstudios.apex.nexapp.minecraft;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import tools.jackson.databind.node.ObjectNode;

/** Per-game loopback service for legacy public textures and authenticated client joins. */
final class LegacyGameBridge implements AutoCloseable {

    /** Public profile lookup endpoint. */
    private static final String PROFILES = "https://api.mojang.com/users/profiles/minecraft/";

    /** Official session profile endpoint. */
    private static final String SESSION = "https://sessionserver.mojang.com/session/minecraft/";

    /** Maximum public image size. */
    private static final int MAX_IMAGE = 1024 * 1024;

    /** Dedicated HTTPS client, which never follows redirects or uses a game-provided proxy. */
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .proxy(HttpClient.Builder.NO_PROXY).followRedirects(HttpClient.Redirect.NEVER).build();

    /** Local-only server. */
    private final HttpServer server;

    /** Thread executor for incoming requests. */
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    /** Unguessable capability prefix unique to this game. */
    private final String prefix = "/" + UUID.randomUUID().toString().replace("-", "") + "/";

    /** Opaque session placeholder used by old clients instead of a real access token in HTTP URLs. */
    private final String opaqueSession;

    /** Authenticated account kept only in the launcher. */
    private final MinecraftSession session;

    /** Whether the service has already been stopped. */
    private final AtomicBoolean closed = new AtomicBoolean();

    /** Installed audio assets exposed by the original resource listing protocol. */
    private final LegacyResourceIndex resources;

    /** Cached public textures for this game. */
    private final Map<String, CachedTextures> cache = new ConcurrentHashMap<>();

    /**
     * Public images and cache expiry.
     *
     * @param skin classic skin, possibly null
     * @param cape cape, possibly null
     * @param expires cache expiry in milliseconds
     */
    private record CachedTextures(byte[] skin, byte[] cape, long expires) {}

    /**
     * Starts the isolated service.
     *
     * @param session the actual Minecraft session
     * @throws IOException if the local listener cannot be opened
     */
    LegacyGameBridge(MinecraftSession session) throws IOException {
        this(session, LegacyResourceIndex.EMPTY);
    }

    /**
     * Starts the isolated service with an optional old resource index.
     *
     * @param session the actual Minecraft session
     * @param resources installed official audio assets
     * @throws IOException if the local listener cannot be opened
     */
    LegacyGameBridge(MinecraftSession session, LegacyResourceIndex resources) throws IOException {
        this.session = session;
        this.resources = resources;
        opaqueSession = "token:" + UUID.randomUUID().toString().replace("-", "") + ":" + session.uuid();
        server = HttpServer.create(new InetSocketAddress(InetAddress.ofLiteral("127.0.0.1"), 0), 8);
        server.setExecutor(executor);
        server.createContext(prefix, this::handle);
        server.start();
    }

    /** @return the local base URL for patched constants */
    String base() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + prefix;
    }

    /** @return the local session placeholder shown to the legacy game */
    String opaqueSession() {
        return opaqueSession;
    }

    /**
     * Accepts only known read-only texture paths and the narrowly scoped client join request.
     *
     * @param exchange the local request
     * @throws IOException if sending the response fails
     */
    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String expectedHost = "127.0.0.1:" + server.getAddress().getPort();
            if (!exchange.getRemoteAddress().getAddress().isLoopbackAddress()
                    || !expectedHost.equals(exchange.getRequestHeaders().getFirst("Host"))
                    || exchange.getRequestHeaders().containsKey("Origin")
                    || !"GET".equals(exchange.getRequestMethod())) {
                send(exchange, 403, "text/plain", new byte[0]);
                return;
            }
            String path = exchange.getRequestURI().getPath().substring(prefix.length());
            if ("join".equals(path)) {
                boolean joined = join(exchange.getRequestURI().getRawQuery());
                send(exchange, 200, "text/plain", (joined ? "OK" : "Bad login").getBytes(StandardCharsets.US_ASCII));
                return;
            }
            if (path.startsWith("resources/") && exchange.getRequestURI().getRawQuery() == null) {
                if ("resources/".equals(path)) {
                    send(exchange, 200, "text/plain; charset=US-ASCII", resources.listing());
                } else {
                    LegacyResourceIndex.Resource resource = resources.resource(path.substring("resources/".length()));
                    if (resource == null) {
                        send(exchange, 404, "text/plain", new byte[0]);
                    } else {
                        exchange.getResponseHeaders().set("Content-Type", path.endsWith(".ogg") ? "audio/ogg" : "application/octet-stream");
                        exchange.getResponseHeaders().set("Cache-Control", "no-store");
                        exchange.sendResponseHeaders(200, resource.size());
                        Files.copy(resource.file(), exchange.getResponseBody());
                    }
                }
                return;
            }
            boolean skin = path.matches("skin/[A-Za-z0-9_]{1,16}\\.png");
            boolean cape = path.matches("cape/[A-Za-z0-9_]{1,16}(?:\\.png)?");
            if ((!skin && !cape) || exchange.getRequestURI().getRawQuery() != null) {
                send(exchange, 404, "text/plain", new byte[0]);
                return;
            }
            String name = path.substring(path.indexOf('/') + 1);
            if (name.endsWith(".png")) name = name.substring(0, name.length() - 4);
            CachedTextures textures = textures(name);
            byte[] png = skin ? textures.skin() : textures.cape();
            send(exchange, png == null ? 404 : 200, "image/png", png == null ? new byte[0] : png);
        }
    }

    /**
     * Resolves a public player profile using only official HTTPS endpoints.
     *
     * @param name validated Minecraft username
     * @return cached public skin and cape
     */
    private CachedTextures textures(String name) {
        String key = name.toLowerCase(Locale.ROOT);
        CachedTextures previous = cache.get(key);
        long now = System.currentTimeMillis();
        if (previous != null && previous.expires() > now) return previous;
        byte[] skin = null;
        byte[] cape = null;
        try {
            String id = Nodes.text(Downloader.json(PROFILES + name), "id");
            if (id != null && id.matches("[0-9a-fA-F]{32}")) {
                JsonNode profile = Downloader.json(SESSION + "profile/" + id);
                for (JsonNode property : Nodes.array(profile, "properties")) {
                    if (!"textures".equals(Nodes.text(property, "name"))) continue;
                    String value = Nodes.text(property, "value");
                    if (value == null || value.length() > 64 * 1024) continue;
                    JsonNode payload = Nodes.parse(new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8), "texture payload");
                    JsonNode entries = payload.path("textures");
                    skin = image(Nodes.text(entries.path("SKIN"), "url"));
                    if (skin != null) skin = LegacySkinPng.classic(skin);
                    cape = image(Nodes.text(entries.path("CAPE"), "url"));
                    break;
                }
            }
        } catch (Exception ignored) {
            if (ignored instanceof InterruptedException) Thread.currentThread().interrupt();
        }
        CachedTextures result = new CachedTextures(skin, cape, now + (skin != null || cape != null ? 600_000 : 60_000));
        if (cache.size() >= 256) cache.clear();
        cache.put(key, result);
        return result;
    }

    /**
     * Downloads a bounded PNG only from Mojang's texture host.
     *
     * @param url the public texture URL in the profile
     * @return image bytes or null
     * @throws IOException if reading fails
     * @throws InterruptedException if interrupted
     */
    private static byte[] image(String url) throws IOException, InterruptedException {
        if (url == null) return null;
        URI uri = URI.create(url);
        if (!"textures.minecraft.net".equalsIgnoreCase(uri.getHost())
                || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                || uri.getUserInfo() != null || uri.getPort() != -1 || uri.getQuery() != null || uri.getFragment() != null
                || !uri.getPath().matches("/texture/[0-9a-fA-F]{32,128}")) {
            return null;
        }
        HttpResponse<InputStream> response = HTTP.send(HttpRequest.newBuilder(URI.create("https://textures.minecraft.net" + uri.getPath()))
                .timeout(Duration.ofSeconds(15)).GET().build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            if (response.statusCode() != 200) return null;
            byte[] data = body.readNBytes(MAX_IMAGE + 1);
            return data.length <= MAX_IMAGE ? data : null;
        }
    }

    /**
     * Translates a legacy client join to a real official HTTPS session join. A local opaque session is required,
     * and success is reported only when Mojang accepts the authenticated request.
     *
     * @param query the legacy query, never logged
     * @return whether the official session server accepted the join
     */
    private boolean join(String query) {
        if (query == null || query.length() > 2048 || session.accessToken().isBlank() || "0".equals(session.accessToken())
                || !session.uuid().matches("[0-9a-fA-F]{32}")) {
            return false;
        }
        try {
            Map<String, String> values = new HashMap<>();
            for (String pair : query.split("&")) {
                int separator = pair.indexOf('=');
                if (separator < 0) return false;
                String key = URLDecoder.decode(pair.substring(0, separator), StandardCharsets.UTF_8);
                String value = URLDecoder.decode(pair.substring(separator + 1), StandardCharsets.UTF_8);
                if (values.putIfAbsent(key, value) != null) return false;
            }
            String supplied = values.get("sessionId");
            String serverId = values.get("serverId");
            if (values.size() != 3 || !session.username().equals(values.get("user")) || supplied == null
                    || !MessageDigest.isEqual(opaqueSession.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8))
                    || serverId == null || !serverId.matches("[\\x21-\\x7e]{1,128}")) {
                return false;
            }
            ObjectNode body = Json.object();
            body.put("accessToken", session.accessToken());
            body.put("selectedProfile", session.uuid());
            body.put("serverId", serverId);
            HttpResponse<Void> response = HTTP.send(HttpRequest.newBuilder(URI.create(SESSION + "join"))
                    .timeout(Duration.ofSeconds(15)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(), HttpResponse.BodyHandlers.discarding());
            return response.statusCode() == 204;
        } catch (Exception ignored) {
            if (ignored instanceof InterruptedException) Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Sends a bounded response without exposing credentials or caching local capabilities.
     *
     * @param exchange request
     * @param status HTTP status
     * @param type content type
     * @param bytes response body
     * @throws IOException if sending fails
     */
    private static void send(HttpExchange exchange, int status, String type, byte[] bytes) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) exchange.getResponseBody().write(bytes);
    }

    /**
     * Removes both local capability values from output, including URL-encoded forms of the session.
     *
     * @param text text to redact
     * @return text safe for logging
     */
    String redact(String text) {
        return text.replace(opaqueSession, "***")
                .replace(opaqueSession.split(":")[1], "***")
                .replace(prefix, "/***/");
    }

    /** Stops the listener when the game ends. */
    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        server.stop(0);
        executor.shutdownNow();
        cache.clear();
    }
}

package com.zyneonstudios.apex.nexapp.server;

import com.zyneonstudios.apex.nexapp.metrics.Metrics;
import io.avaje.webview.WebviewAsset;
import io.avaje.webview.WebviewAssetRequest;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

/**
 * The bundled frontend ({@code static/} on the classpath) as responses for the app scheme of the webview. Every response carries the {@link ContentSecurityPolicy}. Unknown paths without a file
 * extension get the {@code index.html}, so the router of the single page application can handle them; missing files
 * are answered with {@code 404}. Paths below {@link LocalFiles#PREFIX} are pictures of the instances, see {@link LocalFiles}.
 */
public final class FrontendAssets {

    /** The scheme of the frontend in the native windows, for example {@code nex://localhost/}. */
    public static final String SCHEME = "nex";

    /** The folder of the frontend on the classpath. */
    private static final String ROOT = "static/";

    /** The page of the single page application. */
    private static final String INDEX = "index.html";

    /** The content types by file extension. */
    private static final Map<String, String> CONTENT_TYPES = Map.ofEntries(
            Map.entry("html", "text/html; charset=utf-8"),
            Map.entry("js", "text/javascript; charset=utf-8"),
            Map.entry("mjs", "text/javascript; charset=utf-8"),
            Map.entry("css", "text/css; charset=utf-8"),
            Map.entry("json", "application/json"),
            Map.entry("map", "application/json"),
            Map.entry("txt", "text/plain; charset=utf-8"),
            Map.entry("svg", "image/svg+xml"),
            Map.entry("png", "image/png"),
            Map.entry("jpg", "image/jpeg"),
            Map.entry("jpeg", "image/jpeg"),
            Map.entry("gif", "image/gif"),
            Map.entry("webp", "image/webp"),
            Map.entry("avif", "image/avif"),
            Map.entry("ico", "image/x-icon"),
            Map.entry("woff", "font/woff"),
            Map.entry("woff2", "font/woff2"),
            Map.entry("ttf", "font/ttf"),
            Map.entry("otf", "font/otf"),
            Map.entry("eot", "application/vnd.ms-fontobject"),
            Map.entry("wasm", "application/wasm"),
            Map.entry("mp3", "audio/mpeg"),
            Map.entry("ogg", "audio/ogg"),
            Map.entry("wav", "audio/wav"),
            Map.entry("mp4", "video/mp4"),
            Map.entry("webm", "video/webm")
    );

    /** Not instantiable. */
    private FrontendAssets() {
    }

    /**
     * Answers a request of the app scheme. Only {@code GET} and {@code HEAD} are allowed.
     *
     * @param request the request
     * @return the response
     * @throws IOException if a file couldn't be read
     */
    public static WebviewAsset handle(WebviewAssetRequest request) throws IOException {
        Metrics.get().mark("firstAssetRequest");
        if (!"GET".equals(request.method()) && !"HEAD".equals(request.method())) {
            return response(405, "text/plain", new byte[0], false);
        }
        String path = decode(request.path());
        if (LocalFiles.handles(path)) {
            return LocalFiles.load(path, request.uri());
        }
        return load(path);
    }

    /**
     * Decodes percent escapes like {@code %20}, which some platforms (WebKitGTK on Linux) leave in the request path
     * while others already decode them. A {@code +} stays a plus sign. The path is decoded before it is validated, so
     * escaped path traversal is rejected as well.
     *
     * @param path the request path
     * @return the decoded path, the unchanged path if it has no or invalid escapes
     */
    static String decode(String path) {
        if (path == null || path.indexOf('%') < 0) {
            return path;
        }
        try {
            return URLDecoder.decode(path.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return path;
        }
    }

    /**
     * Loads the file of a decoded request path.
     *
     * @param path the decoded path, starting with {@code /}
     * @return the response: the file, the {@code index.html} for routes, {@code 400} for invalid paths or
     * {@code 404} for missing files
     * @throws IOException if the file couldn't be read
     */
    public static WebviewAsset load(String path) throws IOException {
        String relative = normalize(path);
        if (relative == null) {
            return response(400, "text/plain", new byte[0], false);
        }
        String name = relative.substring(relative.lastIndexOf('/') + 1);
        String file = relative;
        if (name.isEmpty() || name.indexOf('.') < 0) {
            file = INDEX;
        }
        URL resource = resource(file);
        if (resource == null) {
            return response(404, "text/plain", new byte[0], false);
        }
        byte[] body;
        try (InputStream input = resource.openStream()) {
            body = input.readAllBytes();
        }
        return response(200, contentType(file), body, file.startsWith("assets/"));
    }

    /**
     * Builds a response with the security and cache headers.
     *
     * @param status      the HTTP status
     * @param contentType the content type
     * @param body        the content
     * @param immutable   {@code true} for files that never change under their address (the bundled assets with content
 *                    hash, local files with their version), which may be cached for a year
     * @return the response
     */
    static WebviewAsset response(int status, String contentType, byte[] body, boolean immutable) {
        String cacheControl = "no-store, must-revalidate";
        if (immutable) {
            cacheControl = "public, max-age=31536000, immutable";
        }
        Map<String, String> headers = Map.of(
                "Content-Security-Policy", ContentSecurityPolicy.policy(),
                "X-Content-Type-Options", "nosniff",
                "Referrer-Policy", "no-referrer",
                "Cache-Control", cacheControl
        );
        return new WebviewAsset(status, contentType, headers, body);
    }

    /**
     * @param path the path below {@link #ROOT}
     * @return the file on the classpath, {@code null} if it doesn't exist or is a folder
     */
    private static URL resource(String path) {
        URL url = FrontendAssets.class.getClassLoader().getResource(ROOT + path);
        if (url == null) {
            return null;
        }
        if ("file".equals(url.getProtocol())) {
            try {
                if (!Files.isRegularFile(Path.of(url.toURI()))) {
                    return null;
                }
            } catch (URISyntaxException | IllegalArgumentException e) {
                return null;
            }
        }
        return url;
    }

    /**
     * Checks a decoded request path. Only plain relative paths are allowed: no {@code .} or {@code ..} segments, no
     * backslashes, colons or control characters.
     *
     * @param path the decoded path of the request
     * @return the path without leading slash, {@code null} if it isn't allowed
     */
    static String normalize(String path) {
        if (path == null || !path.startsWith("/")) {
            return null;
        }
        String relative = path.substring(1);
        for (int i = 0; i < relative.length(); i++) {
            char c = relative.charAt(i);
            if (c < 0x20 || c == 0x7f || c == '\\' || c == ':') {
                return null;
            }
        }
        for (String segment : relative.split("/", -1)) {
            if (segment.equals(".") || segment.equals("..")) {
                return null;
            }
        }
        return relative;
    }

    /**
     * @param path the path of a file
     * @return its content type by extension, {@code application/octet-stream} if it is unknown
     */
    private static String contentType(String path) {
        int dot = path.lastIndexOf('.');
        if (dot < 0) {
            return "application/octet-stream";
        }
        String extension = path.substring(dot + 1).toLowerCase(Locale.ROOT);
        return CONTENT_TYPES.getOrDefault(extension, "application/octet-stream");
    }
}

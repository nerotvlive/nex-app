package com.zyneonstudios.apex.nexapp.server;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.integrations.content.ScreenshotList;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
import io.avaje.webview.WebviewAsset;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

/**
 * Pictures of the instances for the app scheme, so the page loads them as files instead of {@code data:} text over
 * IPC: {@code /_local/screenshots/<instance>/<file>} (a screenshot of the game) and {@code /_local/style/<instance>/<kind>}
 * (a picture chosen in the app, see {@link LocalInstances#STYLE_KINDS}). The query {@code v} carries the modification
 * time of the file in milliseconds as the page knows it: if it matches the file, the answer may be cached for good,
 * otherwise it must not be cached at all, so a picture that changed in the meantime is never kept under the old
 * version.
 */
public final class LocalFiles {

    /** The path every local file starts with. */
    public static final String PREFIX = "/_local/";

    /** The area of the screenshots. */
    static final String SCREENSHOTS = "screenshots";

    /** The area of the pictures chosen in the app. */
    static final String STYLE = "style";

    /** The largest file that is answered, in bytes. */
    static final long MAX_SIZE = ScreenshotList.MAX_SIZE;

    /** The content types of the pictures by lowercase file extension. */
    private static final Map<String, String> TYPES = Map.of(
            "png", "image/png",
            "jpg", "image/jpeg",
            "jpeg", "image/jpeg",
            "gif", "image/gif",
            "webp", "image/webp");

    /** Finds the file of a request. */
    @FunctionalInterface
    interface Resolver {
        /**
         * @param area     {@link #SCREENSHOTS} or {@link #STYLE}
         * @param instance the id of the instance
         * @param name     the file name of the screenshot or the kind of the picture
         * @return the file, {@code null} if there is none
         * @throws IOException if it can't be found
         * @throws IllegalArgumentException if the name isn't allowed
         */
        Path file(String area, String instance, String name) throws IOException;
    }

    /** Finds the files in the instances of the app. */
    private static final Resolver APP = (area, id, name) -> {
        LocalInstances instances = Main.getNEXApp().getInstances();
        LocalInstance instance = instances.get(id);
        if (instance == null) return null;
        return switch (area) {
            case SCREENSHOTS -> ScreenshotList.file(instance, name);
            case STYLE -> instances.styleImage(id, name);
            default -> null;
        };
    };

    /** Not instantiable. */
    private LocalFiles() {
    }

    /**
     * @param path a decoded request path
     * @return {@code true} if it names a local file
     */
    static boolean handles(String path) {
        return path != null && path.startsWith(PREFIX);
    }

    /**
     * Answers a request for a local file of the instances of the app.
     *
     * @param path the decoded request path, starting with {@link #PREFIX}
     * @param uri  the whole address of the request, for the query
     * @return the response
     * @throws IOException if the file can't be read
     */
    static WebviewAsset load(String path, String uri) throws IOException {
        return load(path, uri, APP);
    }

    /**
     * Answers a request for a local file.
     *
     * @param path     the decoded request path, starting with {@link #PREFIX}
     * @param uri      the whole address of the request, for the query
     * @param resolver finds the file
     * @return the file, {@code 400} for an invalid path, {@code 404} for a missing file and {@code 413} for one above
     * {@link #MAX_SIZE}
     * @throws IOException if the file can't be read
     */
    static WebviewAsset load(String path, String uri, Resolver resolver) throws IOException {
        String relative = FrontendAssets.normalize(path);
        if (relative == null) return FrontendAssets.response(400, "text/plain", new byte[0], false);
        String[] parts = relative.substring(PREFIX.length() - 1).split("/", -1);
        if (parts.length != 3 || parts[1].isEmpty() || parts[2].isEmpty()) return missing();
        Path file;
        try {
            file = resolver.file(parts[0], parts[1], parts[2]);
        } catch (IllegalArgumentException | NoSuchFileException e) {
            return missing();
        }
        if (file == null || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return missing();
        String type = TYPES.get(extension(file));
        if (type == null) return missing();
        if (Files.size(file) > MAX_SIZE) return FrontendAssets.response(413, "text/plain", new byte[0], false);
        String modified = Long.toString(Files.getLastModifiedTime(file).toMillis());
        boolean current = modified.equals(version(uri));
        return FrontendAssets.response(200, type, Files.readAllBytes(file), current);
    }

    /** @return the answer for a file that isn't there */
    private static WebviewAsset missing() {
        return FrontendAssets.response(404, "text/plain", new byte[0], false);
    }

    /**
     * @param file a file
     * @return the lowercase extension of its name, empty without one
     */
    private static String extension(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * @param uri the whole address of a request
     * @return the value of its query parameter {@code v}, {@code null} if it has none
     */
    static String version(String uri) {
        if (uri == null) return null;
        int question = uri.indexOf('?');
        if (question < 0) return null;
        int hash = uri.indexOf('#', question);
        String query = uri.substring(question + 1, hash < 0 ? uri.length() : hash);
        for (String parameter : query.split("&")) {
            if (parameter.startsWith("v=")) return parameter.substring(2);
        }
        return null;
    }
}

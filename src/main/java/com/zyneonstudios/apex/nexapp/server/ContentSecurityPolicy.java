package com.zyneonstudios.apex.nexapp.server;

import java.net.URI;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * The strict Content Security Policy of the bundled frontend: scripts only from the bundled app, no inline scripts
 * and no {@code eval}, images and videos from the app, {@code data:} and {@code blob:} URLs and any {@code https}
 * address (descriptions of instances and resources show pictures and videos from anywhere), frames only from
 * {@link #FRAME_SOURCES} (embedded YouTube and Vimeo videos), network requests only to the app and
 * {@link #CONNECT_SOURCES}. Styles only come
 * from the bundled stylesheets: no {@code <style>} elements and no {@code style} attributes in HTML. Styles that Vue
 * sets through {@code :style} use the CSSOM and are not affected. Pages may not be framed
 * ({@code frame-ancestors 'none'}) and have no base URL ({@code base-uri 'none'}). The IPC bridge uses webview
 * bindings and user scripts, which the policy doesn't affect.
 */
public final class ContentSecurityPolicy {

    /** The image sources every page may use. */
    private static final List<String> IMAGE_SOURCES = List.of("'self'", "data:", "blob:", "https:");

    /** The sources of videos and sounds. */
    private static final List<String> MEDIA_SOURCES = List.of("'self'", "data:", "blob:", "https:");

    /** The pages that may be embedded in frames: video players. Keep in line with {@code markdown.ts}. */
    public static final List<String> FRAME_SOURCES = List.of("https://www.youtube.com", "https://www.youtube-nocookie.com", "https://player.vimeo.com");

    /** The hosts the frontend calls directly, besides the app itself. */
    public static final List<String> CONNECT_SOURCES = List.of("'self'", "data:", "blob:", "https://api.modrinth.com", "https://zyneonapex.github.io");

    /** Image hosts added at runtime. */
    private static final Set<String> extraImageSources = new CopyOnWriteArraySet<>();

    /** Not instantiable. */
    private ContentSecurityPolicy() {
    }

    /**
     * Allows images from another HTTPS origin. Only plain {@code https://host[:port]} origins are accepted,
     * everything else is ignored. Pages loaded afterwards use the new policy.
     *
     * @param origin the origin
     * @return {@code true} if the origin was added
     */
    public static boolean addImageSource(String origin) {
        String normalized = normalizeOrigin(origin);
        return normalized != null && extraImageSources.add(normalized);
    }

    /**
     * @return the value of the {@code Content-Security-Policy} header
     */
    public static String policy() {
        Set<String> images = new LinkedHashSet<>(IMAGE_SOURCES);
        images.addAll(extraImageSources);
        return "default-src 'self'; "
                + "script-src 'self'; "
                + "style-src 'self'; "
                + "img-src " + String.join(" ", images) + "; "
                + "font-src 'self' data:; "
                + "connect-src " + String.join(" ", CONNECT_SOURCES) + "; "
                + "media-src " + String.join(" ", MEDIA_SOURCES) + "; "
                + "worker-src 'self' blob:; "
                + "frame-src " + String.join(" ", FRAME_SOURCES) + "; "
                + "object-src 'none'; "
                + "base-uri 'none'; "
                + "form-action 'none'; "
                + "frame-ancestors 'none'";
    }

    /**
     * @param origin an origin like {@code https://example.com}
     * @return the origin in lower case without path, {@code null} if it is no plain HTTPS origin
     */
    private static String normalizeOrigin(String origin) {
        if (origin == null) {
            return null;
        }
        try {
            URI uri = URI.create(origin.strip());
            String host = uri.getHost();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null || !host.matches("[A-Za-z0-9.-]+")) {
                return null;
            }
            if (uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) {
                return null;
            }
            if (uri.getPath() != null && !uri.getPath().isEmpty() && !uri.getPath().equals("/")) {
                return null;
            }
            String normalized = "https://" + host.toLowerCase(Locale.ROOT);
            if (uri.getPort() == -1) {
                return normalized;
            }
            return normalized + ":" + uri.getPort();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}

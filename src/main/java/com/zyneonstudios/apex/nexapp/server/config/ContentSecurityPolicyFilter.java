package com.zyneonstudios.apex.nexapp.server.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * Sends a strict Content Security Policy with every response of the local server: scripts only from the bundled app,
 * no inline scripts and no {@code eval}, images only from the app, {@code data:} and {@code blob:} URLs and the hosts
 * added with {@link #addImageSource(String)}, network requests only to the app and {@link #CONNECT_SOURCES}. Styles
 * only come from the bundled stylesheets: no {@code <style>} elements and no {@code style} attributes in HTML. Styles
 * that Vue sets through {@code :style} use the CSSOM and are not affected. Pages may not be framed
 * ({@code frame-ancestors 'none'}) and have no base URL ({@code base-uri 'none'}).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class ContentSecurityPolicyFilter extends OncePerRequestFilter {

    /** The image sources every page may use. */
    private static final List<String> IMAGE_SOURCES = List.of("'self'", "data:", "blob:");

    /** The hosts the frontend calls directly, besides the app itself. */
    public static final List<String> CONNECT_SOURCES = List.of("'self'", "data:", "blob:", "https://api.modrinth.com", "https://zyneonapex.github.io");

    /** Image hosts added at runtime, for example the host of the signed Apex Connect preview links. */
    private static final Set<String> extraImageSources = new CopyOnWriteArraySet<>();

    /**
     * Allows images from another HTTPS origin, for example the configured Apex Connect server. Only plain
     * {@code https://host[:port]} origins are accepted, everything else is ignored.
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
                + "media-src 'self' data: blob:; "
                + "worker-src 'self' blob:; "
                + "frame-src 'none'; "
                + "object-src 'none'; "
                + "base-uri 'none'; "
                + "form-action 'none'; "
                + "frame-ancestors 'none'";
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response, @NonNull FilterChain chain) throws ServletException, IOException {
        response.setHeader("Content-Security-Policy", policy());
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("Referrer-Policy", "no-referrer");
        chain.doFilter(request, response);
    }

    /**
     * @param origin an origin like {@code https://example.com}
     * @return the origin in lower case without path, {@code null} if it is no plain HTTPS origin
     */
    private static String normalizeOrigin(String origin) {
        if (origin == null) return null;
        try {
            URI uri = URI.create(origin.strip());
            String host = uri.getHost();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null || !host.matches("[A-Za-z0-9.-]+")) return null;
            if (uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) return null;
            if (uri.getPath() != null && !uri.getPath().isEmpty() && !uri.getPath().equals("/")) return null;
            String normalized = "https://" + host.toLowerCase(Locale.ROOT);
            return uri.getPort() == -1 ? normalized : normalized + ":" + uri.getPort();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}

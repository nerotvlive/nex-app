package com.zyneonstudios.apex.nexapp.server.config;

import com.zyneonstudios.apex.nexapp.Main;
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
import java.net.InetAddress;
import java.net.URI;
import java.util.Locale;

/**
 * Guards the local server, which only binds to {@code 127.0.0.1}. Every request is answered with 403 unless it comes
 * from this computer and its {@code Host} header is exactly {@code 127.0.0.1:<port>} or {@code localhost:<port>},
 * which blocks DNS rebinding. Requests to {@code /api} additionally need the secret of this launch in the
 * {@value ApiSecret#HEADER} header ({@link ApiSecret}), and an {@code Origin} header, if sent, has to be the app's own
 * origin. The server sends no CORS headers at all, so no website can read or call the API.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class LocalOnlyFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response, @NonNull FilterChain chain) throws ServletException, IOException {
        if (!isLoopback(request.getRemoteAddr()) || !isAllowedHost(request.getHeader("Host"))) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        if (isApi(request)) {
            String origin = request.getHeader("Origin");
            if ((origin != null && !isAllowedOrigin(origin)) || !ApiSecret.matches(request.getHeader(ApiSecret.HEADER))) {
                response.sendError(HttpServletResponse.SC_FORBIDDEN);
                return;
            }
        }
        chain.doFilter(request, response);
    }

    /**
     * @param request the request
     * @return {@code true} if the normalized path is {@code /api} or below it
     */
    private static boolean isApi(HttpServletRequest request) {
        String path = request.getServletPath() + (request.getPathInfo() == null ? "" : request.getPathInfo());
        String lower = path.toLowerCase(Locale.ROOT);
        return lower.equals("/api") || lower.startsWith("/api/");
    }

    /**
     * @param host the {@code Host} header
     * @return {@code true} if it is exactly {@code 127.0.0.1:<port>} or {@code localhost:<port>}
     */
    private static boolean isAllowedHost(String host) {
        if (host == null) return false;
        String port = ":" + Main.getPort();
        String lower = host.toLowerCase(Locale.ROOT);
        return lower.equals("127.0.0.1" + port) || lower.equals("localhost" + port);
    }

    /**
     * @param origin the {@code Origin} header
     * @return {@code true} if it is the origin of the local server or of the page the windows load (the Vite dev
     * server in development)
     */
    private static boolean isAllowedOrigin(String origin) {
        String lower = origin.toLowerCase(Locale.ROOT);
        String port = ":" + Main.getPort();
        return lower.equals("http://127.0.0.1" + port) || lower.equals("http://localhost" + port) || lower.equals(originOf(Main.getBaseUrl()));
    }

    /**
     * @param url a URL
     * @return its origin in lower case, {@code null} if it has none
     */
    private static String originOf(String url) {
        try {
            URI uri = URI.create(url);
            if (uri.getScheme() == null || uri.getHost() == null) return null;
            String origin = uri.getScheme().toLowerCase(Locale.ROOT) + "://" + uri.getHost().toLowerCase(Locale.ROOT);
            return uri.getPort() == -1 ? origin : origin + ":" + uri.getPort();
        } catch (IllegalArgumentException | NullPointerException e) {
            return null;
        }
    }

    /**
     * @param address the remote address of the request
     * @return {@code true} if it is a loopback address
     */
    private static boolean isLoopback(String address) {
        try {
            return address != null && InetAddress.ofLiteral(address).isLoopbackAddress();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}

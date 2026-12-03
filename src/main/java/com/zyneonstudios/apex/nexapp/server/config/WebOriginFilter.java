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
import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * Lets the official web version of NEX App use the local API (CORS), and the frontend the app was started with
 * ({@code -u}). Only the exact origins in {@link #WEB_ORIGINS} and the origin of {@link Main#getBaseUrl()} get the CORS
 * headers and may send the {@code X-NEX-App} header after a preflight; every other website still can't read an answer
 * or send that header, which keeps the protection of the changing endpoints.
 * <p>
 * Preflights also answer the private network access request of Chromium based browsers.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class WebOriginFilter extends OncePerRequestFilter {

    /** The origins of the official web version. */
    public static final Set<String> WEB_ORIGINS = Set.of(
            "https://nex-app.zyneonstudios.com",
            "https://nexapp.zyneonstudios.com",
            "https://nex-app.zyneonapex.com",
            "https://nexapp.zyneonapex.com",
            "https://nnad.pages.dev"
    );

    private static final String ALLOWED_METHODS = "GET, POST";
    private static final String ALLOWED_HEADERS = "Content-Type, X-NEX-App";

    private static boolean isAllowed(String origin) {
        return WEB_ORIGINS.contains(origin) || origin.equalsIgnoreCase(originOf(Main.getBaseUrl()));
    }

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

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response, @NonNull FilterChain chain) throws ServletException, IOException {
        String origin = request.getHeader("Origin");
        boolean preflight = "OPTIONS".equalsIgnoreCase(request.getMethod()) && request.getHeader("Access-Control-Request-Method") != null;
        if (origin == null || !isAllowed(origin)) {
            if (preflight && origin != null) {
                response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                return;
            }
            chain.doFilter(request, response);
            return;
        }
        response.setHeader("Access-Control-Allow-Origin", origin);
        response.addHeader("Vary", "Origin");
        if (preflight) {
            response.setHeader("Access-Control-Allow-Methods", ALLOWED_METHODS);
            response.setHeader("Access-Control-Allow-Headers", ALLOWED_HEADERS);
            response.setHeader("Access-Control-Max-Age", "600");
            if ("true".equalsIgnoreCase(request.getHeader("Access-Control-Request-Private-Network"))) {
                response.setHeader("Access-Control-Allow-Private-Network", "true");
            }
            response.setStatus(HttpServletResponse.SC_NO_CONTENT);
            return;
        }
        chain.doFilter(request, response);
    }
}

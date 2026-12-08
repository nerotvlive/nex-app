package com.zyneonstudios.apex.nexapp.server;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import io.avaje.webview.WebviewAsset;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * Serves the {@link FrontendAssets} over {@code http://127.0.0.1:<port>} with the HTTP server of the JDK, one virtual
 * thread per request. It serves the page that moves the local storage of this former origin to the app scheme
 * ({@link StorageMigration}), and the frontend itself only if the webview has no app scheme.
 * <p>
 * It is a pure file server without API. It only binds to the loopback interface, answers {@code GET} and
 * {@code HEAD} and checks the {@code Host} header against DNS rebinding.
 */
public final class AssetServer {

    /** The logger of the asset server. */
    private static final Logger LOGGER = Logger.get("Assets");

    /** The running server, {@code null} while stopped. */
    private static HttpServer server;

    /** The port of the running server. */
    private static int port;

    /** Not instantiable. */
    private AssetServer() {
    }

    /**
     * @param port the port
     * @return the origin of the server on this port, the former origin of the frontend
     */
    public static String origin(int port) {
        return "http://localhost:" + port;
    }

    /**
     * Starts the server on {@code 127.0.0.1}, does nothing if it is already running.
     *
     * @param port the port, the origin of the frontend depends on it
     * @throws IOException if the port is taken
     */
    public static synchronized void start(int port) throws IOException {
        if (server != null) {
            return;
        }
        HttpServer created = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        created.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        created.createContext("/", AssetServer::handle);
        created.start();
        AssetServer.port = port;
        server = created;
        LOGGER.debug("Serving the frontend on " + origin(port));
    }

    /**
     * Stops the server, open requests are dropped.
     */
    public static synchronized void stop() {
        if (server == null) {
            return;
        }
        server.stop(0);
        server = null;
    }

    /**
     * Answers one request.
     *
     * @param exchange the request
     * @throws IOException if the response couldn't be sent
     */
    private static void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!isLoopback(exchange) || !isAllowedHost(exchange.getRequestHeaders().getFirst("Host"))) {
                exchange.sendResponseHeaders(403, -1);
                return;
            }
            String method = exchange.getRequestMethod();
            boolean head = "HEAD".equals(method);
            if (!head && !"GET".equals(method)) {
                exchange.getResponseHeaders().set("Allow", "GET, HEAD");
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            send(exchange, FrontendAssets.load(exchange.getRequestURI().getPath()), head);
        }
    }

    /**
     * Sends a response.
     *
     * @param exchange the request
     * @param asset    the response
     * @param head     {@code true} to send only the headers
     * @throws IOException if the response couldn't be sent
     */
    private static void send(HttpExchange exchange, WebviewAsset asset, boolean head) throws IOException {
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", asset.contentType());
        for (Map.Entry<String, String> header : asset.headers().entrySet()) {
            headers.set(header.getKey(), header.getValue());
        }
        byte[] body = asset.body();
        if (head || body.length == 0) {
            if (head) {
                headers.set("Content-Length", String.valueOf(body.length));
            }
            exchange.sendResponseHeaders(asset.status(), -1);
            return;
        }
        exchange.sendResponseHeaders(asset.status(), body.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(body);
        }
    }

    /**
     * @param exchange the request
     * @return {@code true} if it comes from this computer
     */
    private static boolean isLoopback(HttpExchange exchange) {
        InetSocketAddress remote = exchange.getRemoteAddress();
        return remote != null && remote.getAddress() != null && remote.getAddress().isLoopbackAddress();
    }

    /**
     * @param host the {@code Host} header
     * @return {@code true} if it is exactly {@code 127.0.0.1:<port>} or {@code localhost:<port>}
     */
    private static boolean isAllowedHost(String host) {
        if (host == null) {
            return false;
        }
        String suffix = ":" + port;
        String lower = host.toLowerCase(Locale.ROOT);
        return lower.equals("127.0.0.1" + suffix) || lower.equals("localhost" + suffix);
    }
}

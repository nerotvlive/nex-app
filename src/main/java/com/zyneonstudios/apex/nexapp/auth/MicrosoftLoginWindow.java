package com.zyneonstudios.apex.nexapp.auth;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.window.WebviewWindow;
import io.avaje.webview.Webview;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * A small webview window that shows the Microsoft sign in page.
 * <p>
 * Microsoft redirects to {@code http://localhost:<port>} after the sign in. The window answers that redirect with
 * a tiny local HTTP listener, takes the authorization code from it and closes itself. Nothing is opened in the
 * system browser.
 */
final class MicrosoftLoginWindow {

    private static final Logger LOGGER = Logger.get("Accounts");

    private static final Duration TIMEOUT = Duration.ofMinutes(10);
    private static final String DONE_PAGE = """
            <!DOCTYPE html><html><head><meta charset="utf-8"><title>NEX App</title><style>
            body{margin:0;height:100vh;display:flex;align-items:center;justify-content:center;font-family:system-ui,sans-serif;background:#1d1a26;color:#fff}
            </style></head><body><p>%s</p></body></html>""";

    private final int port;

    /**
     * @param port the port of the registered redirect URI
     */
    MicrosoftLoginWindow(int port) {
        this.port = port;
    }

    /**
     * Opens the window and waits in the background for the sign in to finish.
     *
     * @param authorizationUrl the Microsoft authorization URL
     * @return a future with the authorization code, it fails if the user closes the window, Microsoft reports an
     * error or the sign in takes longer than ten minutes
     */
    CompletableFuture<String> open(String authorizationUrl) {
        CompletableFuture<String> code = new CompletableFuture<>();
        ServerSocket server;
        try {
            server = new ServerSocket(port, 4, InetAddress.getLoopbackAddress());
        } catch (IOException e) {
            return CompletableFuture.failedFuture(new AuthenticationException("The sign in port " + port + " is already in use", e));
        }
        Thread.ofPlatform().daemon().name("nex-login-listener").start(() -> listen(server, code));
        Thread.ofPlatform().name("nex-login-window").start(() -> showWindow(authorizationUrl, code));
        code.orTimeout(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS).whenComplete((_, error) -> {
            closeQuietly(server);
            if (error instanceof TimeoutException) LOGGER.warn("The sign in timed out");
        });
        return code;
    }

    private void showWindow(String authorizationUrl, CompletableFuture<String> code) {
        Webview webview = null;
        try {
            webview = Webview.builder()
                    .title("Microsoft Login - NEX App")
                    .width(520)
                    .height(680)
                    .minSize(420, 560)
                    .enableDeveloperTools(false)
                    .navigate(authorizationUrl)
                    .build();
            WebviewWindow.initIcon(webview);
            Webview window = webview;
            code.whenComplete((_, _) -> window.close());
            webview.run();
        } catch (Throwable e) {
            code.completeExceptionally(new AuthenticationException("Failed to open the sign in window", e));
        } finally {
            code.completeExceptionally(new AuthenticationException("The sign in was cancelled", false));
            if (webview != null) {
                try {
                    webview.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void listen(ServerSocket server, CompletableFuture<String> code) {
        while (!server.isClosed() && !code.isDone()) {
            try (Socket client = server.accept()) {
                client.setSoTimeout(5000);
                Map<String, String> query = readQuery(client);
                String message;
                if (query.containsKey("code")) {
                    message = "Signed in. This window closes automatically.";
                    respond(client, message);
                    code.complete(query.get("code"));
                } else if (query.containsKey("error")) {
                    message = "Sign in failed: " + query.getOrDefault("error_description", query.get("error"));
                    respond(client, escape(message));
                    code.completeExceptionally(new AuthenticationException(message, false));
                } else {
                    respond(client, "");
                }
            } catch (IOException e) {
                if (!server.isClosed()) LOGGER.warn("Sign in listener error: " + e.getMessage());
            }
        }
    }

    private static Map<String, String> readQuery(Socket client) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
        String requestLine = reader.readLine();
        Map<String, String> query = new HashMap<>();
        if (requestLine == null) return query;
        String[] parts = requestLine.split(" ");
        if (parts.length < 2) return query;
        String rawQuery = URI.create(parts[1]).getRawQuery();
        if (rawQuery == null) return query;
        for (String pair : rawQuery.split("&")) {
            int separator = pair.indexOf('=');
            if (separator <= 0) continue;
            query.put(URLDecoder.decode(pair.substring(0, separator), StandardCharsets.UTF_8), URLDecoder.decode(pair.substring(separator + 1), StandardCharsets.UTF_8));
        }
        return query;
    }

    private static void respond(Socket client, String message) throws IOException {
        byte[] body = DONE_PAGE.formatted(message).getBytes(StandardCharsets.UTF_8);
        OutputStream out = client.getOutputStream();
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static void closeQuietly(ServerSocket server) {
        try {
            server.close();
        } catch (IOException ignored) {
        }
    }
}

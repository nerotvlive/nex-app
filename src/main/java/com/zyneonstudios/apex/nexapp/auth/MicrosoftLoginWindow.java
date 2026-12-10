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
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A small webview window that shows the Microsoft sign in page.
 * <p>
 * Microsoft redirects to {@code http://localhost:<port>} after the sign in. The window answers that redirect with
 * a tiny local HTTP listener, takes the authorization code from it and closes itself. Nothing is opened in the
 * system browser.
 * <p>
 * The listener opens once and stays open until the app ends. Closing it after every sign in doesn't free the port on
 * Linux: the helper processes of the webview are started while the port is open and inherit the listening socket, so
 * the port stays taken in the kernel after the app closed it, and the next sign in fails. The listener only accepts
 * a code while a sign in is waiting for one.
 */
final class MicrosoftLoginWindow {

    private static final Logger LOGGER = Logger.get("Accounts");

    private static final Duration TIMEOUT = Duration.ofMinutes(10);

    /** How long the listener waits for a connection before it checks again whether the sign in is over. */
    private static final int ACCEPT_TIMEOUT_MILLIS = 500;

    /** How often the port is tried when it is still taken, for example by the listener of the last sign in. */
    private static final int BIND_ATTEMPTS = 8;

    /** The pause between two tries to take the port. */
    private static final long BIND_RETRY_MILLIS = 250;
    private static final String DONE_PAGE = """
            <!DOCTYPE html><html><head><meta charset="utf-8"><title>NEX App</title><style>
            body{margin:0;height:100vh;display:flex;align-items:center;justify-content:center;font-family:system-ui,sans-serif;background:#1d1a26;color:#fff}
            </style></head><body><p>%s</p></body></html>""";

    /** The listener of the app, opened by the first sign in and kept open, see the class description. */
    private static ServerSocket sharedServer;

    /** The sign in that is running, so a new one can end it if its window never reported that it was closed. */
    private static final AtomicReference<CompletableFuture<String>> ACTIVE = new AtomicReference<>();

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
        CompletableFuture<String> previous = ACTIVE.getAndSet(code);
        if (previous != null && !previous.isDone()) {
            LOGGER.warn("A sign in was still open and is ended by the new one");
            previous.completeExceptionally(new AuthenticationException("The sign in was replaced by a new one", false));
        }
        try {
            ensureListener(port);
        } catch (IOException e) {
            ACTIVE.compareAndSet(code, null);
            LOGGER.warn("The sign in port " + port + " could not be opened: " + e.getMessage());
            return CompletableFuture.failedFuture(new AuthenticationException("The sign in port " + port + " is already in use", e));
        }
        Thread.ofPlatform().name("nex-login-window").start(() -> showWindow(authorizationUrl, code));
        code.orTimeout(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS).whenComplete((_, error) -> {
            ACTIVE.compareAndSet(code, null);
            if (error instanceof TimeoutException) LOGGER.warn("The sign in timed out");
        });
        return code;
    }

    /**
     * Starts the listener of the app if it isn't running yet.
     *
     * @param port the port of the redirect URI
     * @throws IOException if the port can't be taken
     */
    private static synchronized void ensureListener(int port) throws IOException {
        if (sharedServer != null && !sharedServer.isClosed() && sharedServer.getLocalPort() == port) {
            return;
        }
        ServerSocket server = bind(port);
        sharedServer = server;
        Thread.ofPlatform().daemon().name("nex-login-listener").start(() -> listen(server));
    }

    /**
     * Takes the port of the redirect URI on the loopback address. A port that is still taken is tried again a few
     * times, because its last owner may need a moment to let go of it.
     *
     * @param port the port of the redirect URI
     * @return the listening socket, which wakes up regularly so it can notice that it was closed
     * @throws IOException if the port stays taken
     */
    private static ServerSocket bind(int port) throws IOException {
        IOException failure = null;
        for (int attempt = 0; attempt < BIND_ATTEMPTS; attempt++) {
            try {
                ServerSocket socket = new ServerSocket(port, 4, InetAddress.getLoopbackAddress());
                socket.setSoTimeout(ACCEPT_TIMEOUT_MILLIS);
                LOGGER.debug("The sign in listener is open on port " + port);
                return socket;
            } catch (IOException e) {
                failure = e;
            }
            try {
                Thread.sleep(BIND_RETRY_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw failure;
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
            LOGGER.debug("The sign in window is closed");
            code.completeExceptionally(new AuthenticationException("The sign in was cancelled", false));
            if (webview != null) {
                try {
                    webview.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /**
     * Answers the redirects of Microsoft for as long as the listener is open. A code is only taken while a sign in
     * waits for one, every other request gets an empty page.
     *
     * @param server the listening socket
     */
    private static void listen(ServerSocket server) {
        try {
            while (!server.isClosed()) {
                try (Socket client = server.accept()) {
                    client.setSoTimeout(5000);
                    Map<String, String> query = readQuery(client);
                    CompletableFuture<String> code = ACTIVE.get();
                    boolean waiting = code != null && !code.isDone();
                    String message;
                    if (waiting && query.containsKey("code")) {
                        message = "Signed in. This window closes automatically.";
                        respond(client, message);
                        code.complete(query.get("code"));
                    } else if (waiting && query.containsKey("error")) {
                        message = "Sign in failed: " + query.getOrDefault("error_description", query.get("error"));
                        respond(client, escape(message));
                        code.completeExceptionally(new AuthenticationException(message, false));
                    } else {
                        respond(client, "");
                    }
                } catch (SocketTimeoutException e) {
                    continue;
                } catch (IOException e) {
                    if (!server.isClosed()) LOGGER.warn("Sign in listener error: " + e.getMessage());
                }
            }
        } finally {
            closeQuietly(server);
            LOGGER.debug("The sign in listener is closed");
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

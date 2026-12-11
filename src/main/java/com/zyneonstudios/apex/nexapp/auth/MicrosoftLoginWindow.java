package com.zyneonstudios.apex.nexapp.auth;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.window.WebviewWindow;
import io.avaje.webview.Webview;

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
 * Microsoft redirects to {@code http://localhost:<port>} after the sign in. The window stops that navigation before
 * anything is requested, takes the authorization code from the address and closes itself. Nothing is opened in the
 * system browser and no port is opened on the computer.
 */
final class MicrosoftLoginWindow {

    /** The logger of the accounts. */
    private static final Logger LOGGER = Logger.get("Accounts");

    /** How long a sign in may take. */
    private static final Duration TIMEOUT = Duration.ofMinutes(10);

    /** The sign in that is running, so a new one can end it if its window never reported that it was closed. */
    private static final AtomicReference<CompletableFuture<String>> ACTIVE = new AtomicReference<>();

    /** The start of the redirect URI, without a path. */
    private final String redirect;

    /**
     * @param port the port of the registered redirect URI
     */
    MicrosoftLoginWindow(int port) {
        this.redirect = "http://localhost:" + port;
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
        Thread.ofPlatform().name("nex-login-window").start(() -> showWindow(authorizationUrl, code));
        code.orTimeout(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS).whenComplete((_, error) -> {
            ACTIVE.compareAndSet(code, null);
            if (error instanceof TimeoutException) LOGGER.warn("The sign in timed out");
        });
        return code;
    }

    /**
     * Shows the window and blocks until it was closed.
     *
     * @param authorizationUrl the Microsoft authorization URL
     * @param code             the future the result goes to
     */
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
            webview.onNavigate(target -> allow(target, code));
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
     * Decides about a navigation of the window. The redirect of Microsoft is stopped and answered, every other page
     * may load.
     *
     * @param target the address the page wants to go to
     * @param code   the future the result goes to
     * @return {@code false} for the redirect, {@code true} for everything else
     */
    private boolean allow(String target, CompletableFuture<String> code) {
        if (!isRedirect(target)) {
            return true;
        }
        Map<String, String> query = query(target);
        if (code.isDone()) {
            return false;
        }
        if (query.containsKey("code")) {
            finish(() -> code.complete(query.get("code")));
        } else if (query.containsKey("error")) {
            String message = "Sign in failed: " + query.getOrDefault("error_description", query.get("error"));
            finish(() -> code.completeExceptionally(new AuthenticationException(message, false)));
        }
        return false;
    }

    /**
     * Completes the sign in away from the thread of the window, which is still inside the navigation.
     *
     * @param completion what completes the sign in
     */
    private static void finish(Runnable completion) {
        Thread.ofPlatform().daemon().name("nex-login-result").start(completion);
    }

    /**
     * @param target an address
     * @return {@code true} if the address is the redirect URI or a page below it
     */
    private boolean isRedirect(String target) {
        if (target == null || !target.startsWith(redirect)) {
            return false;
        }
        if (target.length() == redirect.length()) {
            return true;
        }
        char next = target.charAt(redirect.length());
        return next == '/' || next == '?' || next == '#';
    }

    /**
     * @param target an address
     * @return the parameters of its query, empty if it has none
     */
    private static Map<String, String> query(String target) {
        Map<String, String> query = new HashMap<>();
        String rawQuery;
        try {
            rawQuery = URI.create(target).getRawQuery();
        } catch (IllegalArgumentException e) {
            return query;
        }
        if (rawQuery == null) {
            return query;
        }
        for (String pair : rawQuery.split("&")) {
            int separator = pair.indexOf('=');
            if (separator <= 0) {
                continue;
            }
            String name = URLDecoder.decode(pair.substring(0, separator), StandardCharsets.UTF_8);
            String value = URLDecoder.decode(pair.substring(separator + 1), StandardCharsets.UTF_8);
            query.put(name, value);
        }
        return query;
    }
}

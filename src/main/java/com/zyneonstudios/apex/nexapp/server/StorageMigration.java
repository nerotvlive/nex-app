package com.zyneonstudios.apex.nexapp.server;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.data.JsonStorage;
import com.zyneonstudios.apex.nexapp.ipc.IpcException;
import com.zyneonstudios.apex.nexapp.ipc.IpcRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import com.zyneonstudios.apex.nexapp.window.WebviewWindow;
import io.avaje.webview.Webview;
import tools.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Moves the local storage of the frontend (UI preferences such as the start page, the language or the finished setup)
 * to a new origin, once per origin change. The browser keeps local storage per origin, so the switch from
 * {@code http://localhost:<port>} to the app scheme would otherwise reset it.
 * <p>
 * The first window of the launch first loads a small page from the {@link AssetServer} on the old origin. Its script
 * sends every entry through the IPC command {@code storage.export}. The backend adds an init script with the entries
 * to that window and loads the frontend on the new origin, where the init script writes the entries before any script
 * of the page runs (existing keys stay) and confirms with {@code storage.migrated}. Only then the new origin is saved
 * in the setting {@value #SETTING}, so an interrupted migration runs again at the next launch.
 */
public final class StorageMigration {

    /** The setting with the origin the local storage belongs to. */
    public static final String SETTING = "settings.ui.storageOrigin";

    /** The logger of the migration. */
    private static final Logger LOGGER = Logger.get("Storage");

    /** The migration page on the old origin. */
    private static final String PAGE = "nex-storage-migration.html";

    /** The script of the migration page. */
    private static final String SCRIPT = "nex-storage-migration.js";

    /** The local storage key that marks the storage of the new origin as migrated. */
    private static final String MARKER = "nex:storageMigrated";

    /** The HTML of the migration page, its script is external because of the Content Security Policy. */
    private static final String PAGE_HTML = "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
            + "<script src=\"/" + SCRIPT + "\"></script></head><body></body></html>";

    /** The script of the migration page: sends every entry of the local storage to the backend. */
    private static final String SCRIPT_JS = """
            (function () {
              var entries = {};
              for (var i = 0; i < localStorage.length; i++) {
                var key = localStorage.key(i);
                entries[key] = localStorage.getItem(key);
              }
              window.nexIpc('storage.export', entries);
            })();
            """;

    /** {@code true} while a migration is pending in this launch. */
    private static volatile boolean active = false;

    /** {@code true} once a window took the migration. */
    private static final AtomicBoolean claimed = new AtomicBoolean(false);

    /** The settings of the app. */
    private static JsonStorage settings;

    /** The new origin of the frontend. */
    private static String origin;

    /** Not instantiable. */
    private StorageMigration() {
    }

    /**
     * Decides whether this launch migrates the local storage.
     *
     * @param appSettings the settings of the app
     * @param newOrigin   the origin the frontend loads from in this launch
     * @return {@code true} if the migration runs and needs the {@link AssetServer} on the old origin
     */
    public static boolean prepare(JsonStorage appSettings, String newOrigin) {
        settings = appSettings;
        origin = newOrigin;
        active = !newOrigin.equals(appSettings.getString(SETTING));
        return active;
    }

    /**
     * Registers the commands {@code storage.export} and {@code storage.migrated}.
     *
     * @param router the router
     */
    public static void register(IpcRouter router) {
        router.register("storage.export", StorageMigration::export);
        router.register("storage.migrated", _ -> finish());
    }

    /**
     * Hands the migration to the first window that asks.
     *
     * @return the URL of the migration page, {@code null} if there is nothing to migrate or another window does it
     */
    public static String claim() {
        if (!active || !claimed.compareAndSet(false, true)) {
            return null;
        }
        return AssetServer.origin(Main.getPort()) + "/" + PAGE;
    }

    /**
     * @param relative a requested path without leading slash
     * @return the content of a file of the migration page, {@code null} if it is none or no migration runs
     */
    static String file(String relative) {
        if (!active) {
            return null;
        }
        if (PAGE.equals(relative)) {
            return PAGE_HTML;
        }
        if (SCRIPT.equals(relative)) {
            return SCRIPT_JS;
        }
        return null;
    }

    /**
     * Receives the entries of the old origin, adds the init script that writes them and loads the frontend.
     *
     * @param request the payload is an object of string entries
     * @return {@code null}
     */
    private static Object export(IpcRequest request) {
        WebviewWindow window = request.window();
        if (!active || window == null || window.getWebview() == null) {
            throw IpcException.conflict("No storage migration pending");
        }
        Map<String, String> entries = new LinkedHashMap<>();
        if (request.payload().isObject()) {
            for (Map.Entry<String, JsonNode> entry : request.payload().properties()) {
                if (entry.getValue().isString()) {
                    entries.put(entry.getKey(), entry.getValue().asString());
                }
            }
        }
        String json = Json.mapper().writeValueAsString(entries).replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
        String marker = Json.mapper().writeValueAsString(MARKER);
        String target = Json.mapper().writeValueAsString(origin);
        String script = "if (location.origin === " + target + ") {"
                + "if (localStorage.getItem(" + marker + ") === null) {"
                + "var entries = " + json + ";"
                + "for (var key in entries) { if (localStorage.getItem(key) === null) localStorage.setItem(key, entries[key]); }"
                + "localStorage.setItem(" + marker + ", '1');"
                + "}"
                + "window.nexIpc('storage.migrated', null);"
                + "}";
        Webview webview = window.getWebview();
        webview.setInitScript(script);
        LOGGER.info("Moving " + entries.size() + " local storage entries to " + origin);
        window.reload();
        return null;
    }

    /**
     * Saves the new origin once the entries arrived there and stops the server of the old origin.
     *
     * @return {@code null}
     */
    private static synchronized Object finish() {
        if (!active) {
            return null;
        }
        active = false;
        if (!settings.set(SETTING, origin)) {
            LOGGER.warn("Could not save the origin of the local storage");
        }
        AssetServer.stop();
        return null;
    }
}

package com.zyneonstudios.apex.nexapp.notifications;

import com.zyneonstudios.apex.nexapp.logging.LogEntry;
import com.zyneonstudios.apex.nexapp.logging.LogLevel;
import com.zyneonstudios.apex.nexapp.logging.LogListener;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Http;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Keeps the notifications shown in the notification panel.
 * <p>
 * Notifications from the NEX repository are stored locally with an expiry stamp of {@link #RETENTION}. A notification
 * the server sends unchanged keeps its stamp, a changed one gets a new stamp. Expired notifications are removed, but
 * one that is still on the server comes back with a new stamp at the next refresh. So notifications stay at least as
 * long as the server lists them and at most {@link #RETENTION} after their last change, also while offline.
 * <p>
 * Errors of the {@link Logger} are added as notifications of the type {@code log} for the running session.
 */
public final class NotificationService implements LogListener {

    /** Location of the notifications. */
    public static final String SOURCE_URL = "https://zyneonapex.github.io/nex-repository/data/notifications/";
    /** How long a notification is kept after its last change. */
    public static final Duration RETENTION = Duration.ofDays(14);
    /** The notification categories in the order of their priority. */
    public static final List<String> CATEGORIES = List.of("errors", "warnings", "announcements", "news");

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Notifications");
    /** How many log errors are kept as notifications. */
    private static final int MAX_LOG_ERRORS = 25;
    /** The id of the notification shown while offline. */
    private static final String OFFLINE_ID = "notifications-offline";

    /**
     * A stored notification.
     *
     * @param category its category
     * @param item     the notification
     * @param expires  when it expires, in epoch milliseconds
     */
    private record Stored(String category, ObjectNode item, long expires) {
    }

    /** The file the notifications are kept in. */
    private final Path file;
    /** The stored notifications by key. */
    private final Map<String, Stored> stored = new LinkedHashMap<>();
    /** The notifications of log errors by key. */
    private final Map<String, ObjectNode> logErrors = new LinkedHashMap<>();
    /** The keys of the log errors, oldest first. */
    private final Deque<String> logErrorOrder = new ArrayDeque<>();
    /** Messages of the app for this session, newest last; the frontend shows them in the language of the app. */
    private final Deque<Stored> notices = new ArrayDeque<>();
    /** Run when the notifications change. */
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    /** The keys the server sent last. */
    private Set<String> serverKeys = Set.of();
    /** The scheme of the stored notifications. */
    private String scheme = "local";
    /** The message shown while offline, {@code null} if online. */
    private String offlineMessage;
    /** {@code true} once the notifications were loaded. */
    private boolean loaded;

    /**
     * @param file the file the server notifications are stored in
     */
    public NotificationService(Path file) {
        this.file = file;
    }

    /**
     * Loads the stored notifications. Called automatically by the other methods if needed. Expired notifications are
     * left out of {@link #snapshot()} and removed at the next {@link #refresh()}.
     */
    public synchronized void load() {
        if (loaded) return;
        loaded = true;
        if (!Files.exists(file)) return;
        try {
            JsonNode root = Json.mapper().readTree(file.toFile());
            scheme = root.path("scheme").asString(scheme);
            for (JsonNode entry : root.path("items")) {
                String category = entry.path("category").asString("");
                long expires = entry.path("expires").asLong(0);
                if (!CATEGORIES.contains(category) || !(entry.get("item") instanceof ObjectNode item)) continue;
                stored.put(key(category, item), new Stored(category, item, expires));
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to read the stored notifications, starting empty: {}", e.getMessage());
        }
    }

    /**
     * Loads the notifications from the NEX repository and stores them. Blocks for the request, so call it from a
     * background thread.
     *
     * @return the notifications for the panel
     */
    public ObjectNode refresh() {
        apply(Http.getJson(SOURCE_URL), System.currentTimeMillis());
        notifyListeners();
        return snapshot();
    }

    /**
     * Merges a server response into the stored notifications.
     *
     * @param root the response, {@code null} if the server couldn't be reached
     * @param now  the current time in milliseconds
     */
    void apply(ObjectNode root, long now) {
        synchronized (this) {
            load();
            stored.values().removeIf(entry -> entry.expires() <= now);
            if (root != null) {
                offlineMessage = null;
                scheme = root.path("scheme").asString(scheme);
                Set<String> keys = new HashSet<>();
                for (String category : CATEGORIES) {
                    for (JsonNode node : root.path(category)) {
                        if (!(node instanceof ObjectNode item)) continue;
                        String key = key(category, item);
                        keys.add(key);
                        Stored existing = stored.get(key);
                        if (existing == null || !existing.item().equals(item)) {
                            stored.put(key, new Stored(category, item.deepCopy(), now + RETENTION.toMillis()));
                        }
                    }
                }
                serverKeys = keys;
                save();
            } else {
                offlineMessage = "The notification server can't be reached";
                serverKeys = Set.of();
            }
        }
    }

    /**
     * @return the notifications for the panel: the stored ones, the errors of this session and an offline error if the
     * last refresh failed
     */
    public ObjectNode snapshot() {
        return snapshot(System.currentTimeMillis());
    }

    /**
     * @param now the current time in milliseconds
     * @return the notifications for the panel at that time
     */
    synchronized ObjectNode snapshot(long now) {
        load();
        ObjectNode root = Json.object();
        Map<String, ArrayNode> categories = new LinkedHashMap<>();
        for (String category : CATEGORIES) categories.put(category, root.putArray(category));
        for (Map.Entry<String, Stored> entry : stored.entrySet()) {
            Stored value = entry.getValue();
            if (value.expires() <= now && !serverKeys.contains(entry.getKey())) continue;
            categories.get(value.category()).add(value.item().deepCopy().put("expires", value.expires()));
        }
        if (offlineMessage != null) {
            categories.get("errors").addObject()
                    .put("header", "Failed to fetch notifications")
                    .put("text", offlineMessage)
                    .put("footer", "Please try again later or restart the application")
                    .put("timestamp", now)
                    .put("type", "offline")
                    .put("dismissable", false)
                    .put("id", OFFLINE_ID);
        }
        Iterator<Stored> newest = notices.descendingIterator();
        while (newest.hasNext()) {
            Stored notice = newest.next();
            categories.get(notice.category()).add(notice.item().deepCopy());
        }
        Iterator<String> order = logErrorOrder.descendingIterator();
        while (order.hasNext()) categories.get("errors").add(logErrors.get(order.next()).deepCopy());
        root.put("scheme", scheme);
        return root;
    }

    /**
     * Adds errors of the logger as notifications. The same error is only listed once, with a counter.
     *
     * @param entry the log entry
     */
    @Override
    public void onLog(LogEntry entry) {
        if (entry.level() != LogLevel.ERROR) return;
        synchronized (this) {
            String id = "log-" + Integer.toHexString((entry.source() + "|" + entry.message()).hashCode());
            ObjectNode existing = logErrors.get(id);
            if (existing != null) {
                existing.put("count", existing.path("count").asInt(1) + 1).put("timestamp", entry.timestamp());
                logErrorOrder.remove(id);
            } else {
                ObjectNode item = Json.object()
                        .put("header", entry.source())
                        .put("text", entry.message())
                        .put("footer", firstLine(entry.stackTrace()))
                        .put("timestamp", entry.timestamp())
                        .put("type", "log")
                        .put("dismissable", true)
                        .put("count", 1)
                        .put("id", id);
                logErrors.put(id, item);
                while (logErrors.size() > MAX_LOG_ERRORS) logErrors.remove(logErrorOrder.removeFirst());
            }
            logErrorOrder.addLast(id);
        }
        notifyListeners();
    }

    /**
     * Shows a message of the app until the app closes. The frontend shows the texts {@code notifications.<key>.header}
     * and {@code notifications.<key>.text} in the language of the app, filled with the parameters.
     *
     * @param category one of {@link #CATEGORIES}
     * @param key      the name of the texts
     * @param params   the values for the texts
     */
    public void notice(String category, String key, ObjectNode params) {
        if (!CATEGORIES.contains(category)) throw new IllegalArgumentException("Unknown category " + category);
        long now = System.currentTimeMillis();
        ObjectNode item = Json.object()
                .put("header", key)
                .put("text", "")
                .put("i18n", key)
                .put("timestamp", now)
                .put("type", "notice")
                .put("dismissable", true)
                .put("id", "notice-" + key + "-" + now);
        item.set("params", params);
        synchronized (this) {
            notices.addLast(new Stored(category, item, Long.MAX_VALUE));
            while (notices.size() > MAX_LOG_ERRORS) notices.removeFirst();
        }
        notifyListeners();
    }

    /**
     * @param listener called whenever the notifications changed
     */
    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    /**
     * @param listener the listener to remove
     */
    public void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    /** Tells the listeners that the notifications changed. */
    private void notifyListeners() {
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (Exception e) {
                LOGGER.warn("Notification listener failed: {}", e.getMessage());
            }
        }
    }

    /** Writes the stored notifications into the file. */
    private void save() {
        ObjectNode root = Json.object().put("scheme", scheme);
        ArrayNode items = root.putArray("items");
        for (Stored entry : stored.values()) {
            items.addObject().put("category", entry.category()).put("expires", entry.expires()).set("item", entry.item());
        }
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.createDirectories(file.getParent());
            Json.mapper().writeValue(temp.toFile(), root);
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Failed to store the notifications: {}", e.getMessage());
        }
    }

    /**
     * @param category a category
     * @param item     a notification
     * @return the key it is stored by
     */
    private static String key(String category, ObjectNode item) {
        String id = item.path("id").asString("");
        return category + "/" + (id.isBlank() ? item.path("header").asString("") + "|" + item.path("timestamp").asString("") : id);
    }

    /**
     * @param text a text
     * @return its first line, trimmed
     */
    private static String firstLine(String text) {
        if (text == null || text.isBlank()) return "";
        int end = text.indexOf('\n');
        return (end >= 0 ? text.substring(0, end) : text).trim();
    }
}

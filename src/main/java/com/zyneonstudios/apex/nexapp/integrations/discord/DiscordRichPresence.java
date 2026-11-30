package com.zyneonstudios.apex.nexapp.integrations.discord;

import com.zyneonstudios.apex.nexapp.logging.Logger;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * Shows a Discord rich presence for NEX App.
 * <p>
 * Connects to the local Discord client in the background and reconnects whenever Discord is (re)started. Updates are
 * limited to one every four seconds, quicker changes are merged into the latest one. Nothing in here throws or blocks
 * the caller; errors are only logged.
 * <p>
 * The single setters ({@link #setDetails(String)}, {@link #setState(String)}, ...) change one field and keep the rest
 * of the current activity.
 */
public final class DiscordRichPresence {

    private static final Logger LOGGER = Logger.get("Discord");

    private static final Duration UPDATE_INTERVAL = Duration.ofSeconds(4);
    private static final Duration MIN_RECONNECT_DELAY = Duration.ofSeconds(2);
    private static final Duration MAX_RECONNECT_DELAY = Duration.ofSeconds(60);
    private static final Duration IDLE_CHECK = Duration.ofSeconds(15);

    private final String clientId;
    private final Object monitor = new Object();
    private volatile Thread worker;
    private volatile DiscordIpcClient client;
    private DiscordActivity activity;
    private boolean dirty;
    private long lastUpdate;
    private Consumer<DiscordUser> onReady = _ -> {};
    private Runnable onDisconnect = () -> {};

    /**
     * @param clientId the id of the Discord application
     * @throws IllegalArgumentException if the id is empty
     */
    public DiscordRichPresence(String clientId) {
        if (clientId == null || clientId.isBlank()) throw new IllegalArgumentException("Discord client id is required");
        this.clientId = clientId;
    }

    /**
     * @param onReady called with the Discord user after every successful connection
     */
    public void setOnReady(Consumer<DiscordUser> onReady) {
        this.onReady = onReady == null ? _ -> {} : onReady;
    }

    /**
     * @param onDisconnect called whenever the connection to Discord is lost or closed
     */
    public void setOnDisconnect(Runnable onDisconnect) {
        this.onDisconnect = onDisconnect == null ? () -> {} : onDisconnect;
    }

    /** Starts connecting to Discord. Does nothing if it already runs. The current activity is sent once connected. */
    public synchronized void start() {
        if (worker != null) return;
        synchronized (monitor) {
            dirty = true;
        }
        worker = Thread.ofPlatform().daemon().name("nex-discord-presence").start(this::run);
    }

    /** Disconnects from Discord, which removes the presence. The activity is kept for the next {@link #start()}. */
    public synchronized void stop() {
        Thread thread = worker;
        if (thread == null) return;
        worker = null;
        thread.interrupt();
        disconnect();
        try {
            thread.join(TimeUnit.SECONDS.toMillis(2));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * @return {@code true} between {@link #start()} and {@link #stop()}
     */
    public boolean isRunning() {
        return worker != null;
    }

    /**
     * @return {@code true} while connected to Discord
     */
    public boolean isConnected() {
        DiscordIpcClient current = client;
        return current != null && current.isConnected();
    }

    /**
     * @return the connected Discord user or {@code null} while not connected
     */
    public DiscordUser getUser() {
        DiscordIpcClient current = client;
        return current == null ? null : current.getUser();
    }

    /**
     * @return the current activity or {@code null} if none is set
     */
    public DiscordActivity getActivity() {
        synchronized (monitor) {
            return activity;
        }
    }

    /**
     * @param activity the new activity, {@code null} clears the presence
     */
    public void setActivity(DiscordActivity activity) {
        synchronized (monitor) {
            this.activity = activity;
            dirty = true;
            monitor.notifyAll();
        }
    }

    /** Clears the presence. */
    public void clearActivity() {
        setActivity(null);
    }

    /**
     * Changes several fields of the current activity at once.
     *
     * @param changes receives a builder with the current activity and returns it
     */
    public void updateActivity(UnaryOperator<DiscordActivity.Builder> changes) {
        synchronized (monitor) {
            DiscordActivity.Builder builder = activity == null ? DiscordActivity.builder() : activity.toBuilder();
            setActivity(changes.apply(builder).build());
        }
    }

    /**
     * @param type the activity type
     */
    public void setType(DiscordActivity.Type type) {
        updateActivity(builder -> builder.type(type));
    }

    /**
     * @param details the first line, {@code null} removes it
     */
    public void setDetails(String details) {
        updateActivity(builder -> builder.details(details));
    }

    /**
     * @param state the second line, {@code null} removes it
     */
    public void setState(String state) {
        updateActivity(builder -> builder.state(state));
    }

    /**
     * @param start the start shown as elapsed time, {@code null} removes it
     */
    public void setStart(Instant start) {
        updateActivity(builder -> builder.start(start));
    }

    /** Shows the elapsed time from now on. */
    public void startNow() {
        updateActivity(DiscordActivity.Builder::startNow);
    }

    /**
     * @param end the end shown as remaining time, {@code null} removes it
     */
    public void setEnd(Instant end) {
        updateActivity(builder -> builder.end(end));
    }

    /** Removes the elapsed and remaining time. */
    public void clearTimestamps() {
        updateActivity(DiscordActivity.Builder::clearTimestamps);
    }

    /**
     * @param key  an image key of the Discord application or an image URL, {@code null} removes the image
     * @param text the tooltip
     */
    public void setLargeImage(String key, String text) {
        updateActivity(builder -> builder.largeImage(key, text));
    }

    /**
     * @param key  an image key of the Discord application or an image URL, {@code null} removes the image
     * @param text the tooltip
     */
    public void setSmallImage(String key, String text) {
        updateActivity(builder -> builder.smallImage(key, text));
    }

    /**
     * @param id   the party id
     * @param size the current party size
     * @param max  the maximum party size
     */
    public void setParty(String id, int size, int max) {
        updateActivity(builder -> builder.party(id, size, max));
    }

    /** Removes the party. */
    public void clearParty() {
        updateActivity(DiscordActivity.Builder::clearParty);
    }

    /**
     * @param buttons up to two buttons, further ones are ignored
     */
    public void setButtons(DiscordActivity.Button... buttons) {
        updateActivity(builder -> {
            builder.clearButtons();
            for (DiscordActivity.Button button : buttons) builder.button(button.label(), button.url());
            return builder;
        });
    }

    /** Removes all buttons. */
    public void clearButtons() {
        updateActivity(DiscordActivity.Builder::clearButtons);
    }

    private void run() {
        long delay = MIN_RECONNECT_DELAY.toMillis();
        while (worker == Thread.currentThread()) {
            try {
                if (!isConnected()) {
                    if (!connect()) {
                        sleep(delay);
                        delay = Math.min(delay * 2, MAX_RECONNECT_DELAY.toMillis());
                        continue;
                    }
                    delay = MIN_RECONNECT_DELAY.toMillis();
                }
                DiscordActivity next;
                synchronized (monitor) {
                    long wait = dirty ? lastUpdate + UPDATE_INTERVAL.toMillis() - System.currentTimeMillis() : IDLE_CHECK.toMillis();
                    if (wait > 0) {
                        monitor.wait(wait);
                        continue;
                    }
                    next = activity;
                    dirty = false;
                    lastUpdate = System.currentTimeMillis();
                }
                send(next);
            } catch (InterruptedException e) {
                break;
            } catch (Exception e) {
                LOGGER.warn("Presence update failed: " + e.getMessage());
            }
        }
        disconnect();
    }

    private boolean connect() {
        try {
            DiscordIpcClient connected = DiscordIpcClient.connect(clientId);
            if (worker != Thread.currentThread()) {
                connected.close();
                return false;
            }
            client = connected;
            connected.onClose().thenRun(() -> {
                if (client != connected) return;
                client = null;
                synchronized (monitor) {
                    dirty = true;
                    monitor.notifyAll();
                }
                notifyDisconnect();
            });
            synchronized (monitor) {
                dirty = true;
            }
            try {
                onReady.accept(connected.getUser());
            } catch (RuntimeException e) {
                LOGGER.warn("Ready listener failed: " + e.getMessage());
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void send(DiscordActivity next) {
        DiscordIpcClient current = client;
        if (current == null) return;
        current.setActivity(next).exceptionally(error -> {
            LOGGER.warn("Failed to set activity: " + error.getMessage());
            return null;
        });
    }

    private void disconnect() {
        DiscordIpcClient current = client;
        client = null;
        if (current == null) return;
        current.close();
        notifyDisconnect();
    }

    private void notifyDisconnect() {
        try {
            onDisconnect.run();
        } catch (RuntimeException e) {
            LOGGER.warn("Disconnect listener failed: " + e.getMessage());
        }
    }

    private static void sleep(long millis) throws InterruptedException {
        Thread.sleep(millis);
    }
}

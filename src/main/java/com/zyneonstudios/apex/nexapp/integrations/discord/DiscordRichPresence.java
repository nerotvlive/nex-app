package com.zyneonstudios.apex.nexapp.integrations.discord;

import com.zyneonstudios.apex.nexapp.logging.Logger;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * Keeps the connection to the local Discord client and sends the activity of NEX App.
 * <p>
 * Connects in the background and reconnects whenever Discord is (re)started. Updates are limited to one every four
 * seconds, quicker changes are merged into the latest one. Nothing in here throws or blocks the caller; errors are only
 * logged. What is shown is decided by {@link DiscordPresence}.
 */
public final class DiscordRichPresence {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Discord");

    /** The shortest time between two updates, Discord limits them. */
    private static final Duration UPDATE_INTERVAL = Duration.ofSeconds(4);

    /** The first wait before connecting again. */
    private static final Duration MIN_RECONNECT_DELAY = Duration.ofSeconds(2);

    /** The longest wait before connecting again, the wait doubles up to it. */
    private static final Duration MAX_RECONNECT_DELAY = Duration.ofSeconds(60);

    /** How often the connection is checked while nothing changes. */
    private static final Duration IDLE_CHECK = Duration.ofSeconds(15);

    /** The id of the Discord application. */
    private final String clientId;

    /** Guards {@link #activity}, {@link #dirty} and {@link #lastUpdate} and wakes the worker. */
    private final Object monitor = new Object();

    /** Connects and sends, {@code null} while stopped. */
    private volatile Thread worker;

    /** The connection, {@code null} while not connected. */
    private volatile DiscordIpcClient client;

    /** The activity to show, {@code null} for none. */
    private DiscordActivity activity;

    /** {@code true} if the activity changed since it was sent. */
    private boolean dirty;

    /** When the activity was sent last, in milliseconds. */
    private long lastUpdate;

    /**
     * @param clientId the id of the Discord application
     * @throws IllegalArgumentException if the id is empty
     */
    public DiscordRichPresence(String clientId) {
        if (clientId == null || clientId.isBlank()) throw new IllegalArgumentException("Discord client id is required");
        this.clientId = clientId;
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
     * @return {@code true} while connected to Discord
     */
    public boolean isConnected() {
        DiscordIpcClient current = client;
        return current != null && current.isConnected();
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

    /**
     * @return the activity that is shown or sent next, {@code null} for none
     */
    DiscordActivity activity() {
        synchronized (monitor) {
            return activity;
        }
    }

    /**
     * Connects while needed and sends the activity whenever it changed, until {@link #stop()}.
     */
    private void run() {
        long delay = MIN_RECONNECT_DELAY.toMillis();
        while (worker == Thread.currentThread()) {
            try {
                if (!isConnected()) {
                    if (!connect()) {
                        Thread.sleep(delay);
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

    /**
     * @return {@code true} if Discord answered, the activity is sent again then
     */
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
            });
            synchronized (monitor) {
                dirty = true;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * @param next the activity to send, {@code null} clears the presence
     */
    private void send(DiscordActivity next) {
        DiscordIpcClient current = client;
        if (current == null) return;
        current.setActivity(next).exceptionally(error -> {
            LOGGER.warn("Failed to set activity: " + error.getMessage());
            return null;
        });
    }

    /**
     * Closes the connection, Discord removes the presence.
     */
    private void disconnect() {
        DiscordIpcClient current = client;
        client = null;
        if (current != null) current.close();
    }
}

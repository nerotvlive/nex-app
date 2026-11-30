package com.zyneonstudios.apex.nexapp.integrations.discord;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

public final class DiscordRichPresence {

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

    public DiscordRichPresence(String clientId) {
        if (clientId == null || clientId.isBlank()) throw new IllegalArgumentException("Discord client id is required");
        this.clientId = clientId;
    }

    public void setOnReady(Consumer<DiscordUser> onReady) {
        this.onReady = onReady == null ? _ -> {} : onReady;
    }

    public void setOnDisconnect(Runnable onDisconnect) {
        this.onDisconnect = onDisconnect == null ? () -> {} : onDisconnect;
    }

    public synchronized void start() {
        if (worker != null) return;
        synchronized (monitor) {
            dirty = true;
        }
        worker = Thread.ofPlatform().daemon().name("nex-discord-presence").start(this::run);
    }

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

    public boolean isRunning() {
        return worker != null;
    }

    public boolean isConnected() {
        DiscordIpcClient current = client;
        return current != null && current.isConnected();
    }

    public DiscordUser getUser() {
        DiscordIpcClient current = client;
        return current == null ? null : current.getUser();
    }

    public DiscordActivity getActivity() {
        synchronized (monitor) {
            return activity;
        }
    }

    public void setActivity(DiscordActivity activity) {
        synchronized (monitor) {
            this.activity = activity;
            dirty = true;
            monitor.notifyAll();
        }
    }

    public void clearActivity() {
        setActivity(null);
    }

    public void updateActivity(UnaryOperator<DiscordActivity.Builder> changes) {
        synchronized (monitor) {
            DiscordActivity.Builder builder = activity == null ? DiscordActivity.builder() : activity.toBuilder();
            setActivity(changes.apply(builder).build());
        }
    }

    public void setType(DiscordActivity.Type type) {
        updateActivity(builder -> builder.type(type));
    }

    public void setDetails(String details) {
        updateActivity(builder -> builder.details(details));
    }

    public void setState(String state) {
        updateActivity(builder -> builder.state(state));
    }

    public void setStart(Instant start) {
        updateActivity(builder -> builder.start(start));
    }

    public void startNow() {
        updateActivity(DiscordActivity.Builder::startNow);
    }

    public void setEnd(Instant end) {
        updateActivity(builder -> builder.end(end));
    }

    public void clearTimestamps() {
        updateActivity(DiscordActivity.Builder::clearTimestamps);
    }

    public void setLargeImage(String key, String text) {
        updateActivity(builder -> builder.largeImage(key, text));
    }

    public void setSmallImage(String key, String text) {
        updateActivity(builder -> builder.smallImage(key, text));
    }

    public void setParty(String id, int size, int max) {
        updateActivity(builder -> builder.party(id, size, max));
    }

    public void clearParty() {
        updateActivity(DiscordActivity.Builder::clearParty);
    }

    public void setButtons(DiscordActivity.Button... buttons) {
        updateActivity(builder -> {
            builder.clearButtons();
            for (DiscordActivity.Button button : buttons) builder.button(button.label(), button.url());
            return builder;
        });
    }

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
                System.err.println("[Discord] Presence update failed: " + e.getMessage());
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
                System.err.println("[Discord] Ready listener failed: " + e.getMessage());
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
            System.err.println("[Discord] Failed to set activity: " + error.getMessage());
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
            System.err.println("[Discord] Disconnect listener failed: " + e.getMessage());
        }
    }

    private static void sleep(long millis) throws InterruptedException {
        Thread.sleep(millis);
    }
}

package com.zyneonstudios.apex.nexapp.connect;

import com.zyneonstudios.apex.connect.protocol.user.UserProfile;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The Apex Connect state the frontend sees: the connection status and the signed in user. Friends, requests,
 * conversations and messages follow in phase 2. Contains no tokens. Every change notifies the listeners.
 */
final class ApexStateStore {

    /** Called after every change. */
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    /** The connection status. */
    private ApexConnectStatus status = ApexConnectStatus.DISABLED;
    /** The signed in Apex user, {@code null} while not signed in. */
    private UserProfile user;
    /** When the next attempt starts, {@code null} if none is scheduled. */
    private Instant retryAt;
    /** The reason of a ban, {@code null} if there is none. */
    private String banReason;
    /** The end of a temporary ban, {@code null} if there is none or it is permanent. */
    private Instant banExpiresAt;

    /**
     * @param listener called after every change
     */
    void addListener(Runnable listener) {
        listeners.add(listener);
    }

    /**
     * Sets the status and clears the retry time and ban details.
     *
     * @param status the new status
     */
    void setStatus(ApexConnectStatus status) {
        synchronized (this) {
            this.status = status;
            this.retryAt = null;
            if (status != ApexConnectStatus.BANNED) {
                banReason = null;
                banExpiresAt = null;
            }
            if (status != ApexConnectStatus.CONNECTED) user = null;
        }
        changed();
    }

    /**
     * Marks the connection as established.
     *
     * @param user the signed in Apex user
     */
    void setConnected(UserProfile user) {
        synchronized (this) {
            this.status = ApexConnectStatus.CONNECTED;
            this.user = user;
            this.retryAt = null;
            this.banReason = null;
            this.banExpiresAt = null;
        }
        changed();
    }

    /**
     * Marks the connection as lost with a scheduled retry.
     *
     * @param retryAt when the next attempt starts
     */
    void setOffline(Instant retryAt) {
        synchronized (this) {
            this.status = ApexConnectStatus.OFFLINE;
            this.user = null;
            this.retryAt = retryAt;
        }
        changed();
    }

    /**
     * Marks the account as banned.
     *
     * @param reason    the reason, may be {@code null}
     * @param expiresAt the end of a temporary ban, {@code null} for permanent bans
     */
    void setBanned(String reason, Instant expiresAt) {
        synchronized (this) {
            this.status = ApexConnectStatus.BANNED;
            this.user = null;
            this.retryAt = expiresAt;
            this.banReason = reason;
            this.banExpiresAt = expiresAt;
        }
        changed();
    }

    /**
     * @return the connection status
     */
    synchronized ApexConnectStatus status() {
        return status;
    }

    /**
     * Clears everything that belongs to an account, for example on an account switch.
     */
    void clear() {
        synchronized (this) {
            user = null;
            retryAt = null;
            banReason = null;
            banExpiresAt = null;
        }
    }

    /**
     * @return the state for the frontend: {@code status}, {@code user} ({@code id}, {@code name}), {@code retryAt},
     * {@code banReason} and {@code banExpiresAt}
     */
    synchronized Map<String, Object> snapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("status", status.name().toLowerCase(java.util.Locale.ROOT));
        if (user != null) {
            Map<String, Object> profile = new LinkedHashMap<>();
            profile.put("id", user.id() == null ? null : user.id().toString());
            profile.put("name", user.name());
            snapshot.put("user", profile);
        } else {
            snapshot.put("user", null);
        }
        snapshot.put("retryAt", retryAt == null ? null : retryAt.toString());
        snapshot.put("banReason", banReason);
        snapshot.put("banExpiresAt", banExpiresAt == null ? null : banExpiresAt.toString());
        return snapshot;
    }

    /**
     * Notifies the listeners.
     */
    private void changed() {
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException ignored) {
            }
        }
    }
}

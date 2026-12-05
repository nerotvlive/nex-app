package com.zyneonstudios.apex.nexapp.connect;

import com.zyneonstudios.apex.nexapp.auth.CredentialStore;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps the Apex refresh tokens, one per Minecraft account. With a real secret store of the operating system they are
 * stored there under {@code apex-connect-<uuid>}, otherwise they only live in memory and the app signs in again
 * through the Mojang join after a restart. They are never written to a file and never logged.
 */
final class TokenStore {

    /** The prefix of the keys in the secret store. */
    private static final String KEY_PREFIX = "apex-connect-";

    /** The secret store of the operating system. */
    private final CredentialStore credentials;
    /** The tokens while there is no real secret store. */
    private final Map<String, String> memory = new ConcurrentHashMap<>();

    /**
     * @param credentials the secret store of the operating system
     */
    TokenStore(CredentialStore credentials) {
        this.credentials = credentials;
    }

    /**
     * @param uuid the Minecraft profile id
     * @return the refresh token or {@code null} if there is none
     */
    String load(String uuid) {
        String key = key(uuid);
        String token = memory.get(key);
        if (token != null || !credentials.isPersistent()) return token;
        return credentials.load(key);
    }

    /**
     * Replaces the refresh token of an account.
     *
     * @param uuid  the Minecraft profile id
     * @param token the new refresh token
     */
    void save(String uuid, String token) {
        String key = key(uuid);
        if (credentials.isPersistent()) {
            memory.remove(key);
            credentials.save(key, token);
        } else {
            memory.put(key, token);
        }
    }

    /**
     * Deletes the refresh token of an account.
     *
     * @param uuid the Minecraft profile id
     */
    void delete(String uuid) {
        String key = key(uuid);
        memory.remove(key);
        credentials.delete(key);
    }

    /**
     * @param uuid the Minecraft profile id, with or without dashes
     * @return the key in the secret store
     */
    private static String key(String uuid) {
        return KEY_PREFIX + uuid.replace("-", "").toLowerCase(Locale.ROOT);
    }
}

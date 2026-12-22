package com.zyneonstudios.apex.nexapp.auth;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Stores the refresh tokens of the signed in accounts.
 * <p>
 * Tokens are kept in the secret store of the operating system: files encrypted with DPAPI on Windows, the Keychain
 * on macOS and the Secret Service (libsecret) on Linux. The native stores are accessed through the Foreign Function
 * and Memory API, no extra library is needed. If the store isn't available, tokens only live in memory and the
 * accounts have to sign in again after a restart. Tokens are never written to disk unencrypted and never logged.
 */
public final class CredentialStore {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Accounts");

    /** The service name the tokens are stored under. */
    public static final String SERVICE = "NEX App Accounts";

    /** The allowed keys. */
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    /** The tokens kept in memory, also when the system store fails. */
    private final Map<String, String> memory = new ConcurrentHashMap<>();
    /** The secret store of the system. */
    private final SecretBackend backend;
    /** {@code true} once the secret store failed. */
    private volatile boolean failing;
    /** {@code false} if tokens are only kept in memory. */
    private volatile boolean remember = true;

    /**
     * Returns the directory for the encrypted token files, {@code <data>/.secrets}, and hides it on Windows; on macOS and Linux the dot hides it.
     *
     * @param dataDirectory the data directory of the app
     * @return the directory
     */
    public static Path prepareDirectory(Path dataDirectory) {
        Path directory = dataDirectory.resolve(".secrets");
        try {
            if (OperatingSystem.isWindows()) {
                Files.createDirectories(directory);
                Files.setAttribute(directory, "dos:hidden", true);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Failed to prepare the secrets directory: " + e.getMessage());
        }
        return directory;
    }

    /**
     * Opens the secret store of the operating system.
     *
     * @param directory the directory for the encrypted token files on Windows
     */
    public CredentialStore(Path directory) {
        this(SERVICE, directory);
    }

    /**
     * Opens the secret store of the operating system for another kind of secrets than the accounts.
     *
     * @param service   the service name the secrets are grouped under
     * @param directory the directory for the encrypted files on Windows, one per service
     */
    public CredentialStore(String service, Path directory) {
        SecretBackend opened = null;
        try {
            opened = SecretBackend.create(service, directory);
        } catch (RuntimeException | LinkageError e) {
            LOGGER.warn("The system secret store is not available, accounts won't be remembered after a restart: " + e.getMessage());
        }
        backend = opened;
    }

    /**
     * Loads a token.
     *
     * @param key the account key, usually the profile id
     * @return the token or {@code null} if there is none or it couldn't be read
     */
    public String load(String key) {
        checkKey(key);
        String token = memory.get(key);
        if (token != null || backend == null) return token;
        try {
            token = backend.read(key);
            failing = false;
            if (token != null) memory.put(key, token);
            return token;
        } catch (RuntimeException | LinkageError e) {
            report("read", e);
            return null;
        }
    }

    /**
     * Saves a token, replacing an existing one. If the system store fails, the token is still kept in memory.
     *
     * @param key   the account key, usually the profile id
     * @param token the token, {@code null} deletes it
     */
    public void save(String key, String token) {
        checkKey(key);
        if (token == null || token.isEmpty()) {
            delete(key);
            return;
        }
        memory.put(key, token);
        if (backend == null || !remember) return;
        try {
            backend.write(key, token);
            failing = false;
        } catch (RuntimeException | LinkageError e) {
            report("save", e);
        }
    }

    /**
     * Deletes a token.
     *
     * @param key the account key, usually the profile id
     */
    public void delete(String key) {
        checkKey(key);
        memory.remove(key);
        if (backend == null) return;
        try {
            backend.delete(key);
            failing = false;
        } catch (RuntimeException | LinkageError e) {
            report("delete", e);
        }
    }

    /**
     * @return {@code true} if tokens are stored in the system store and survive a restart, {@code false} if there is
     * no system store or the last access to it failed
     */
    public boolean isPersistent() {
        return backend != null && !failing && remember;
    }

    /**
     * @return {@code true} if a secret store of the operating system is available at all
     */
    public boolean hasSystemStore() {
        return backend != null;
    }

    /**
     * @return {@code true} if tokens are written to the system store, see {@link #setRemember(boolean)}
     */
    public boolean isRemember() {
        return remember;
    }

    /**
     * Chooses whether tokens are written to the system store. Turning it off deletes the tokens known in memory from
     * the system store but keeps them in memory, so the current session stays signed in until NEX App exits. Turning
     * it on writes them back.
     *
     * @param remember {@code true} to keep sign-ins across restarts
     */
    public void setRemember(boolean remember) {
        this.remember = remember;
        if (backend == null) return;
        for (Map.Entry<String, String> entry : memory.entrySet()) {
            try {
                if (remember) backend.write(entry.getKey(), entry.getValue());
                else backend.delete(entry.getKey());
                failing = false;
            } catch (RuntimeException | LinkageError e) {
                report(remember ? "save" : "delete", e);
            }
        }
    }

    /**
     * @return the name of the used system store or {@code null} if tokens only live in memory
     */
    public String getStoreName() {
        return backend == null ? null : backend.name();
    }

    /**
     * @param key a key
     * @throws IllegalArgumentException if it isn't allowed
     */
    private static void checkKey(String key) {
        if (key == null || !KEY.matcher(key).matches()) throw new IllegalArgumentException("Invalid credential key");
    }

    /**
     * Logs that the secret store failed and remembers it.
     *
     * @param action what was done, for example {@code read}
     * @param e      the error
     */
    private void report(String action, Throwable e) {
        failing = true;
        LOGGER.error("Failed to " + action + " a token in " + backend.name() + ": " + e.getMessage());
    }
}

package com.zyneonstudios.apex.nexapp.auth;

import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;

import java.nio.file.Path;

/**
 * A secret store of the operating system, accessed through the Foreign Function and Memory API.
 * <p>
 * Every method may block, for example while the system asks the user to unlock the store, so call them from a
 * background thread. Failures are reported as {@link SecretStoreException}, a secret that doesn't exist is not a
 * failure.
 */
sealed interface SecretBackend permits WindowsSecretBackend, MacSecretBackend, LinuxSecretBackend {

    /**
     * Reads a secret.
     *
     * @param key the key, only letters, digits, {@code -} and {@code _}
     * @return the secret or {@code null} if there is none
     * @throws SecretStoreException if the store failed
     */
    String read(String key);

    /**
     * Writes a secret, replacing an existing one.
     *
     * @param key    the key, only letters, digits, {@code -} and {@code _}
     * @param secret the secret
     * @throws SecretStoreException if the store failed
     */
    void write(String key, String secret);

    /**
     * Deletes a secret. Deleting a secret that doesn't exist does nothing.
     *
     * @param key the key, only letters, digits, {@code -} and {@code _}
     * @throws SecretStoreException if the store failed
     */
    void delete(String key);

    /**
     * @return a short name of the store for log messages
     */
    String name();

    /**
     * Creates the backend of the current operating system.
     *
     * @param service   the service name the secrets are grouped under
     * @param directory the directory for stores that keep encrypted files (Windows)
     * @return the backend
     * @throws SecretStoreException if the store of this system can't be used
     */
    static SecretBackend create(String service, Path directory) {
        try {
            return switch (OperatingSystem.current()) {
                case WINDOWS -> new WindowsSecretBackend(directory);
                case MACOS -> new MacSecretBackend(service);
                case LINUX -> new LinuxSecretBackend(service);
                default -> throw new SecretStoreException("No secret store for " + OperatingSystem.current());
            };
        } catch (SecretStoreException e) {
            throw e;
        } catch (Throwable e) {
            throw new SecretStoreException("The secret store can't be loaded: " + e.getMessage(), e);
        }
    }

    /**
     * A failure of the secret store.
     */
    final class SecretStoreException extends RuntimeException {

        /**
         * @param message the message, must not contain secrets
         */
        SecretStoreException(String message) {
            super(message);
        }

        /**
         * @param message the message, must not contain secrets
         * @param cause   the cause
         */
        SecretStoreException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}

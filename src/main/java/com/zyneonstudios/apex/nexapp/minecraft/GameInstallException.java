package com.zyneonstudios.apex.nexapp.minecraft;

import java.io.IOException;

/**
 * Thrown when a game can't be installed or launched, for example because a version doesn't exist or a file is
 * missing.
 */
public class GameInstallException extends IOException {

    /**
     * @param message what went wrong
     */
    public GameInstallException(String message) {
        super(message);
    }

    /**
     * @param message what went wrong
     * @param cause   the underlying error
     */
    public GameInstallException(String message, Throwable cause) {
        super(message, cause);
    }
}

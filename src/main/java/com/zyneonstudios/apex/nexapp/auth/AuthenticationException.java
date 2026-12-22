package com.zyneonstudios.apex.nexapp.auth;

/**
 * Thrown when signing in or refreshing a Microsoft account fails.
 */
public class AuthenticationException extends Exception {

    /** {@code true} if the account has to sign in again. */
    private final boolean loginRequired;

    /**
     * @param message       what went wrong
     * @param loginRequired {@code true} if the stored credentials are no longer valid and the user has to sign in again
     */
    public AuthenticationException(String message, boolean loginRequired) {
        super(message);
        this.loginRequired = loginRequired;
    }

    /**
     * @param message what went wrong
     * @param cause   the underlying error
     */
    public AuthenticationException(String message, Throwable cause) {
        super(message, cause);
        this.loginRequired = false;
    }

    /**
     * @return {@code true} if the stored credentials are no longer valid and the user has to sign in again
     */
    public boolean isLoginRequired() {
        return loginRequired;
    }
}

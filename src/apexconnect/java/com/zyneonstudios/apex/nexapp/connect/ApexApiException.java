package com.zyneonstudios.apex.nexapp.connect;

import com.zyneonstudios.apex.connect.protocol.error.ErrorCode;

import java.time.Duration;
import java.time.Instant;

/**
 * An error answer of the Apex server, read from its problem response.
 */
final class ApexApiException extends Exception {

    /** The HTTP status. */
    private final int status;
    /** The stable error code, {@link ErrorCode#UNKNOWN} if the server sent none or an unknown one. */
    private final ErrorCode code;
    /** How long to wait before trying again, {@code null} if the server didn't say. */
    private final Duration retryAfter;
    /** The reason of a ban, {@code null} if this is no ban. */
    private final String banReason;
    /** The end of a temporary ban, {@code null} for permanent bans or if this is no ban. */
    private final Instant banExpiresAt;

    /**
     * @param status       the HTTP status
     * @param code         the error code
     * @param detail       the detail of the problem response, may be {@code null}
     * @param retryAfter   the delay of the {@code Retry-After} header, may be {@code null}
     * @param banReason    the reason of a ban, may be {@code null}
     * @param banExpiresAt the end of a temporary ban, may be {@code null}
     */
    ApexApiException(int status, ErrorCode code, String detail, Duration retryAfter, String banReason, Instant banExpiresAt) {
        super("HTTP " + status + " " + code.code() + (detail == null || detail.isBlank() ? "" : ": " + detail));
        this.status = status;
        this.code = code;
        this.retryAfter = retryAfter;
        this.banReason = banReason;
        this.banExpiresAt = banExpiresAt;
    }

    /**
     * @return the HTTP status
     */
    int status() {
        return status;
    }

    /**
     * @return the error code
     */
    ErrorCode code() {
        return code;
    }

    /**
     * @return the delay of the {@code Retry-After} header, {@code null} if there was none
     */
    Duration retryAfter() {
        return retryAfter;
    }

    /**
     * @return the reason of a ban, {@code null} if there is none
     */
    String banReason() {
        return banReason;
    }

    /**
     * @return the end of a temporary ban, {@code null} if there is none
     */
    Instant banExpiresAt() {
        return banExpiresAt;
    }
}

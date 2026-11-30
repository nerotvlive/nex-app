package com.zyneonstudios.apex.nexapp.logging;

import java.util.Locale;

/**
 * The severity of a {@link LogEntry}.
 */
public enum LogLevel {

    /** Details for developers, only handled in development mode. */
    DEBUG,
    /** Normal information about what the application does. */
    INFO,
    /** Something went wrong, but the application could handle it. */
    WARN,
    /** Something failed that the user should know about. Errors are shown as notifications. */
    ERROR;

    /**
     * Reads a level name, case is ignored.
     *
     * @param name     the name, for example {@code "warn"}
     * @param fallback the level for unknown names
     * @return the level
     */
    public static LogLevel parse(String name, LogLevel fallback) {
        if (name == null) return fallback;
        return switch (name.trim().toUpperCase(Locale.ROOT)) {
            case "DEBUG", "TRACE" -> DEBUG;
            case "INFO", "LOG" -> INFO;
            case "WARN", "WARNING" -> WARN;
            case "ERROR", "FATAL" -> ERROR;
            default -> fallback;
        };
    }

    /**
     * @param other the level to compare with
     * @return {@code true} if this level is as severe as the other one or more
     */
    public boolean isAtLeast(LogLevel other) {
        return compareTo(other) >= 0;
    }
}

package com.zyneonstudios.apex.nexapp.logging;

/**
 * A single log message.
 *
 * @param timestamp  when it was logged, in milliseconds since the epoch
 * @param level      the severity
 * @param source     where it comes from, for example {@code Accounts} or {@code ui/SkinEditor} for the frontend
 * @param message    the message
 * @param stackTrace the stack trace of the error, {@code null} if there is none
 */
public record LogEntry(long timestamp, LogLevel level, String source, String message, String stackTrace) {
}

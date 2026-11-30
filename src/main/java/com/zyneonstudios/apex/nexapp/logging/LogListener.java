package com.zyneonstudios.apex.nexapp.logging;

/**
 * Receives every handled log entry, see {@link Logger#addListener(LogListener)}.
 * <p>
 * Listeners are called on the thread that logged. They should return quickly and must not throw. Messages logged
 * while a listener runs are only written to the console and the log file, so a listener can't cause an endless loop.
 */
@FunctionalInterface
public interface LogListener {

    /**
     * @param entry the log entry
     */
    void onLog(LogEntry entry);
}

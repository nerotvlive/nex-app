package com.zyneonstudios.apex.nexapp.logging;

import java.io.IOException;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The logger of NEX App, used instead of {@code System.out} and {@code System.err}.
 * <p>
 * Every class gets its logger with {@link #get(String)} or {@link #get(Class)}:
 * <pre>{@code
 * private static final Logger LOGGER = Logger.get("Accounts");
 * LOGGER.debug("Signed in as {}", name);
 * LOGGER.error("Failed to save {}", file, exception);
 * }</pre>
 * {@code {}} is replaced with the arguments in order. A {@link Throwable} as last argument is logged with its stack
 * trace.
 * <p>
 * Entries go to the console, the log file (see {@link #writeToFile(Path)}), the recent history and all
 * {@link LogListener listeners}. {@link LogLevel#DEBUG} entries are only handled in development mode
 * ({@link #setDebug(boolean)}). Listeners make the logger extensible: the notification system turns errors into
 * notifications and the windows forward entries to the frontend, which also logs through the same logger.
 */
public final class Logger {

    /** How many entries {@link #getHistory()} keeps. */
    public static final int HISTORY_SIZE = 500;

    /** The standard output, kept before anything can replace it. */
    private static final PrintStream OUT = System.out;
    /** The error output, kept before anything can replace it. */
    private static final PrintStream ERR = System.err;
    /** The time format of the lines. */
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault());
    /** The loggers by source. */
    private static final Map<String, Logger> loggers = new ConcurrentHashMap<>();
    /** Get every message. */
    private static final List<LogListener> listeners = new CopyOnWriteArrayList<>();
    /** The latest messages, at most {@link #HISTORY_SIZE}. */
    private static final Deque<LogEntry> history = new ArrayDeque<>(HISTORY_SIZE);
    /** {@code true} while a message is handed to the listeners, so their own messages don't loop. */
    private static final ThreadLocal<Boolean> dispatching = ThreadLocal.withInitial(() -> false);
    /** {@code true} if debug messages are shown. */
    private static volatile boolean debug = false;
    /** The log file, {@code null} if none is written. */
    private static volatile LogFile file;

    /** The name shown with every message. */
    private final String source;

    /** @param source the name shown with every message */
    private Logger(String source) {
        this.source = source;
    }

    /**
     * @param source the name shown with every message, for example {@code Accounts}
     * @return the logger of the source
     */
    public static Logger get(String source) {
        String name = source == null || source.isBlank() ? "NEX App" : source.trim();
        return loggers.computeIfAbsent(name, Logger::new);
    }

    /**
     * @param type the class, its simple name is used as source
     * @return the logger of the class
     */
    public static Logger get(Class<?> type) {
        return get(type.getSimpleName());
    }

    /**
     * @return the source of this logger
     */
    public String getSource() {
        return source;
    }

    /**
     * Logs details for developers. Ignored unless the development mode is active.
     *
     * @param message the message, {@code {}} is replaced with the arguments
     * @param args    the arguments, a {@link Throwable} as last argument is logged with its stack trace
     */
    public void debug(String message, Object... args) {
        log(LogLevel.DEBUG, message, args);
    }

    /**
     * Logs normal information.
     *
     * @param message the message, {@code {}} is replaced with the arguments
     * @param args    the arguments, a {@link Throwable} as last argument is logged with its stack trace
     */
    public void info(String message, Object... args) {
        log(LogLevel.INFO, message, args);
    }

    /**
     * Logs a problem the application could handle.
     *
     * @param message the message, {@code {}} is replaced with the arguments
     * @param args    the arguments, a {@link Throwable} as last argument is logged with its stack trace
     */
    public void warn(String message, Object... args) {
        log(LogLevel.WARN, message, args);
    }

    /**
     * Logs an error the user should know about. Errors are shown as notifications.
     *
     * @param message the message, {@code {}} is replaced with the arguments
     * @param args    the arguments, a {@link Throwable} as last argument is logged with its stack trace
     */
    public void error(String message, Object... args) {
        log(LogLevel.ERROR, message, args);
    }

    /**
     * Logs a message.
     *
     * @param level   the severity
     * @param message the message, {@code {}} is replaced with the arguments
     * @param args    the arguments, a {@link Throwable} as last argument is logged with its stack trace
     */
    public void log(LogLevel level, String message, Object... args) {
        if (level == LogLevel.DEBUG && !debug) return;
        Throwable error = args.length > 0 && args[args.length - 1] instanceof Throwable t && placeholders(message) < args.length ? t : null;
        dispatch(new LogEntry(System.currentTimeMillis(), level, source, format(message, args), error == null ? null : stackTrace(error)), true);
    }

    /**
     * Handles a complete entry, for example one from the frontend or another logging system.
     *
     * @param entry   the entry
     * @param console {@code false} if the entry was already printed to the console by its origin
     */
    public static void dispatch(LogEntry entry, boolean console) {
        if (entry.level() == LogLevel.DEBUG && !debug) return;
        String line = format(entry);
        if (console) (entry.level().isAtLeast(LogLevel.WARN) ? ERR : OUT).println(line);
        LogFile logFile = file;
        if (logFile != null) logFile.write(line);
        synchronized (history) {
            if (history.size() >= HISTORY_SIZE) history.removeFirst();
            history.addLast(entry);
        }
        if (dispatching.get()) return;
        dispatching.set(true);
        try {
            for (LogListener listener : listeners) {
                try {
                    listener.onLog(entry);
                } catch (Throwable e) {
                    ERR.println("Log listener failed: " + e);
                }
            }
        } finally {
            dispatching.set(false);
        }
    }

    /**
     * @param listener receives every handled entry
     */
    public static void addListener(LogListener listener) {
        listeners.add(listener);
    }

    /**
     * @param listener the listener to remove
     */
    public static void removeListener(LogListener listener) {
        listeners.remove(listener);
    }

    /**
     * @return the last {@value #HISTORY_SIZE} entries, oldest first
     */
    public static List<LogEntry> getHistory() {
        synchronized (history) {
            return new ArrayList<>(history);
        }
    }

    /**
     * @param enabled {@code true} to handle {@link LogLevel#DEBUG} entries, set in development mode
     */
    public static void setDebug(boolean enabled) {
        debug = enabled;
    }

    /**
     * @return {@code true} if {@link LogLevel#DEBUG} entries are handled
     */
    public static boolean isDebug() {
        return debug;
    }

    /**
     * Also writes the log to {@code latest.log} in the directory. The file of the last start is renamed to
     * {@code previous.log}.
     *
     * @param directory the log directory
     */
    public static synchronized void writeToFile(Path directory) {
        if (file != null) file.close();
        try {
            file = new LogFile(directory, ERR);
        } catch (IOException e) {
            file = null;
            get("Logger").warn("Failed to create the log file in {}: {}", directory, e.getMessage());
        }
    }

    /** Closes the log file, called when the application stops. */
    public static synchronized void close() {
        if (file != null) file.close();
        file = null;
    }

    /**
     * @param entry a message
     * @return it as a log line, with stack trace if there is one
     */
    private static String format(LogEntry entry) {
        StringBuilder line = new StringBuilder()
                .append('[').append(TIME.format(Instant.ofEpochMilli(entry.timestamp()))).append("] [")
                .append(entry.level()).append("] [").append(entry.source()).append("] ")
                .append(entry.message());
        if (entry.stackTrace() != null) line.append(System.lineSeparator()).append(entry.stackTrace().stripTrailing());
        return line.toString();
    }

    /**
     * @param message a message with {@code {}} placeholders
     * @param args    the values for the placeholders
     * @return the message with the values filled in
     */
    private static String format(String message, Object... args) {
        if (message == null) return "null";
        if (args.length == 0 || !message.contains("{}")) return message;
        StringBuilder result = new StringBuilder(message.length() + 32);
        int start = 0;
        int index = 0;
        int found;
        while (index < args.length && (found = message.indexOf("{}", start)) >= 0) {
            result.append(message, start, found).append(args[index++]);
            start = found + 2;
        }
        return result.append(message, start, message.length()).toString();
    }

    /**
     * @param message a message
     * @return how many {@code {}} placeholders it has
     */
    private static int placeholders(String message) {
        if (message == null) return 0;
        int count = 0;
        for (int i = message.indexOf("{}"); i >= 0; i = message.indexOf("{}", i + 2)) count++;
        return count;
    }

    /**
     * @param error an error
     * @return its stack trace as text
     */
    private static String stackTrace(Throwable error) {
        StringWriter writer = new StringWriter();
        error.printStackTrace(new PrintWriter(writer));
        return writer.toString();
    }
}

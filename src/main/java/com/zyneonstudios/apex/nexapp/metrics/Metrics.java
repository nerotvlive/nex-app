package com.zyneonstudios.apex.nexapp.metrics;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Collects measurements while the app measures itself ({@code --measure}, only through the Gradle task
 * {@code measure}, never in a normal start, not in development mode either): when the startup phases were reached, how long
 * IPC commands take, how long page switches take, the memory of the Java process and what the frontend reports (its
 * memory, DOM size and long tasks).
 * <p>
 * Startup marks are always kept in memory, they cost nothing. Everything else only counts after {@link #enable(Path)},
 * which also writes one JSON object per line into {@code <app>/metrics/<start of the session>.jsonl}: the session, the
 * marks, page switches, frontend samples, the results of the measured steps ({@link #result}) and every
 * {@link #SNAPSHOT_INTERVAL} milliseconds a snapshot with the memory and the command times. None of the methods throw.
 */
public final class Metrics {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Metrics");

    /** How often a snapshot is written to the file, in milliseconds. */
    public static final long SNAPSHOT_INTERVAL = 30_000;

    /** How many page switches are kept for the snapshot. */
    private static final int PAGE_HISTORY = 30;

    /** How many commands the snapshot lists, the slowest in total first. */
    private static final int COMMAND_LIMIT = 25;

    /** The names of the files, the local start time of the session. */
    private static final DateTimeFormatter FILE_NAME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    /** The measurements of this process. */
    private static final Metrics INSTANCE = new Metrics();

    /** When the Java virtual machine started, epoch milliseconds. */
    private final long jvmStart = ManagementFactory.getRuntimeMXBean().getStartTime();

    /**
     * When the process started, epoch milliseconds. The launchers of the installers load Java into their own process,
     * so this is the moment the user started the app, before the launcher and Java ran. Falls back to the start of
     * Java where the system doesn't tell it precisely.
     */
    private final long processStart = processStart(jvmStart);

    /** The startup marks: name and epoch milliseconds, in the order they were reached. */
    private final Map<String, Long> marks = new LinkedHashMap<>();

    /** The times of the IPC commands by name. */
    private final Map<String, CommandStats> commands = new ConcurrentHashMap<>();

    /** Actions waiting for a mark, by the name of the mark. */
    private final Map<String, List<Runnable>> markActions = new LinkedHashMap<>();

    /** The last page switches, the newest last. */
    private final Deque<ObjectNode> pages = new ArrayDeque<>();

    /** The last sample of the frontend, {@code null} before the first. */
    private volatile ObjectNode frontend;

    /** The file the session is written to, {@code null} while the measurements are off. */
    private volatile Path file;

    /**
     * The times of one IPC command.
     */
    private static final class CommandStats {

        /** How often the command ran. */
        private long count;

        /** The time of all calls together, in nanoseconds. */
        private long total;

        /** The longest call, in nanoseconds. */
        private long max;

        /** Creates empty times. */
        private CommandStats() {
        }

        /**
         * @param nanos the time of one call
         */
        private synchronized void add(long nanos) {
            count++;
            total += nanos;
            max = Math.max(max, nanos);
        }

        /**
         * @param name the command name
         * @return the times as JSON: name, count, average, longest and total in milliseconds
         */
        private synchronized ObjectNode json(String name) {
            ObjectNode node = Json.object();
            node.put("name", name);
            node.put("count", count);
            node.put("avgMs", round(count == 0 ? 0 : total / (double) count / 1_000_000));
            node.put("maxMs", round(max / 1_000_000.0));
            node.put("totalMs", round(total / 1_000_000.0));
            return node;
        }

        /**
         * @return the time of all calls, for sorting
         */
        private synchronized long total() {
            return total;
        }
    }

    /** Only one instance, see {@link #get()}. The first mark is the start of Java, {@code jvmStart}. */
    private Metrics() {
        marks.put("jvmStart", jvmStart);
    }

    /**
     * @return the measurements of this process
     */
    public static Metrics get() {
        return INSTANCE;
    }

    /**
     * @return {@code true} once the measurements are written to a file
     */
    public boolean enabled() {
        return file != null;
    }

    /**
     * Turns the measurements on: the session file is created, the marks reached so far are written and a background
     * thread writes a snapshot every {@link #SNAPSHOT_INTERVAL} milliseconds. Only the first call has an effect.
     *
     * @param directory the folder of the files, usually {@code <app>/metrics}
     */
    public synchronized void enable(Path directory) {
        if (file != null) return;
        try {
            Files.createDirectories(directory);
            file = directory.resolve(LocalDateTime.now().format(FILE_NAME) + ".jsonl");
        } catch (IOException e) {
            LOGGER.warn("Couldn't create the metrics folder: " + e.getMessage());
            return;
        }
        ObjectNode session = event("session");
        session.put("processStart", processStart);
        session.put("jvmStart", jvmStart);
        session.put("javaVersion", System.getProperty("java.version"));
        session.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version"));
        write(session);
        for (Map.Entry<String, Long> mark : marks.entrySet()) {
            write(markEvent(mark.getKey(), mark.getValue()));
        }
        Thread.ofPlatform().daemon().name("nex-metrics").start(() -> {
            while (true) {
                try {
                    Thread.sleep(SNAPSHOT_INTERVAL);
                } catch (InterruptedException e) {
                    return;
                }
                ObjectNode snapshot = snapshot();
                snapshot.put("type", "snapshot");
                write(snapshot);
            }
        });
        LOGGER.info("Writing measurements to " + file);
    }

    /**
     * @param fallback the start of Java, epoch milliseconds
     * @return when this process started, epoch milliseconds, the fallback if the system doesn't tell or names a time
     * after it, and on Linux: there Java counts the start from the boot time in whole seconds, which is up to a second
     * off
     */
    private static long processStart(long fallback) {
        if (OperatingSystem.isLinux()) return fallback;
        try {
            long start = ProcessHandle.current().info().startInstant().map(Instant::toEpochMilli).orElse(fallback);
            return Math.min(start, fallback);
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /**
     * Remembers that a startup phase was reached now. A name only counts the first time.
     *
     * @param name the phase, for example {@code backendReady}
     */
    public void mark(String name) {
        mark(name, System.currentTimeMillis());
    }

    /**
     * Remembers when a startup phase was reached. A name only counts the first time.
     *
     * @param name the phase, for example {@code firstPage}
     * @param at   when, epoch milliseconds; a time before the process start or in the future is ignored
     */
    public void mark(String name, long at) {
        if (name == null || name.isBlank() || name.length() > 64) return;
        if (at < processStart || at > System.currentTimeMillis() + 60_000) return;
        List<Runnable> actions;
        synchronized (this) {
            if (marks.containsKey(name)) return;
            marks.put(name, at);
            actions = markActions.remove(name);
        }
        if (enabled()) write(markEvent(name, at));
        if (actions == null) return;
        for (Runnable action : actions) {
            run(action);
        }
    }

    /**
     * Runs an action once a startup phase is reached, at once if it already was. The action runs on the thread that
     * reaches the mark and must be short.
     *
     * @param name   the phase, for example {@code firstPage}
     * @param action what to do
     */
    public void onMark(String name, Runnable action) {
        synchronized (this) {
            if (!marks.containsKey(name)) {
                markActions.computeIfAbsent(name, _ -> new ArrayList<>()).add(action);
                return;
            }
        }
        run(action);
    }

    /**
     * Runs an action that waited for a mark, an error is only logged.
     *
     * @param action the action
     */
    private static void run(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            LOGGER.warn("An action after a mark failed: " + e.getMessage());
        }
    }

    /**
     * Counts one call of an IPC command, only while the measurements are on.
     *
     * @param command the command name
     * @param nanos   how long it took
     */
    public void command(String command, long nanos) {
        if (!enabled() || command == null) return;
        commands.computeIfAbsent(command, _ -> new CommandStats()).add(nanos);
    }

    /**
     * Remembers a page switch of the frontend, only while the measurements are on.
     *
     * @param path  the page
     * @param ms    how long it took until the page was drawn, in milliseconds
     * @param first {@code true} if the page was shown the first time in its tab, so it was created
     */
    public void page(String path, double ms, boolean first) {
        if (!enabled() || path == null) return;
        ObjectNode page = event("page");
        page.put("path", path.length() > 200 ? path.substring(0, 200) : path);
        page.put("ms", round(ms));
        page.put("first", first);
        synchronized (pages) {
            pages.addLast(page);
            while (pages.size() > PAGE_HISTORY) pages.removeFirst();
        }
        write(page);
    }

    /**
     * Remembers a sample of the frontend, only while the measurements are on.
     *
     * @param values the numbers of the sample, for example {@code jsHeapMb} and {@code domNodes}
     */
    public void frontend(JsonNode values) {
        if (!enabled() || values == null || !values.isObject()) return;
        ObjectNode sample = event("frontend");
        for (Map.Entry<String, JsonNode> entry : values.properties()) {
            if (entry.getValue().isNumber() && entry.getKey().length() <= 32) sample.set(entry.getKey(), entry.getValue());
        }
        frontend = sample;
        write(sample);
    }

    /**
     * Writes the result of a measured step, only while the measurements are on.
     *
     * @param phase  the part of the measurement, for example {@code pages}
     * @param name   what was measured in it, for example the page
     * @param values the numbers, for example {@code ms} or {@code heapPeakMb}
     */
    public void result(String phase, String name, Map<String, ? extends Number> values) {
        if (!enabled() || phase == null || name == null || values == null) return;
        ObjectNode result = event("measure");
        result.put("phase", phase.length() > 64 ? phase.substring(0, 64) : phase);
        result.put("name", name.length() > 200 ? name.substring(0, 200) : name);
        for (Map.Entry<String, ? extends Number> value : values.entrySet()) {
            if (value.getKey() == null || value.getKey().length() > 32 || value.getValue() == null) continue;
            result.put(value.getKey(), round(value.getValue().doubleValue()));
        }
        write(result);
    }

    /**
     * @return what is known now: the startup phases (milliseconds after the process start), the memory of the Java
     * process, the slowest commands, the last page switches and the last frontend sample
     */
    public ObjectNode snapshot() {
        ObjectNode snapshot = event("snapshot");
        snapshot.put("enabled", enabled());
        ObjectNode startup = snapshot.putObject("startup");
        synchronized (this) {
            for (Map.Entry<String, Long> mark : marks.entrySet()) {
                startup.put(mark.getKey(), mark.getValue() - processStart);
            }
        }
        MemoryUsage heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        MemoryUsage nonHeap = ManagementFactory.getMemoryMXBean().getNonHeapMemoryUsage();
        ObjectNode memory = snapshot.putObject("memory");
        memory.put("heapUsedMb", megabytes(heap.getUsed()));
        memory.put("heapCommittedMb", megabytes(heap.getCommitted()));
        memory.put("heapMaxMb", megabytes(heap.getMax()));
        memory.put("nonHeapUsedMb", megabytes(nonHeap.getUsed()));
        memory.put("threads", ManagementFactory.getThreadMXBean().getThreadCount());
        memory.put("uptimeS", (System.currentTimeMillis() - processStart) / 1000);
        List<Map.Entry<String, CommandStats>> sorted = new ArrayList<>(commands.entrySet());
        sorted.sort(Comparator.comparingLong((Map.Entry<String, CommandStats> entry) -> entry.getValue().total()).reversed());
        ArrayNode slowest = snapshot.putArray("commands");
        for (Map.Entry<String, CommandStats> entry : sorted.subList(0, Math.min(COMMAND_LIMIT, sorted.size()))) {
            slowest.add(entry.getValue().json(entry.getKey()));
        }
        ArrayNode recent = snapshot.putArray("pages");
        synchronized (pages) {
            pages.forEach(recent::add);
        }
        ObjectNode last = frontend;
        if (last != null) snapshot.set("frontend", last);
        return snapshot;
    }

    /**
     * @param type the type of the event
     * @return a new event with its type and time
     */
    private static ObjectNode event(String type) {
        ObjectNode event = Json.object();
        event.put("type", type);
        event.put("at", System.currentTimeMillis());
        return event;
    }

    /**
     * @param name the phase
     * @param at   when it was reached, epoch milliseconds
     * @return the mark as event, with the milliseconds after the process start
     */
    private ObjectNode markEvent(String name, long at) {
        ObjectNode event = event("mark");
        event.put("name", name);
        event.put("ms", at - processStart);
        return event;
    }

    /**
     * Appends an event to the session file.
     *
     * @param event the event
     */
    private void write(ObjectNode event) {
        Path target = file;
        if (target == null) return;
        synchronized (this) {
            try {
                Files.writeString(target, event + System.lineSeparator(), StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                LOGGER.warn("Couldn't write a measurement: " + e.getMessage());
            }
        }
    }

    /**
     * @param bytes a size in bytes
     * @return the size in megabytes, rounded to one decimal
     */
    private static double megabytes(long bytes) {
        return Math.round(bytes / 1024.0 / 1024.0 * 10) / 10.0;
    }

    /**
     * @param value a number
     * @return the number rounded to two decimals
     */
    private static double round(double value) {
        return Math.round(value * 100) / 100.0;
    }
}

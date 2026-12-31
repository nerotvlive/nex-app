package com.zyneonstudios.apex.nexapp.downloads;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The download queue of the app. Every user operation (a Java runtime, an app update, a Minecraft installation) is one
 * group ({@link Job}). Only the first group of the queue transfers, also while it is paused; the others wait.
 * <p>
 * All state is guarded by the monitor of this manager. Producers wait on it for their turn, and every change of the
 * queue wakes them with {@code notifyAll()}. Java and update groups are written to {@code .downloads/queue.json}, so
 * they continue after a restart.
 */
public final class DownloadManager {

    /** The queue shared by all windows and producers. */
    public static final DownloadManager INSTANCE = new DownloadManager();

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Downloads");

    /** The group of the current producer thread and its file workers. */
    private static final ScopedValue<Job> CURRENT = ScopedValue.newInstance();

    /** The highest allowed bandwidth limit in bytes per second. */
    private static final long MAX_LIMIT = 1_000_000_000_000L;

    /**
     * The kind of groups that download in the background (app updates): a group the user starts goes in front of
     * them, so a background download never holds up a download the user waits for.
     */
    public static final String BACKGROUND_KIND = "update";

    /** The size of one transfer chunk. */
    private static final int CHUNK = 32 * 1024;

    /** The groups in the order the user chose, the first one owns the transfer slot. */
    private final List<Job> queue = new ArrayList<>();

    /** Failed groups, waiting until the user retries or cancels them. */
    private final List<Job> failures = new ArrayList<>();

    /** Told shortly after the queue changed, see {@link #addListener(Runnable)}. */
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    /** {@code true} while a call of the listeners is planned, so bursts of changes cause one call. */
    private final AtomicBoolean notifying = new AtomicBoolean();

    /** How long changes are collected before the listeners are told, in milliseconds. */
    private static final long NOTIFY_DELAY = 40;

    /** Successful groups of this session, newest first, until the user dismisses them. */
    private final LinkedHashMap<UUID, Entry> completed = new LinkedHashMap<>();

    /** The measured network and disk speeds of this session. */
    private final DownloadRates rates = new DownloadRates();

    /** The directory with the queue journal and the partial files, {@code null} until {@link #open(Path)}. */
    private Path storage;

    /** The display unit and the bandwidth limit. */
    private Preferences preferences = new Preferences(Unit.MB, 0);

    /** The bytes all streams together may still read before they have to wait (token bucket). */
    private double credit;

    /** The time of the last refill of {@link #credit}, from {@link System#nanoTime()}. */
    private long refilled;

    /** Creates a queue. The app uses {@link #INSTANCE}, tests create their own. */
    DownloadManager() {
    }

    /** The unit the speeds and the limit are shown in. */
    public enum Unit {

        /** Megabytes per second. */
        MB,

        /** Megabits per second. */
        Mbit
    }

    /** What the user can do with a group. */
    public enum Action {

        /** Removes a successful group from the list. */
        DISMISS,

        /** Puts a failed group back into the queue. */
        RETRY,

        /** Holds the group where it is. */
        PAUSE,

        /** Lets a paused group continue. */
        RESUME,

        /** Removes the group and stops its transfer. */
        CANCEL,

        /** Moves the group to the top, it gets the transfer slot. */
        PROMOTE,

        /** Moves a waiting group before another waiting group or to the end. */
        MOVE
    }

    /**
     * The download settings of the user.
     *
     * @param unit                the display unit
     * @param limitBytesPerSecond the bandwidth limit of all downloads together, 0 for no limit
     */
    public record Preferences(Unit unit, long limitBytesPerSecond) {

        /**
         * Checks the values.
         *
         * @throws IllegalArgumentException if the unit is missing or the limit is negative or too high
         */
        public Preferences {
            if (unit == null || limitBytesPerSecond < 0 || limitBytesPerSecond > MAX_LIMIT) {
                throw new IllegalArgumentException("Invalid download settings");
            }
        }
    }

    /**
     * The speed during one second.
     *
     * @param network the bytes received from the network
     * @param disk    the bytes written to target files
     */
    public record Sample(long network, long disk) {
    }

    /**
     * One group as the download page shows it.
     *
     * @param id             the id of the group
     * @param kind           what is downloaded: {@code java}, {@code update} or {@code minecraft}
     * @param version        the version or build that is downloaded
     * @param paused         {@code true} if the user paused the group
     * @param httpStatus     the HTTP status of the last error, {@code null} if there was none
     * @param retryInSeconds the seconds until the next automatic attempt, 0 if none is waiting
     * @param received       all received bytes, also of failed attempts and metadata
     * @param downloaded     the received bytes of the files of the current attempt
     * @param size           the known size of all files, -1 while no size is known
     * @param done           the finished work units of the current step
     * @param total          all work units of the current step, 0 if unknown
     * @param elapsedMillis  how long the group has been working (first in the queue, not paused and not failed), in
     *                       milliseconds of this session
     */
    public record Entry(UUID id, String kind, String version, boolean paused, Integer httpStatus, long retryInSeconds,
                        long received, long downloaded, long size, long done, long total, long elapsedMillis) {
    }

    /**
     * The whole state for the download page.
     *
     * @param jobs        the active group followed by the waiting groups
     * @param failed      the failed groups
     * @param completed   the successful groups, newest first
     * @param samples     the speeds of the last seconds
     * @param current     the speed right now
     * @param peak        the highest network speed of this session in bytes per second
     * @param diskPeak    the highest disk speed of this session in bytes per second
     * @param preferences the current settings
     */
    public record Snapshot(List<Entry> jobs, List<Entry> failed, List<Entry> completed, List<Sample> samples,
                           Sample current, long peak, long diskPeak, Preferences preferences) {
    }

    /**
     * A group as it is stored in the journal.
     *
     * @param id         the id of the group
     * @param kind       what is downloaded
     * @param version    the version or build
     * @param replace    {@code true} if a Java installation replaces an existing runtime
     * @param paused     {@code true} if the group is paused
     * @param failed     {@code true} if the group failed
     * @param httpStatus the HTTP status of the last error or {@code null}
     * @param size       the known size or -1
     */
    public record Saved(UUID id, String kind, String version, boolean replace, boolean paused, boolean failed,
                        Integer httpStatus, long size) {
    }

    /**
     * Work that runs inside a group.
     *
     * @param <T> the type of the result
     */
    @FunctionalInterface
    public interface Work<T> {

        /**
         * Runs the work.
         *
         * @return the result
         * @throws IOException if the work fails
         */
        T run() throws IOException;
    }

    /** Thrown in the producer when the user cancelled its group. */
    public static final class Cancelled extends InterruptedIOException {

        /** Creates the signal. */
        private Cancelled() {
            super("Download cancelled");
        }
    }

    /**
     * @return the group of the calling thread, {@code null} if the code runs outside of a group
     */
    public static Job current() {
        if (CURRENT.isBound()) {
            return CURRENT.get();
        }
        return null;
    }

    /**
     * Adds a group to the end of the queue.
     *
     * @param kind    what is downloaded
     * @param version the version or build
     * @return the new group
     */
    public synchronized Job enqueue(String kind, String version) {
        return enqueue(kind, version, false);
    }

    /**
     * Adds a group to the end of the queue, but in front of background groups ({@link #BACKGROUND_KIND}). If a
     * background group transfers right now, the new group takes over the transfer slot and the background group
     * continues afterwards.
     *
     * @param kind    what is downloaded
     * @param version the version or build
     * @param replace {@code true} if a Java installation replaces an existing runtime
     * @return the new group
     */
    public synchronized Job enqueue(String kind, String version, boolean replace) {
        Job job = new Job(new Saved(UUID.randomUUID(), kind, version, replace, false, false, null, -1));
        int index = queue.size();
        if (!BACKGROUND_KIND.equals(kind)) {
            for (int i = 0; i < queue.size(); i++) {
                if (BACKGROUND_KIND.equals(queue.get(i).kind)) {
                    index = i;
                    break;
                }
            }
        }
        queue.add(index, job);
        queueChanged();
        return job;
    }

    /**
     * Opens the journal in {@code <app>/.downloads}, hidden on Windows. Refuses the directory if it is a link that
     * points somewhere else.
     *
     * @param appDirectory the app directory
     * @return the restored groups, their producers have to be started again
     */
    public synchronized List<Job> openForApp(Path appDirectory) {
        if (storage != null) {
            return List.of();
        }
        Path directory = appDirectory.resolve(".downloads");
        try {
            if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
                Path real = directory.toRealPath();
                Path expected = appDirectory.toRealPath().resolve(".downloads");
                if (!real.equals(expected)) {
                    throw new IOException("Download directory points outside its configured location");
                }
            }
        } catch (IOException | SecurityException e) {
            LOGGER.warn("Could not prepare the download directory: " + e.getMessage());
            return List.of();
        }

        List<Job> restored = open(directory);
        if (storage != null && OperatingSystem.isWindows()) {
            try {
                Files.setAttribute(directory, "dos:hidden", true, LinkOption.NOFOLLOW_LINKS);
            } catch (IOException | UnsupportedOperationException | SecurityException e) {
                LOGGER.warn("Could not hide the download directory: " + e.getMessage());
            }
        }
        return restored;
    }

    /**
     * Opens a journal directory and restores the groups saved in it.
     *
     * @param directory the directory
     * @return the restored groups, their producers have to be started again
     */
    public synchronized List<Job> open(Path directory) {
        if (storage != null) {
            return List.of();
        }
        List<Job> restored = new ArrayList<>();
        try {
            storage = Files.createDirectories(directory);
            Path journal = directory.resolve("queue.json");
            if (Files.exists(journal)) {
                Saved[] items = Json.mapper().readValue(journal.toFile(), Saved[].class);
                for (Saved item : items) {
                    if (!isRestorable(item)) {
                        continue;
                    }
                    Job job = new Job(item);
                    Path partial = job.partial();
                    if (Files.isRegularFile(partial, LinkOption.NOFOLLOW_LINKS)) {
                        job.restoredBytes = Files.size(partial);
                        job.size = item.size();
                    }
                    if (job.failed) {
                        failures.add(job);
                    } else {
                        queue.add(job);
                    }
                    restored.add(job);
                }
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not load download queue: " + e.getMessage());
        }
        updateRunning();
        notifyAll();
        return restored;
    }

    /**
     * @param item a group of the journal
     * @return {@code true} if it is complete and not already in the queue
     */
    private boolean isRestorable(Saved item) {
        if (item == null || item.id() == null || item.kind() == null || item.version() == null) {
            return false;
        }
        return find(item.id()) == null;
    }

    /**
     * Writes all queued and failed groups to the journal. Errors are only logged.
     */
    private void save() {
        if (storage == null) {
            return;
        }
        try {
            List<Saved> entries = new ArrayList<>();
            for (Job job : queue) {
                entries.add(job.saved());
            }
            for (Job job : failures) {
                entries.add(job.saved());
            }
            Path temp = storage.resolve("queue.tmp");
            Path journal = storage.resolve("queue.json");
            Files.write(temp, Json.mapper().writeValueAsBytes(entries), StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
            try {
                Files.move(temp, journal, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, journal, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not save download queue: " + e.getMessage());
        }
    }

    /**
     * @return the current state for the download page
     */
    public synchronized Snapshot snapshot() {
        List<Entry> jobs = new ArrayList<>();
        for (Job job : queue) {
            jobs.add(job.entry());
        }
        List<Entry> failed = new ArrayList<>();
        for (Job job : failures) {
            failed.add(job.entry());
        }
        return new Snapshot(jobs, failed, List.copyOf(completed.values()), rates.history(), rates.current(),
                rates.peak(), rates.diskPeak(), preferences);
    }

    /**
     * Applies new settings to all running transfers.
     *
     * @param value the new settings
     */
    public synchronized void configure(Preferences value) {
        preferences = value;
        credit = 0;
        refilled = System.nanoTime();
        notifyAll();
    }

    /**
     * Applies an action of the user. Groups are addressed by id, so an outdated page can't change a different group.
     *
     * @param id     the group
     * @param action the action
     * @param before for {@link Action#MOVE}: the waiting group to move in front of, {@code null} for the end
     * @return {@code false} if the group is unknown or the action is not possible right now
     */
    public synchronized boolean change(UUID id, Action action, UUID before) {
        if (action == Action.DISMISS) {
            return completed.remove(id) != null;
        }
        Job job = find(id);
        if (job == null || action == null) {
            return false;
        }
        if (job.failed && action != Action.CANCEL && action != Action.RETRY) {
            return false;
        }

        switch (action) {
            case RETRY -> {
                if (!failures.remove(job)) {
                    return false;
                }
                job.failed = false;
                job.httpStatus = null;
                job.paused = false;
                queue.add(job);
            }
            case PAUSE -> {
                job.paused = true;
                job.connectionGeneration++;
            }
            case RESUME -> job.paused = false;
            case CANCEL -> {
                queue.remove(job);
                failures.remove(job);
                job.cancelled = true;
                for (Thread worker : job.workers) {
                    worker.interrupt();
                }
            }
            case PROMOTE -> {
                Job first = queue.getFirst();
                if (first != job) {
                    first.connectionGeneration++;
                }
                queue.remove(job);
                queue.addFirst(job);
                job.paused = false;
            }
            case MOVE -> {
                if (!move(job, before)) {
                    return false;
                }
            }
            default -> {
                return false;
            }
        }
        queueChanged();
        return true;
    }

    /**
     * Moves a waiting group. The active group can't be moved and nothing can be moved in front of it.
     *
     * @param job    the group to move
     * @param before the waiting group to move in front of, {@code null} for the end
     * @return {@code false} if the move is not possible
     */
    private boolean move(Job job, UUID before) {
        Job first = queue.getFirst();
        Job target = find(before);
        if (job == first || target == job || target == first) {
            return false;
        }
        if (before != null && !queue.contains(target)) {
            return false;
        }
        queue.remove(job);
        if (target == null) {
            queue.add(job);
        } else {
            queue.add(queue.indexOf(target), job);
        }
        return true;
    }

    /**
     * Saves the journal and wakes all producers after the queue changed.
     */
    private void queueChanged() {
        for (Job job : queue) {
            job.updateClock();
        }
        for (Job job : failures) {
            job.updateClock();
        }
        save();
        updateRunning();
        notifyAll();
        tellListeners();
    }

    /**
     * Registers a listener that is told on a virtual thread shortly after groups were added, started, finished,
     * paused, moved or removed, for example to update the windows at once.
     *
     * @param listener the listener
     */
    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    /**
     * Tells the listeners once after {@link #NOTIFY_DELAY}, however many changes happen in between.
     */
    private void tellListeners() {
        if (listeners.isEmpty() || !notifying.compareAndSet(false, true)) return;
        Thread.ofVirtual().name("download-listeners").start(() -> {
            try {
                Thread.sleep(NOTIFY_DELAY);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            notifying.set(false);
            for (Runnable listener : listeners) {
                try {
                    listener.run();
                } catch (RuntimeException e) {
                    LOGGER.warn("A download listener failed: " + e.getMessage());
                }
            }
        });
    }

    /**
     * Tells the speed measurement whether a transfer runs right now.
     */
    private void updateRunning() {
        boolean running = !queue.isEmpty() && !queue.getFirst().paused;
        rates.setRunning(running);
    }

    /**
     * @param id a group id, may be {@code null}
     * @return the queued or failed group with this id, {@code null} if there is none
     */
    private Job find(UUID id) {
        if (id == null) {
            return null;
        }
        for (Job job : queue) {
            if (job.id.equals(id)) {
                return job;
            }
        }
        for (Job job : failures) {
            if (job.id.equals(id)) {
                return job;
            }
        }
        return null;
    }

    /**
     * One group of the queue. The producer runs its work with {@link #execute(Work)}; file downloads inside report
     * their bytes through {@link #planFile(long)} and {@link #copy(InputStream, OutputStream, boolean)}.
     */
    public final class Job {

        /** The id of the group. */
        private final UUID id;

        /** What is downloaded. */
        private final String kind;

        /** The version or build. */
        private final String version;

        /** {@code true} if a Java installation replaces an existing runtime. */
        private final boolean replace;

        /** The threads that transfer for this group right now, interrupted on cancel. */
        private final Set<Thread> workers = new HashSet<>();

        /** {@code true} while the group waits for the user to retry it. */
        private volatile boolean failed;

        /** {@code true} once the user cancelled the group. */
        private volatile boolean cancelled;

        /** Changes whenever open connections have to be dropped, for example on pause. */
        private volatile long connectionGeneration;

        /** When the next automatic attempt starts, from {@link System#nanoTime()}, 0 if none waits. */
        private volatile long retryDeadline;

        /** {@code true} if the user paused the group. */
        private boolean paused;

        /** The HTTP status of the last error or {@code null}. */
        private Integer httpStatus;

        /** The bytes of a partial file that survived a restart. */
        private long restoredBytes;

        /** All received bytes. */
        private long received;

        /** The received bytes of the files of the current attempt. */
        private long downloaded;

        /** The known size of all files or -1. */
        private long size = -1;

        /** The finished work units of the current step. */
        private long done;

        /** All work units of the current step. */
        private long total;

        /** The working time of the group before {@link #activeSince}, in nanoseconds. */
        private long activeNanos;

        /** Since when the group works, from {@link System#nanoTime()}, 0 while it doesn't. */
        private long activeSince;

        /**
         * Creates a group.
         *
         * @param item the stored state
         */
        private Job(Saved item) {
            id = item.id();
            kind = item.kind();
            version = item.version();
            replace = item.replace();
            paused = item.paused();
            failed = item.failed();
            httpStatus = item.httpStatus();
        }

        /**
         * @return the state of the group as it is stored in the journal
         */
        public Saved saved() {
            synchronized (DownloadManager.this) {
                return new Saved(id, kind, version, replace, paused, failed, httpStatus, size);
            }
        }

        /**
         * @return {@code true} while the group waits for the user to retry it
         */
        public boolean failed() {
            return failed;
        }

        /**
         * @return the partial file of a restartable download, {@code null} if the queue has no journal directory
         */
        public Path partial() {
            if (storage == null) {
                return null;
            }
            return storage.resolve(id + ".part");
        }

        /**
         * Deletes the partial file and its metadata.
         */
        public void discardPartial() {
            Path part = partial();
            if (part != null) {
                ResumableDownload.discard(part);
            }
        }

        /**
         * @return the group as the download page shows it
         */
        private Entry entry() {
            long deadline = retryDeadline;
            long seconds = 0;
            if (deadline != 0) {
                seconds = Math.max(0, Math.ceilDiv(deadline - System.nanoTime(), 1_000_000_000L));
            }
            long shownBytes = Math.max(restoredBytes, downloaded);
            long working = activeNanos + (activeSince != 0 ? System.nanoTime() - activeSince : 0);
            return new Entry(id, kind, version, paused, httpStatus, seconds, received, shownBytes, size, done, total,
                    TimeUnit.NANOSECONDS.toMillis(working));
        }

        /**
         * Adds the time since the last call to the working time if the group worked meanwhile, and starts or stops the
         * clock for its current state. Must hold the monitor.
         */
        private void updateClock() {
            long now = System.nanoTime();
            if (activeSince != 0) {
                activeNanos += now - activeSince;
                activeSince = 0;
            }
            if (!cancelled && !failed && !paused && !queue.isEmpty() && queue.getFirst() == this) {
                activeSince = now;
            }
        }

        /**
         * Waits before the next automatic attempt. The page shows the remaining time meanwhile.
         *
         * @param millis how long to wait
         * @throws InterruptedIOException if the thread was interrupted, for example by a cancel
         */
        void backoff(long millis) throws InterruptedIOException {
            retryDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(millis);
            try {
                Thread.sleep(millis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("Download interrupted");
            } finally {
                retryDeadline = 0;
            }
        }

        /**
         * @return the current connection generation, see {@link #connectionGeneration}
         */
        long generation() {
            return connectionGeneration;
        }

        /**
         * Reports the progress of the current step.
         *
         * @param completed the finished work units
         * @param expected  all work units
         */
        public void progress(long completed, long expected) {
            synchronized (DownloadManager.this) {
                done = completed;
                total = expected;
            }
        }

        /**
         * Runs the work of the producer. If it fails, the group moves to the failed list and this call waits until the
         * user retries (the work runs again) or cancels. On success the group moves to the completed list.
         *
         * @param work the work
         * @param <T>  the type of the result
         * @return the result of the work
         * @throws Cancelled   if the user cancelled the group
         * @throws IOException if waiting was interrupted
         */
        public <T> T execute(Work<T> work) throws IOException {
            try {
                T result = runUntilSuccess(work);
                synchronized (DownloadManager.this) {
                    awaitTurn();
                    size = downloaded;
                    restoredBytes = 0;
                    updateClock();
                    completed.putFirst(id, entry());
                    queue.remove(this);
                    queueChanged();
                    return result;
                }
            } finally {
                synchronized (DownloadManager.this) {
                    boolean removed = queue.remove(this) || failures.remove(this);
                    if (removed) {
                        queueChanged();
                    }
                }
                discardPartial();
            }
        }

        /**
         * Runs the work again after every failure the user retries.
         *
         * @param work the work
         * @param <T>  the type of the result
         * @return the result of the first successful run
         * @throws IOException if the group was cancelled or waiting was interrupted
         */
        private <T> T runUntilSuccess(Work<T> work) throws IOException {
            while (true) {
                try {
                    return worker(work);
                } catch (Cancelled e) {
                    throw e;
                } catch (IOException | RuntimeException e) {
                    waitForRetry(e);
                }
            }
        }

        /**
         * Moves the group to the failed list and waits until the user retries or cancels it.
         *
         * @param error the error of the failed run
         * @throws IOException if the group was cancelled or waiting was interrupted
         */
        private void waitForRetry(Exception error) throws IOException {
            synchronized (DownloadManager.this) {
                if (cancelled) {
                    throw new Cancelled();
                }
                LOGGER.warn("Failed " + kind + " download: " + error.getMessage());
                queue.remove(this);
                failures.add(this);
                if (error instanceof ResumableDownload.ResponseError http) {
                    httpStatus = http.status();
                } else {
                    httpStatus = null;
                }
                failed = true;
                queueChanged();

                while (failed && !cancelled) {
                    waitFor(0);
                }
                if (cancelled) {
                    throw new Cancelled();
                }
                size = -1;
                downloaded = 0;
                done = 0;
                total = 0;
            }
        }

        /**
         * Runs work as a worker of this group: waits for the turn of the group, registers the thread so a cancel can
         * interrupt it and makes the group available through {@link DownloadManager#current()}.
         *
         * @param work the work
         * @param <T>  the type of the result
         * @return the result of the work
         * @throws IOException if the work failed or the group was cancelled
         */
        public <T> T worker(Work<T> work) throws IOException {
            Thread thread = Thread.currentThread();
            synchronized (DownloadManager.this) {
                awaitTurn();
                workers.add(thread);
            }
            try {
                return ScopedValue.where(CURRENT, this).call(work::run);
            } finally {
                synchronized (DownloadManager.this) {
                    workers.remove(thread);
                    if (cancelled) {
                        throw new Cancelled();
                    }
                }
            }
        }

        /**
         * Waits until the group may continue (it owns the slot and is not paused).
         *
         * @throws InterruptedIOException if the group was cancelled or waiting was interrupted
         */
        public void checkpoint() throws InterruptedIOException {
            synchronized (DownloadManager.this) {
                awaitTurn();
            }
        }

        /**
         * Waits until the group is first in the queue, not paused and not failed. Must hold the monitor.
         *
         * @throws InterruptedIOException if the group was cancelled or waiting was interrupted
         */
        private void awaitTurn() throws InterruptedIOException {
            while (!cancelled && (failed || paused || queue.getFirst() != this)) {
                waitFor(0);
            }
            if (cancelled) {
                throw new Cancelled();
            }
        }

        /**
         * Waits on the monitor of the manager. Must hold the monitor.
         *
         * @param nanos the longest wait, 0 to wait until a notification
         * @throws InterruptedIOException if the thread was interrupted
         */
        private void waitFor(long nanos) throws InterruptedIOException {
            try {
                if (nanos == 0) {
                    DownloadManager.this.wait();
                } else {
                    TimeUnit.NANOSECONDS.timedWait(DownloadManager.this, nanos);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                if (cancelled) {
                    throw new Cancelled();
                }
                throw new InterruptedIOException("Transfer interrupted");
            }
        }

        /**
         * Returns how many bytes the stream may read next. Without a limit that is the whole buffer, with a limit the
         * bytes come from a token bucket shared by all streams, refilled with the limit per second.
         *
         * @param maximum    the size of the buffer
         * @param generation the connection generation the stream was opened in
         * @return how many bytes may be read
         * @throws IOException if the group was cancelled, paused or lost its slot (the connection has to be reopened)
         */
        private int grant(int maximum, long generation) throws IOException {
            synchronized (DownloadManager.this) {
                while (true) {
                    if (cancelled) {
                        throw new Cancelled();
                    }
                    if (connectionGeneration != generation || paused || queue.getFirst() != this) {
                        throw new ResumableDownload.Reconnect();
                    }
                    long limit = preferences.limitBytesPerSecond();
                    if (limit == 0) {
                        return maximum;
                    }

                    long now = System.nanoTime();
                    double refill = (now - refilled) * (limit / 1e9);
                    double capacity = Math.max(1, limit / 10.0);
                    credit = Math.min(capacity, credit + refill);
                    refilled = now;

                    int wanted = (int) Math.clamp(limit / 25, 1, maximum);
                    if (credit >= wanted) {
                        int count = (int) Math.min(maximum, credit);
                        credit -= count;
                        return count;
                    }
                    long missingNanos = (long) Math.ceil((wanted - credit) * 1e9 / limit);
                    waitFor(Math.max(1L, missingNanos));
                }
            }
        }

        /**
         * Announces a file that is about to be downloaded, so its size counts into the size of the group.
         *
         * @param expectedBytes the size of the file, negative if unknown
         * @return the transfer to copy the file with
         */
        public FileTransfer planFile(long expectedBytes) {
            synchronized (DownloadManager.this) {
                if (restoredBytes > 0) {
                    size = -1;
                }
                restoredBytes = 0;
                return new FileTransfer(expectedBytes);
            }
        }

        /**
         * Counts bytes that were written to a target file without being downloaded, for example while extracting.
         *
         * @param bytes the written bytes
         */
        public void recordWritten(int bytes) {
            synchronized (DownloadManager.this) {
                rates.record(0, bytes);
            }
        }

        /**
         * Copies a stream with the bandwidth limit of the queue.
         *
         * @param source the source
         * @param target the target
         * @param file   {@code true} if the bytes belong to a file of the group, {@code false} for metadata
         * @return the copied bytes
         * @throws IOException if copying failed or the group was cancelled
         */
        public long copy(InputStream source, OutputStream target, boolean file) throws IOException {
            if (file) {
                return planFile(-1).copy(source, target, -1);
            }
            return transfer(source, target, null);
        }

        /**
         * Copies a stream chunk by chunk and counts the bytes.
         *
         * @param source the source
         * @param target the target
         * @param file   the file the bytes belong to, {@code null} for metadata
         * @return the copied bytes
         * @throws IOException if copying failed, the group was cancelled or the connection has to be reopened
         */
        private long transfer(InputStream source, OutputStream target, FileTransfer file) throws IOException {
            byte[] buffer = new byte[CHUNK];
            long generation = connectionGeneration;
            long copied = 0;
            while (true) {
                int allowance = grant(buffer.length, generation);
                int count = source.read(buffer, 0, allowance);
                synchronized (DownloadManager.this) {
                    if (preferences.limitBytesPerSecond() > 0) {
                        credit += allowance - Math.max(count, 0);
                    }
                    if (count < 0) {
                        return copied;
                    }
                    if (file != null) {
                        file.copied += count;
                        downloaded += count;
                    }
                    received += count;
                    rates.record(count, 0);
                    if (cancelled) {
                        throw new Cancelled();
                    }
                }
                target.write(buffer, 0, count);
                copied += count;
                if (file != null) {
                    recordWritten(count);
                }
            }
        }

        /**
         * One file of a group. It keeps the size of the group up to date and takes back the bytes of a failed attempt
         * when the file starts again.
         */
        public final class FileTransfer {

            /** The size of the file as it is counted in the size of the group, 0 while unknown. */
            private long expected;

            /** The bytes of this file counted in {@link Job#downloaded}. */
            private long copied;

            /**
             * Creates the transfer.
             *
             * @param expectedBytes the size of the file, negative if unknown
             */
            private FileTransfer(long expectedBytes) {
                updateSize(expectedBytes);
            }

            /**
             * Replaces the size of this file in the size of the group. Must hold the monitor of the manager.
             *
             * @param bytes the size, negative values are ignored
             */
            private void updateSize(long bytes) {
                if (bytes < 0) {
                    return;
                }
                size = Math.max(0, size) - expected + bytes;
                expected = bytes;
            }

            /**
             * Copies the whole file.
             *
             * @param input  the source
             * @param output the target
             * @param length the size of the file, negative if unknown
             * @return the size of the file
             * @throws IOException if copying failed or the group was cancelled
             */
            public long copy(InputStream input, OutputStream output, long length) throws IOException {
                return copy(input, output, length, 0);
            }

            /**
             * Sets how much of the file is already on disk, for example after a resume or when an attempt starts over.
             *
             * @param offset the bytes already on disk
             * @param length the size of the file, negative if unknown
             */
            void staged(long offset, long length) {
                synchronized (DownloadManager.this) {
                    downloaded += offset - copied;
                    copied = offset;
                    updateSize(length);
                    boolean restartable = "java".equals(kind) || "update".equals(kind);
                    if (partial() != null && restartable) {
                        save();
                    }
                }
            }

            /**
             * Copies the rest of a file.
             *
             * @param input  the source
             * @param output the target
             * @param length the size of the file, negative if unknown
             * @param offset the bytes already on disk
             * @return the size of the file
             * @throws IOException if copying failed or the group was cancelled
             */
            long copy(InputStream input, OutputStream output, long length, long offset) throws IOException {
                staged(offset, length);
                long bytes = offset + transfer(input, output, this);
                if (length < 0) {
                    synchronized (DownloadManager.this) {
                        updateSize(bytes);
                    }
                }
                return bytes;
            }
        }
    }
}

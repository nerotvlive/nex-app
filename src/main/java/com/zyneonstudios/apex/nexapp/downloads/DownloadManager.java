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
import java.util.concurrent.TimeUnit;

/** Application download queue. Its first group owns the transfer slot, including while paused. */
public final class DownloadManager {

    /** Queue shared by the desktop windows and transfer producers. */
    public static final DownloadManager INSTANCE = new DownloadManager();
    /** Group bound only to the producer and its file workers. */
    private static final ScopedValue<Job> CURRENT = ScopedValue.newInstance();
    /** Jobs in user-selected order. */
    private final List<Job> queue = new ArrayList<>();
    /** Failed groups outside the active queue, awaiting retry or cancellation. */
    private final List<Job> failures = new ArrayList<>();
    /** Application-owned directory for restartable downloads. */
    private Path storage;
    /** Reports persistence and transfer errors. */
    private static final Logger LOGGER = Logger.get("Downloads");
    /** Successful groups retained in reverse completion order until dismissed in this session. */
    private final LinkedHashMap<UUID, Entry> completed = new LinkedHashMap<>();
    /** Network and destination-file activity for this session. */
    private final DownloadRates rates = new DownloadRates();
    /** User preferences, in decimal bytes per second internally. */
    private Preferences preferences = new Preferences(Unit.MB, 0);
    /** Shared token budget across all parallel streams. */
    private double credit;
    /** Last monotonic token refill. */
    private long refilled;

    /** Creates the application queue. */
    DownloadManager() {}

    /** Display units for decimal bytes or bits per second. */
    public enum Unit {
        /** Megabytes per second. */ MB,
        /** Megabits per second. */ Mbit
    }

    /** Speed display unit and aggregate bytes per second, with zero meaning unlimited.
     * @param unit display unit
     * @param limitBytesPerSecond bandwidth limit
     */
    public record Preferences(Unit unit, long limitBytesPerSecond) {
        /** Rejects invalid or unrepresentable desktop settings. */
        public Preferences {
            if (unit == null || limitBytesPerSecond < 0 || limitBytesPerSecond > 1_000_000_000_000L)
                throw new IllegalArgumentException("Invalid download settings");
        }
    }

    /** Measured bytes per second across all managed streams.
     * @param network bytes received
     * @param disk bytes written to destination files
     */
    public record Sample(long network, long disk) {}

    /** One visible download group.
     * @param id stable queue identifier
     * @param kind translation key identifying the producer
     * @param version display version or build
     * @param paused whether the user paused this group
     * @param httpStatus last HTTP error status, when supplied by the server
     * @param retryInSeconds time remaining before the next automatic attempt
     * @param received bytes received, including retries
     * @param downloaded payload bytes in the current attempts, excluding metadata requests and discarded retries
     * @param size known payload bytes planned so far, or -1 before any file size is known
     * @param done completed units of the current stage
     * @param total known units in the current stage, or zero
     */
    public record Entry(UUID id, String kind, String version, boolean paused, Integer httpStatus, long retryInSeconds, long received, long downloaded, long size,
                        long done, long total) {}

    /** Consistent queue and telemetry snapshot.
     * @param jobs active group followed by the waiting groups
     * @param failed failed groups available for retry or cancellation
     * @param completed successful groups, newest first
     * @param samples recent transfer intervals, including the final partial interval when idle
     * @param current live speeds, zero while idle or paused
     * @param peak session network peak in bytes per second
     * @param diskPeak session disk write peak in bytes per second
     * @param preferences current display unit and throttle
     */
    public record Snapshot(List<Entry> jobs, List<Entry> failed, List<Entry> completed, List<Sample> samples, Sample current,
                           long peak, long diskPeak, Preferences preferences) {}

    /** Work performed inside a managed transfer group.
     * @param <T> result type
     */
    @FunctionalInterface
    public interface Work<T> {
        /** Runs the operation.
         * @return operation result
         * @throws IOException if the operation fails
         */
        T run() throws IOException;
    }

    /** Signals a user cancellation to the originating feature. */
    public static final class Cancelled extends InterruptedIOException {
        /** Creates the cancellation signal. */
        private Cancelled() { super("Download cancelled"); }
    }

    /** {@return the calling worker's group, or null for independent library use} */
    public static Job current() { return CURRENT.isBound() ? CURRENT.get() : null; }

    /** Enqueues a producer-owned group. */
    public synchronized Job enqueue(String kind, String version) {
        return enqueue(kind, version, false);
    }

    /** Enqueues a group, recording whether a Java install should replace an existing runtime. */
    public synchronized Job enqueue(String kind, String version, boolean replace) {
        Job job = new Job(new Saved(UUID.randomUUID(), kind, version, replace, false, false, null, -1));
        queue.add(job);
        queueChanged();
        return job;
    }

    /** Durable producer intent. Paths, URLs and commands are resolved by the producer on this machine.
     * @param id group identifier
     * @param kind producer
     * @param version runtime label or numeric update build
     * @param replace whether to replace an installed runtime
     * @param paused user pause state
     * @param failed whether manual retry is required
     * @param httpStatus last HTTP error status, if known
     * @param size last known payload size
     */
    public record Saved(UUID id, String kind, String version, boolean replace, boolean paused, boolean failed,
                        Integer httpStatus, long size) {}

    /**
     * Opens the hidden download directory in the application root.
     * @param appDirectory application root
     * @return groups to restore in their saved order
     */
    public synchronized List<Job> openForApp(Path appDirectory) {
        if (storage != null) return List.of();
        Path directory = appDirectory.resolve(".downloads");
        try {
            if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)
                    && !directory.toRealPath().equals(appDirectory.toRealPath().resolve(".downloads")))
                throw new IOException("Download directory points outside its configured location");
        } catch (IOException | SecurityException e) {
            LOGGER.warn("Could not prepare the download directory: " + e.getMessage());
            return List.of();
        }
        var restored = open(directory);
        if (storage != null && OperatingSystem.isWindows()) {
            try {
                Files.setAttribute(directory, "dos:hidden", true, LinkOption.NOFOLLOW_LINKS);
            } catch (IOException | UnsupportedOperationException | SecurityException e) {
                LOGGER.warn("Could not hide the download directory: " + e.getMessage());
            }
        }
        return restored;
    }

    /** Loads the queue before any restored producer is started, preserving order and pause state. */
    public synchronized List<Job> open(Path directory) {
        if (storage != null) return List.of();
        var restored = new ArrayList<Job>();
        try {
            storage = Files.createDirectories(directory);
            Path journal = directory.resolve("queue.json");
            if (Files.exists(journal)) {
                for (Saved item : Json.mapper().readValue(journal.toFile(), Saved[].class)) {
                    if (item == null || item.id == null || item.kind == null || item.version == null || find(item.id) != null) continue;
                    Job job = new Job(item);
                    Path partial = job.partial();
                    if (Files.isRegularFile(partial, LinkOption.NOFOLLOW_LINKS)) {
                        job.restoredBytes = Files.size(partial);
                        job.size = item.size;
                    }
                    (job.failed ? failures : queue).add(job);
                    restored.add(job);
                }
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not load download queue: " + e.getMessage());
        }
        rates.setRunning(!queue.isEmpty() && !queue.getFirst().paused);
        notifyAll();
        return restored;
    }

    /** Saves queue transitions atomically. Byte offsets come from the actual partial files. */
    private void save() {
        if (storage == null) return;
        try {
            var entries = new ArrayList<Saved>();
            queue.forEach(job -> entries.add(job.saved()));
            failures.forEach(job -> entries.add(job.saved()));
            Path temp = storage.resolve("queue.tmp");
            Files.write(temp, Json.mapper().writeValueAsBytes(entries), StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
            Path journal = storage.resolve("queue.json");
            try {
                Files.move(temp, journal, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, journal, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not save download queue: " + e.getMessage());
        }
    }

    /** {@return a detached snapshot for the download page} */
    public synchronized Snapshot snapshot() {
        return new Snapshot(queue.stream().map(Job::entry).toList(), failures.stream().map(Job::entry).toList(), List.copyOf(completed.values()),
                rates.history(), rates.current(), rates.peak(), rates.diskPeak(), preferences);
    }

    /** Applies saved preferences immediately to active streams. */
    public synchronized void configure(Preferences value) {
        preferences = value;
        credit = 0;
        refilled = System.nanoTime();
        notifyAll();
    }

    /** Supported queue operations. */
    public enum Action {
        /** Remove a successful group from the session history. */ DISMISS,
        /** Requeue a failed group. */ RETRY,
        /** Hold the group in place. */ PAUSE,
        /** Allow it to run when it owns the slot. */ RESUME,
        /** Remove and interrupt the group. */ CANCEL,
        /** Give the group the active slot. */ PROMOTE,
        /** Place a waiting group before another, or at the end. */ MOVE
    }

    /** Applies an action using stable IDs so stale cards cannot move or cancel a replacement job. */
    public synchronized boolean change(UUID id, Action action, UUID before) {
        if (action == Action.DISMISS) return completed.remove(id) != null;
        Job job = find(id);
        if (job == null || action == null) return false;
        if (job.failed && action != Action.CANCEL && action != Action.RETRY) return false;
        switch (action) {
            case RETRY -> {
                if (!failures.remove(job)) return false;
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
                job.workers.forEach(Thread::interrupt);
            }
            case PROMOTE -> {
                if (queue.getFirst() != job) queue.getFirst().connectionGeneration++;
                queue.remove(job);
                queue.addFirst(job);
                job.paused = false;
            }
            case MOVE -> {
                Job target = find(before);
                if (job == queue.getFirst() || target == job || target == queue.getFirst()
                        || before != null && !queue.contains(target)) return false;
                queue.remove(job);
                queue.add(target == null ? queue.size() : queue.indexOf(target), job);
            }
        }
        queueChanged();
        return true;
    }

    /** Synchronizes the chart clock and wakes workers after a queue change. */
    private void queueChanged() {
        save();
        rates.setRunning(!queue.isEmpty() && !queue.getFirst().paused);
        notifyAll();
    }

    /** Looks up a live group under the queue lock. */
    private Job find(UUID id) {
        for (Job job : queue) if (job.id.equals(id)) return job;
        for (Job job : failures) if (job.id.equals(id)) return job;
        return null;
    }

    /** A group of transfers with one queue position and one cancellation lifetime. */
    public final class Job {
        /** Unique identity for controls. */
        private final UUID id;
        /** Producer option retained across restarts. */
        private final boolean replace;
        /** Whether the group is waiting for manual retry. */
        private volatile boolean failed;
        /** Changes when the open connection yields its slot. */
        private volatile long connectionGeneration;
        /** Last HTTP failure exposed on the card. */
        private Integer httpStatus;
        /** Monotonic deadline for the next automatic request, or zero. */
        private volatile long retryDeadline;
        /** On-disk progress displayed until the producer plans its payload again. */
        private long restoredBytes;
        /** Producer name used for localization. */
        private final String kind;
        /** Display version. */
        private final String version;
        /** Threads that may be blocked in a network read. */
        private final Set<Thread> workers = new HashSet<>();
        /** User pause state. */
        private boolean paused;
        /** Terminal cancellation state. */
        private volatile boolean cancelled;
        /** Received bytes across member files. */
        private long received;
        /** Payload bytes for the current attempt at each required file. */
        private long downloaded;
        /** Sum of known required file sizes, excluding files already in the local cache. */
        private long size = -1;
        /** Completed units in the current stage. */
        private long done;
        /** Expected units in the current stage. */
        private long total;

        /** Creates a producer group. */
        private Job(Saved item) {
            id = item.id;
            kind = item.kind;
            version = item.version;
            paused = item.paused;
            failed = item.failed;
            replace = item.replace;
            httpStatus = item.httpStatus;
        }

        /** {@return the durable producer intent and current control state} */
        public Saved saved() {
            synchronized (DownloadManager.this) { return new Saved(id, kind, version, replace, paused, failed, httpStatus, size); }
        }

        /** {@return whether the download needs manual retry} */
        public boolean failed() { return failed; }

        /** {@return the private partial file for a single-payload producer, if persistence is enabled} */
        public Path partial() { return storage == null ? null : storage.resolve(id + ".part"); }

        /** Discards this group's staged HTTP bytes once the producer has stopped. */
        public void discardPartial() {
            Path part = partial();
            if (part != null) ResumableDownload.discard(part);
        }

        /** Builds a snapshot under the queue lock. */
        private Entry entry() {
            long deadline = retryDeadline;
            long seconds = deadline == 0 ? 0 : Math.max(0, Math.ceilDiv(deadline - System.nanoTime(), 1_000_000_000L));
            return new Entry(id, kind, version, paused, httpStatus, seconds, received, Math.max(restoredBytes, downloaded),
                    size, done, total);
        }

        /** Keeps the retry visible on the card while allowing cancellation to interrupt the delay. */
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

        /** {@return the connection generation before or after a request} */
        long generation() { return connectionGeneration; }

        /** Updates progress for the current stage. */
        public void progress(long completed, long expected) {
            synchronized (DownloadManager.this) {
                done = completed;
                total = expected;
            }
        }

        /** Runs the producer, releasing its slot on failure until the user retries or cancels. */
        public <T> T execute(Work<T> work) throws IOException {
            try {
                T result;
                while (true) {
                    try {
                        result = worker(work);
                        break;
                    } catch (Cancelled e) {
                        throw e;
                    } catch (IOException | RuntimeException e) {
                        synchronized (DownloadManager.this) {
                            if (cancelled) throw new Cancelled();
                            LOGGER.warn("Failed " + kind + " download: " + e.getMessage());
                            queue.remove(this);
                            failures.add(this);
                            httpStatus = e instanceof ResumableDownload.ResponseError http ? http.status() : null;
                            failed = true;
                            queueChanged();
                            while (failed && !cancelled) waitFor(0);
                            if (cancelled) throw new Cancelled();
                            size = -1;
                            downloaded = done = total = 0;
                        }
                    }
                }
                synchronized (DownloadManager.this) {
                    awaitTurn();
                    size = downloaded;
                    restoredBytes = 0;
                    completed.putFirst(id, entry());
                    queue.remove(this);
                    queueChanged();
                    return result;
                }
            } finally {
                synchronized (DownloadManager.this) {
                    if (queue.remove(this) || failures.remove(this)) queueChanged();
                }
                discardPartial();
            }
        }

        /** Binds a parallel worker to this group and participates in cancellation. */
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
                    if (cancelled) throw new Cancelled();
                }
            }
        }

        /** Waits before starting a new HTTP request for this group. */
        public void checkpoint() throws InterruptedIOException {
            synchronized (DownloadManager.this) {
                awaitTurn();
            }
        }

        /** Waits for the group's slot under the queue lock. */
        private void awaitTurn() throws InterruptedIOException {
            while (!cancelled && (failed || paused || queue.getFirst() != this)) waitFor(0);
            if (cancelled) throw new Cancelled();
        }

        /** Waits for a control change or the next bandwidth grant. */
        private void waitFor(long nanos) throws InterruptedIOException {
            try {
                if (nanos == 0) DownloadManager.this.wait();
                else TimeUnit.NANOSECONDS.timedWait(DownloadManager.this, nanos);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                if (cancelled) throw new Cancelled();
                throw new InterruptedIOException("Transfer interrupted");
            }
        }

        /** Reserves bandwidth before reading. All streams draw from one short token bucket. */
        private int grant(int maximum, long generation) throws IOException {
            synchronized (DownloadManager.this) {
                while (true) {
                    if (cancelled) throw new Cancelled();
                    if (connectionGeneration != generation || paused || queue.getFirst() != this)
                        throw new ResumableDownload.Reconnect();
                    long limit = preferences.limitBytesPerSecond();
                    if (limit == 0) return maximum;
                    long now = System.nanoTime();
                    credit = Math.min(Math.max(1, limit / 10.0), credit + (now - refilled) * (limit / 1e9));
                    refilled = now;
                    int wanted = (int) Math.clamp(limit / 25, 1, maximum);
                    if (credit >= wanted) {
                        int count = (int) Math.min(maximum, credit);
                        credit -= count;
                        return count;
                    }
                    waitFor(Math.max(1L, (long) Math.ceil((wanted - credit) * 1e9 / limit)));
                }
            }
        }

        /**
         * Registers one required payload file before its first download attempt.
         * @param expectedBytes archive or manifest size, or -1 when unknown
         * @return the file to reuse for all attempts
         */
        public FileTransfer planFile(long expectedBytes) {
            synchronized (DownloadManager.this) {
                if (restoredBytes > 0) size = -1;
                restoredBytes = 0;
                return new FileTransfer(expectedBytes);
            }
        }

        /** One logical file in the group. Retries replace its previous byte counts. */
        public final class FileTransfer {
            /** This file's contribution to the known payload size. */
            private long expected;
            /** Bytes received in this file's latest attempt. */
            private long copied;

            /** Registers the initial size estimate under the queue lock. */
            private FileTransfer(long expectedBytes) { updateSize(expectedBytes); }

            /** Replaces a file size estimate under the queue lock. */
            private void updateSize(long bytes) {
                if (bytes < 0) return;
                size = Math.max(0, size) - expected + bytes;
                expected = bytes;
            }

            /**
             * Copies one HTTP response to the file, using its content length when available.
             * @param input response body
             * @param output destination file stream
             * @param length HTTP content length, or -1 when unknown
             * @return actual payload size on success
             * @throws IOException if the transfer fails or is cancelled
             */
            public long copy(InputStream input, OutputStream output, long length) throws IOException {
                return copy(input, output, length, 0);
            }

            /** Records a verified prefix or complete archive, including progress restored after app startup. */
            void staged(long offset, long length) {
                synchronized (DownloadManager.this) {
                    downloaded += offset - copied;
                    copied = offset;
                    updateSize(length);
                    if (partial() != null && ("java".equals(kind) || "update".equals(kind))) save();
                }
            }

            /** Copies a validated response suffix and counts already staged bytes toward completion. */
            long copy(InputStream input, OutputStream output, long length, long offset) throws IOException {
                staged(offset, length);
                long bytes = offset + transfer(input, output, this);
                if (length < 0) {
                    synchronized (DownloadManager.this) { updateSize(bytes); }
                }
                return bytes;
            }
        }

        /** Counts successful destination writes, including local archive extraction, independently of network traffic. */
        public void recordWritten(int bytes) {
            synchronized (DownloadManager.this) { rates.record(0, bytes); }
        }

        /** Copies one response with shared throttling and separate network and file-write counters.
         * @param source response body
         * @param target destination stream
         * @param file whether the destination is a file
         * @return bytes copied
         * @throws IOException on cancellation or transfer failure
         */
        public long copy(InputStream source, OutputStream target, boolean file) throws IOException {
            return file ? planFile(-1).copy(source, target, -1) : transfer(source, target, null);
        }

        /** Reads a managed HTTP response, optionally accounting for its logical file. */
        private long transfer(InputStream source, OutputStream target, FileTransfer file) throws IOException {
            byte[] buffer = new byte[32 * 1024];
            long generation = connectionGeneration;
            long copied = 0;
            while (true) {
                int allowance = grant(buffer.length, generation);
                int count = source.read(buffer, 0, allowance);
                synchronized (DownloadManager.this) {
                    if (preferences.limitBytesPerSecond() > 0) credit += allowance - Math.max(count, 0);
                    if (count < 0) return copied;
                    if (file != null) {
                        file.copied += count;
                        downloaded += count;
                    }
                    received += count;
                    rates.record(count, 0);
                    if (cancelled) throw new Cancelled();
                }
                target.write(buffer, 0, count);
                copied += count;
                if (file != null) recordWritten(count);
            }
        }
    }
}

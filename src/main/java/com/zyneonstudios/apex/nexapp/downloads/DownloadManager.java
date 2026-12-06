package com.zyneonstudios.apex.nexapp.downloads;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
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
    private DownloadManager() {}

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
     * @param received bytes received, including retries
     * @param downloaded payload bytes in the current attempts, excluding metadata requests and discarded retries
     * @param size known payload bytes planned so far, or -1 before any file size is known
     * @param done completed units of the current stage
     * @param total known units in the current stage, or zero
     */
    public record Entry(UUID id, String kind, String version, boolean paused, long received, long downloaded, long size,
                        long done, long total) {}

    /** Consistent queue and telemetry snapshot.
     * @param jobs active group followed by the waiting groups
     * @param completed successful groups, newest first
     * @param samples recent transfer intervals, including the final partial interval when idle
     * @param current live speeds, zero while idle or paused
     * @param peak session network peak in bytes per second
     * @param diskPeak session disk write peak in bytes per second
     * @param preferences current display unit and throttle
     */
    public record Snapshot(List<Entry> jobs, List<Entry> completed, List<Sample> samples, Sample current,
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
        Job job = new Job(kind, version);
        queue.add(job);
        queueChanged();
        return job;
    }

    /** {@return a detached snapshot for the download page} */
    public synchronized Snapshot snapshot() {
        return new Snapshot(queue.stream().map(Job::entry).toList(), List.copyOf(completed.values()),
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
        switch (action) {
            case PAUSE -> job.paused = true;
            case RESUME -> job.paused = false;
            case CANCEL -> {
                queue.remove(job);
                job.cancelled = true;
                job.workers.forEach(Thread::interrupt);
            }
            case PROMOTE -> {
                queue.remove(job);
                queue.addFirst(job);
                job.paused = false;
            }
            case MOVE -> {
                Job target = find(before);
                if (job == queue.getFirst() || target == job || target == queue.getFirst()
                        || before != null && target == null) return false;
                queue.remove(job);
                queue.add(target == null ? queue.size() : queue.indexOf(target), job);
            }
        }
        queueChanged();
        return true;
    }

    /** Synchronizes the chart clock and wakes workers after a queue change. */
    private void queueChanged() {
        rates.setRunning(!queue.isEmpty() && !queue.getFirst().paused);
        notifyAll();
    }

    /** Looks up a live group under the queue lock. */
    private Job find(UUID id) {
        for (Job job : queue) if (job.id.equals(id)) return job;
        return null;
    }

    /** A group of transfers with one queue position and one cancellation lifetime. */
    public final class Job {
        /** Unique identity for controls. */
        private final UUID id = UUID.randomUUID();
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
        private Job(String kind, String version) {
            this.kind = kind;
            this.version = version;
        }

        /** Builds a snapshot under the queue lock. */
        private Entry entry() { return new Entry(id, kind, version, paused, received, downloaded, size, done, total); }

        /** Updates progress for the current stage. */
        public void progress(long completed, long expected) {
            synchronized (DownloadManager.this) {
                done = completed;
                total = expected;
            }
        }

        /** Executes the producer once and releases its slot before returning the result. */
        public <T> T execute(Work<T> work) throws IOException {
            try {
                T result = worker(work);
                synchronized (DownloadManager.this) {
                    awaitTurn();
                    size = downloaded;
                    completed.putFirst(id, entry());
                    queue.remove(this);
                    queueChanged();
                    return result;
                }
            } finally {
                synchronized (DownloadManager.this) {
                    if (queue.remove(this)) queueChanged();
                }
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
            while (!cancelled && (paused || queue.getFirst() != this)) waitFor(0);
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
        private int grant(int maximum) throws InterruptedIOException {
            synchronized (DownloadManager.this) {
                while (true) {
                    awaitTurn();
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
                synchronized (DownloadManager.this) {
                    downloaded -= copied;
                    copied = 0;
                    updateSize(length);
                }
                long bytes = transfer(input, output, this);
                synchronized (DownloadManager.this) { updateSize(bytes); }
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
            long copied = 0;
            while (true) {
                int allowance = grant(buffer.length);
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
                    awaitTurn();
                }
                target.write(buffer, 0, count);
                copied += count;
                if (file != null) recordWritten(count);
            }
        }
    }
}

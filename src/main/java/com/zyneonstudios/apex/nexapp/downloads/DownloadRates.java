package com.zyneonstudios.apex.nexapp.downloads;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Counts bytes received and written in monotonic one-second intervals. Access under the queue lock. */
final class DownloadRates {

    /** Speed when an interval contains no transfer data. */
    private static final DownloadManager.Sample IDLE = new DownloadManager.Sample(0, 0);
    /** Number of transfer intervals shown in the chart. */
    private static final int WINDOW = 60;
    /** Monotonic second associated with each slot. */
    private final long[] seconds = new long[WINDOW + 1];
    /** Bytes received from response bodies in each interval. */
    private final long[] network = new long[WINDOW + 1];
    /** Bytes written to files in each interval. */
    private final long[] disk = new long[WINDOW + 1];
    /** First chart interval after the last idle period. */
    private long firstSecond;
    /** Time at which the current active period started. */
    private long startedAt;
    /** Most recent interval containing transfer data. */
    private long lastSample = -1;
    /** Immutable chart retained while idle, or null while the clock is running. */
    private List<DownloadManager.Sample> frozen = List.of();
    /** Highest network throughput in one interval this session. */
    private long peak;
    /** Highest write throughput in one interval this session. */
    private long diskPeak;

    /**
     * Creates rates without history.
     */
    DownloadRates() {
    }

    /**
     * Starts the chart clock or freezes the window at the last transfer, including a partial second.
     *
     * @param running {@code true} while downloads run
     */
    void setRunning(boolean running) {
        boolean alreadyRunning = frozen == null;
        if (running == alreadyRunning) return;
        if (running) {
            startedAt = System.nanoTime();
            frozen = null;
        } else {
            firstSecond = lastSample + 1;
            frozen = samplesBefore(firstSecond);
        }
    }

    /**
     * Returns the current chart interval, excluding time between downloads.
     *
     * @return the current interval
     */
    private long currentSecond() {
        return firstSecond + TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - startedAt);
    }

    /**
     * Counts bytes at the read or write boundary. In-flight I/O finishing during a pause belongs to the next interval.
     *
     * @param received the bytes read from the network
     * @param written  the bytes written to disk
     */
    void record(int received, int written) {
        long now = frozen == null ? currentSecond() : firstSecond;
        lastSample = now;
        int slot = Math.floorMod(now, seconds.length);
        if (seconds[slot] != now) {
            seconds[slot] = now;
            network[slot] = 0;
            disk[slot] = 0;
        }
        network[slot] += received;
        disk[slot] += written;
        peak = Math.max(peak, network[slot]);
        diskPeak = Math.max(diskPeak, disk[slot]);
    }

    /**
     * Returns the live window while downloading and the retained window while idle.
     *
     * @return the samples of the chart
     */
    List<DownloadManager.Sample> history() {
        if (frozen != null) return frozen;
        return samplesBefore(currentSecond());
    }

    /**
     * Returns the latest full interval of the current run, or zero when paused or idle.
     *
     * @return the latest sample
     */
    DownloadManager.Sample current() {
        if (frozen != null) return IDLE;
        long second = currentSecond() - 1;
        if (second < firstSecond) return IDLE;
        return sample(second);
    }

    /**
     * Returns a sample or zero if its interval had no transfers.
     *
     * @param second the interval
     * @return its sample
     */
    private DownloadManager.Sample sample(long second) {
        int slot = Math.floorMod(second, seconds.length);
        if (seconds[slot] != second) return IDLE;
        return new DownloadManager.Sample(network[slot], disk[slot]);
    }

    /**
     * Builds a detached window ending immediately before the given chart interval.
     *
     * @param end the first interval left out
     * @return the samples before it
     */
    private List<DownloadManager.Sample> samplesBefore(long end) {
        List<DownloadManager.Sample> result = new ArrayList<>(WINDOW);
        for (long second = end - WINDOW; second < end; second++) {
            result.add(sample(second));
        }
        return List.copyOf(result);
    }

    /** {@return the session network peak in bytes per second} */
    long peak() {
        return peak;
    }

    /** {@return the session disk write peak in bytes per second} */
    long diskPeak() {
        return diskPeak;
    }
}

package com.zyneonstudios.apex.nexapp.downloads;

import com.zyneonstudios.apex.nexapp.logging.Logger;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;

/** Restartable, bounded HTTP reads for managed downloads and their metadata. */
public final class ResumableDownload {
    /** Number of consecutive attempts per user request. */
    private static final int ATTEMPTS = 4;
    /** A complete suffix of one resource representation. */
    private static final Pattern RANGE = Pattern.compile("bytes (\\d+)-(\\d+)/(\\d+)");
    /** Reports staging cleanup failures. */
    private static final Logger LOGGER = Logger.get("Downloads");

    /** Utility class. */
    private ResumableDownload() {}

    /** Signals that the previous connection lost its slot while paused. */
    static final class Reconnect extends IOException {}

    /** HTTP failure carrying the server's backoff and retry policy. */
    public static final class ResponseError extends IOException {
        /** Response status. */
        private final int status;

        /** Minimum time requested by the server before retrying. */
        private final long delay;

        /** {@return the response code from the download server} */
        public int status() { return status; }

        /** Reads the status and optional Retry-After header before closing the response. */
        ResponseError(HttpURLConnection connection, int status) {
            super("HTTP " + status);
            this.status = status;
            this.delay = retryAfter(connection.getHeaderField("Retry-After"));
        }
    }

    /** Reads Retry-After as either seconds or an HTTP date. */
    private static long retryAfter(String header) {
        if (header == null) return 0;
        try {
            return Math.multiplyExact(Long.parseLong(header.strip()), 1000L);
        } catch (NumberFormatException | ArithmeticException e) {
            try {
                return Duration.between(java.time.Instant.now(),
                        ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()).toMillis();
            } catch (DateTimeParseException ignored) {
                return 0;
            }
        }
    }

    /** Opens a request with bounded connect and socket read times, including after a long pause. */
    private static HttpURLConnection connection(String url) throws IOException {
        var connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
        connection.setConnectTimeout(15_000);
        connection.setReadTimeout(30_000);
        connection.setRequestProperty("User-Agent", "NEX App");
        connection.setRequestProperty("Accept-Encoding", "identity");
        return connection;
    }

    /** Retries connection failures and transient HTTP errors, while leaving cancellation immediate. */
    private static <T> T retry(DownloadManager.Job job, DownloadManager.Work<T> work) throws IOException {
        for (int attempt = 1; ; attempt++) {
            job.checkpoint();
            long generation = job.generation();
            try {
                return work.run();
            } catch (Reconnect e) {
                attempt = 0;
            } catch (IOException e) {
                if (e instanceof DownloadManager.Cancelled || Thread.currentThread().isInterrupted()) throw e;
                if (generation != job.generation()) {
                    attempt = 0;
                    continue;
                }
                if (attempt >= ATTEMPTS) throw e;
                long delay = 1000L << (attempt - 1);
                if (e instanceof ResponseError http) {
                    if (http.status != 408 && http.status != 429 && http.status / 100 != 5) throw e;
                    if (http.delay > Duration.ofDays(1).toMillis()) throw e;
                    delay = Math.max(delay, http.delay);
                }
                job.backoff(delay);
            }
        }
    }

    /** Loads small UTF-8 catalog responses with the same retry policy as archive downloads. */
    public static String text(String url, DownloadManager.Job job) throws IOException {
        return retry(job, () -> {
            var http = connection(url);
            try {
                int status = http.getResponseCode();
                if (status != 200) throw new ResponseError(http, status);
                try (var body = http.getInputStream()) {
                    var bytes = new ByteArrayOutputStream();
                    long count = job.copy(body, bytes, false);
                    checkLength(count, http.getContentLengthLong());
                    return bytes.toString(StandardCharsets.UTF_8);
                }
            } finally {
                http.disconnect();
            }
        });
    }

    /** Ensures a prematurely closed response never becomes a completed file. */
    private static void checkLength(long count, long length) throws IOException {
        if (length >= 0 && length != count) throw new IOException("Incomplete download");
    }

    /** Downloads a single managed payload, verifying the supplied SHA-256 before publication.
     * @param url producer-resolved download URL
     * @param target final staging location
     * @param checksum trusted archive identity, or null to require a strong HTTP ETag for resumption
     * @param estimate informational payload size
     * @param job owning transfer
     * @return the fully downloaded file
     * @throws IOException if every eligible attempt failed
     */
    public static Path download(String url, Path target, String checksum, long estimate, DownloadManager.Job job) throws IOException {
        Path directory = target.toAbsolutePath().getParent();
        Files.createDirectories(directory);
        boolean temporary = job.partial() == null;
        Path part = temporary ? Files.createTempFile(directory, "nex-", ".part") : job.partial();
        long lastSize = job.saved().size();
        long expected = lastSize > 0 ? lastSize : estimate;
        var file = job.planFile(estimate);
        try {
            boolean complete = checksum != null && expected > 0 && Files.isRegularFile(part, LinkOption.NOFOLLOW_LINKS)
                    && Files.size(part) == expected && checksum.equalsIgnoreCase(sha256(part));
            if (complete) {
                file.staged(expected, expected);
            } else {
                retry(job, () -> {
                    fetch(url, checksum, part, file);
                    if (checksum != null && !checksum.equalsIgnoreCase(sha256(part))) {
                        discard(part);
                        throw new IOException("Download checksum mismatch");
                    }
                    return null;
                });
            }
            return part.equals(target) ? part : Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            if (temporary) discard(part);
        }
    }

    /** Computes the SHA-256 of a complete payload before installation. */
    public static String sha256(Path file) throws IOException {
        var digest = digest();
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] buffer = new byte[65536];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /** Creates the JDK's required SHA-256 implementation. */
    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Reads one response, appending only a validated suffix. A 200 response replaces the partial file. */
    private static void fetch(String url, String checksum, Path part, DownloadManager.Job.FileTransfer file) throws IOException {
        Path metadata = metadata(part);
        String identity = checksum == null ? HexFormat.of().formatHex(digest().digest(url.getBytes(StandardCharsets.UTF_8))) : checksum;
        var saved = Files.isRegularFile(metadata, LinkOption.NOFOLLOW_LINKS) ? Files.readAllLines(metadata) : List.<String>of();
        String tag = saved.size() == 2 && saved.getFirst().equals(identity) ? saved.getLast() : "";
        boolean resume = saved.size() == 2 && saved.getFirst().equals(identity) && (checksum != null || strong(tag));
        long offset = resume && Files.isRegularFile(part, LinkOption.NOFOLLOW_LINKS) ? Files.size(part) : 0;
        var http = connection(url);
        try {
            if (offset > 0) {
                http.setRequestProperty("Range", "bytes=" + offset + "-");
                if (strong(tag)) http.setRequestProperty("If-Range", tag);
            }
            int status = http.getResponseCode();
            long total = http.getContentLengthLong();
            if (status == 206) {
                try {
                    total = rangeLength(http, offset, checksum == null ? tag : null);
                } catch (IOException e) {
                    Files.deleteIfExists(metadata);
                    throw e;
                }
            } else if (status == 200) {
                offset = 0;
                Files.deleteIfExists(metadata);
                Files.deleteIfExists(part);
                String etag = http.getHeaderField("ETag");
                Files.writeString(metadata, identity + "\n" + (strong(etag) ? etag : "-") + "\n", StandardOpenOption.CREATE_NEW);
            } else if (status == 416 && offset > 0) {
                Files.deleteIfExists(metadata);
                throw new IOException("Partial download expired");
            } else {
                throw new ResponseError(http, status);
            }
            try (InputStream input = http.getInputStream();
                 var output = Files.newOutputStream(part, StandardOpenOption.CREATE, StandardOpenOption.APPEND, LinkOption.NOFOLLOW_LINKS)) {
                checkLength(file.copy(input, output, total, offset), total);
            }
        } finally {
            http.disconnect();
        }
    }

    /** Verifies that the response contains the entire requested suffix of the same payload. */
    private static long rangeLength(HttpURLConnection http, long offset, String expectedTag) throws IOException {
        var range = RANGE.matcher(String.valueOf(http.getHeaderField("Content-Range")));
        if (offset <= 0 || !range.matches() || !range.group(1).equals(Long.toString(offset))
                || expectedTag != null && !expectedTag.equals(http.getHeaderField("ETag")))
            throw new IOException("Invalid download range");
        try {
            long end = Long.parseLong(range.group(2));
            long length = Long.parseLong(range.group(3));
            if (end < offset || end != length - 1) throw new IOException("Invalid download range length");
            checkLength(length - offset, http.getContentLengthLong());
            return length;
        } catch (NumberFormatException e) {
            throw new IOException("Invalid download length", e);
        }
    }

    /** Tests whether a validator identifies exact bytes and is safe to send in an If-Range header. */
    private static boolean strong(String tag) {
        return tag != null && tag.length() > 1 && tag.startsWith("\"") && tag.endsWith("\"")
                && tag.chars().noneMatch(c -> c < 32 || c == 127);
    }

    /** Locates the representation identity alongside its partial file. */
    private static Path metadata(Path part) { return part.resolveSibling(part.getFileName() + ".meta"); }

    /** Removes the payload and its validator on completion or explicit cancellation. */
    static void discard(Path part) {
        try {
            Files.deleteIfExists(part);
            Files.deleteIfExists(metadata(part));
        } catch (IOException e) {
            LOGGER.warn("Could not remove partial download: " + e.getMessage());
        }
    }
}

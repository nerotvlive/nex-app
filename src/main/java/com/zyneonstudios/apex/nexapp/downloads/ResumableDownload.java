package com.zyneonstudios.apex.nexapp.downloads;

import com.zyneonstudios.apex.nexapp.logging.Logger;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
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
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HTTP downloads of a {@link DownloadManager.Job} that continue where they stopped.
 * <p>
 * A partial file keeps a small metadata file next to it ({@code <file>.meta}) with an identity (the expected checksum,
 * or the hash of the URL) and the {@code ETag} of the server. A download only continues with a {@code Range} request if
 * the identity matches and either a checksum or a strong {@code ETag} protects the result; otherwise it starts over.
 * Temporary errors (408, 429, 5xx, network errors) are retried with growing delays, {@code Retry-After} is honoured.
 */
public final class ResumableDownload {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Downloads");

    /** How often a request is tried before the error is reported. */
    private static final int ATTEMPTS = 4;

    /** The {@code Content-Range} header of a partial answer. */
    private static final Pattern RANGE = Pattern.compile("bytes (\\d+)-(\\d+)/(\\d+)");

    /** Not instantiable. */
    private ResumableDownload() {
    }

    /** Thrown when the connection has to be opened again, for example after a pause or a promoted group. */
    static final class Reconnect extends IOException {

        /**
         * Creates the signal without message.
         */
        Reconnect() {
        }
    }

    /** An HTTP answer with an error status. */
    public static final class ResponseError extends IOException {

        /** The HTTP status. */
        private final int status;

        /** How long the server asked to wait in milliseconds, 0 if it didn't. */
        private final long delay;

        /**
         * Creates the error.
         *
         * @param connection the connection with the answer
         * @param status     the HTTP status
         */
        ResponseError(HttpURLConnection connection, int status) {
            super("HTTP " + status);
            this.status = status;
            this.delay = retryAfter(connection.getHeaderField("Retry-After"));
        }

        /**
         * @return the HTTP status
         */
        public int status() {
            return status;
        }

        /**
         * @return {@code true} if trying again later can help (408, 429 and 5xx)
         */
        boolean isTemporary() {
            return status == 408 || status == 429 || status / 100 == 5;
        }
    }

    /**
     * Reads a {@code Retry-After} header, either seconds or an HTTP date.
     *
     * @param header the header, may be {@code null}
     * @return the delay in milliseconds, 0 if there is none or it can't be read
     */
    private static long retryAfter(String header) {
        if (header == null) {
            return 0;
        }
        try {
            return Math.multiplyExact(Long.parseLong(header.strip()), 1000L);
        } catch (NumberFormatException | ArithmeticException e) {
            try {
                Instant until = ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                return Duration.between(Instant.now(), until).toMillis();
            } catch (DateTimeParseException ignored) {
                return 0;
            }
        }
    }

    /**
     * Opens a connection with the timeouts and headers of all managed downloads.
     *
     * @param url the URL
     * @return the connection, not connected yet
     * @throws IOException if the URL is invalid
     */
    private static HttpURLConnection connection(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
        connection.setConnectTimeout(15_000);
        connection.setReadTimeout(30_000);
        connection.setRequestProperty("User-Agent", "NEX App");
        connection.setRequestProperty("Accept-Encoding", "identity");
        return connection;
    }

    /**
     * Runs a request and tries it again after temporary errors. A {@link Reconnect} or a changed connection
     * generation (pause, promote) does not count as an attempt.
     *
     * @param job  the group
     * @param work the request
     * @param <T>  the type of the result
     * @return the result
     * @throws IOException if all attempts failed, the error is permanent or the group was cancelled
     */
    private static <T> T retry(DownloadManager.Job job, DownloadManager.Work<T> work) throws IOException {
        int attempt = 1;
        while (true) {
            job.checkpoint();
            long generation = job.generation();
            try {
                return work.run();
            } catch (Reconnect e) {
                attempt = 1;
                continue;
            } catch (IOException e) {
                if (e instanceof DownloadManager.Cancelled || Thread.currentThread().isInterrupted()) {
                    throw e;
                }
                if (generation != job.generation()) {
                    attempt = 1;
                    continue;
                }
                if (attempt >= ATTEMPTS) {
                    throw e;
                }
                long delay = 1000L << (attempt - 1);
                if (e instanceof ResponseError http) {
                    if (!http.isTemporary() || http.delay > Duration.ofDays(1).toMillis()) {
                        throw e;
                    }
                    delay = Math.max(delay, http.delay);
                }
                job.backoff(delay);
            }
            attempt++;
        }
    }

    /**
     * Downloads a small text file, for example metadata or a checksum list. The bytes count as received but not as
     * file bytes of the group.
     *
     * @param url the URL
     * @param job the group
     * @return the text
     * @throws IOException if the download failed
     */
    public static String text(String url, DownloadManager.Job job) throws IOException {
        return retry(job, () -> {
            HttpURLConnection http = connection(url);
            try {
                int status = http.getResponseCode();
                if (status != 200) {
                    throw new ResponseError(http, status);
                }
                try (InputStream body = http.getInputStream()) {
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    long count = job.copy(body, bytes, false);
                    checkLength(count, http.getContentLengthLong());
                    return bytes.toString(StandardCharsets.UTF_8);
                }
            } finally {
                http.disconnect();
            }
        });
    }

    /**
     * @param count  the received bytes
     * @param length the announced length, negative if unknown
     * @throws IOException if the length is known and differs
     */
    private static void checkLength(long count, long length) throws IOException {
        if (length >= 0 && length != count) {
            throw new IOException("Incomplete download");
        }
    }

    /**
     * Downloads a file. With a partial file of the group ({@link DownloadManager.Job#partial()}) the download continues
     * after a restart, otherwise a temporary file next to the target is used.
     *
     * @param url      the URL
     * @param target   the target file
     * @param checksum the expected SHA-256 checksum as hex, {@code null} if unknown
     * @param estimate the expected size, negative if unknown
     * @param job      the group
     * @return the target file
     * @throws IOException if the download failed or the checksum doesn't match
     */
    public static Path download(String url, Path target, String checksum, long estimate, DownloadManager.Job job) throws IOException {
        Path directory = target.toAbsolutePath().getParent();
        Files.createDirectories(directory);
        boolean temporary = job.partial() == null;
        Path part;
        if (temporary) {
            part = Files.createTempFile(directory, "nex-", ".part");
        } else {
            part = job.partial();
        }
        long lastSize = job.saved().size();
        long expected = lastSize > 0 ? lastSize : estimate;
        DownloadManager.Job.FileTransfer file = job.planFile(estimate);

        try {
            if (isAlreadyComplete(part, checksum, expected)) {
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
            if (part.equals(target)) {
                return part;
            }
            return Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            if (temporary) {
                discard(part);
            }
        }
    }

    /**
     * @param part     the partial file
     * @param checksum the expected checksum or {@code null}
     * @param expected the expected size or a negative value
     * @return {@code true} if the partial file is already the complete, verified file
     * @throws IOException if the file can't be read
     */
    private static boolean isAlreadyComplete(Path part, String checksum, long expected) throws IOException {
        if (checksum == null || expected <= 0) {
            return false;
        }
        if (!Files.isRegularFile(part, LinkOption.NOFOLLOW_LINKS) || Files.size(part) != expected) {
            return false;
        }
        return checksum.equalsIgnoreCase(sha256(part));
    }

    /**
     * @param file a file
     * @return its SHA-256 checksum as lower case hex
     * @throws IOException if the file can't be read
     */
    public static String sha256(Path file) throws IOException {
        MessageDigest digest = digest();
        try (InputStream input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] buffer = new byte[65536];
            int count;
            while ((count = input.read(buffer)) != -1) {
                digest.update(buffer, 0, count);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /**
     * @return a new SHA-256 digest
     */
    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Downloads the missing part of a file, or the whole file if it can't continue safely.
     *
     * @param url      the URL
     * @param checksum the expected checksum or {@code null}
     * @param part     the partial file
     * @param file     the transfer of the group
     * @throws IOException if the request failed
     */
    private static void fetch(String url, String checksum, Path part, DownloadManager.Job.FileTransfer file) throws IOException {
        Path metadata = metadata(part);
        String identity;
        if (checksum != null) {
            identity = checksum;
        } else {
            identity = HexFormat.of().formatHex(digest().digest(url.getBytes(StandardCharsets.UTF_8)));
        }

        List<String> saved = List.of();
        if (Files.isRegularFile(metadata, LinkOption.NOFOLLOW_LINKS)) {
            saved = Files.readAllLines(metadata);
        }
        boolean sameFile = saved.size() == 2 && saved.getFirst().equals(identity);
        String tag = sameFile ? saved.getLast() : "";
        boolean resume = sameFile && (checksum != null || isStrong(tag));
        long offset = 0;
        if (resume && Files.isRegularFile(part, LinkOption.NOFOLLOW_LINKS)) {
            offset = Files.size(part);
        }

        HttpURLConnection http = connection(url);
        try {
            if (offset > 0) {
                http.setRequestProperty("Range", "bytes=" + offset + "-");
                if (isStrong(tag)) {
                    http.setRequestProperty("If-Range", tag);
                }
            }
            int status = http.getResponseCode();
            long total = http.getContentLengthLong();

            if (status == 206) {
                try {
                    String expectedTag = checksum == null ? tag : null;
                    total = rangeLength(http, offset, expectedTag);
                } catch (IOException e) {
                    Files.deleteIfExists(metadata);
                    throw e;
                }
            } else if (status == 200) {
                offset = 0;
                Files.deleteIfExists(metadata);
                Files.deleteIfExists(part);
                String etag = http.getHeaderField("ETag");
                String savedTag = isStrong(etag) ? etag : "-";
                Files.writeString(metadata, identity + "\n" + savedTag + "\n", StandardOpenOption.CREATE_NEW);
            } else if (status == 416 && offset > 0) {
                Files.deleteIfExists(metadata);
                throw new IOException("Partial download expired");
            } else {
                throw new ResponseError(http, status);
            }

            try (InputStream input = http.getInputStream();
                 OutputStream output = Files.newOutputStream(part, StandardOpenOption.CREATE, StandardOpenOption.APPEND, LinkOption.NOFOLLOW_LINKS)) {
                long length = file.copy(input, output, total, offset);
                checkLength(length, total);
            }
        } finally {
            http.disconnect();
        }
    }

    /**
     * Checks a partial answer and returns the full size of the file.
     *
     * @param http        the connection
     * @param offset      the requested start
     * @param expectedTag the {@code ETag} the answer must have, {@code null} to skip the check
     * @return the full size of the file
     * @throws IOException if the answer doesn't continue the partial file exactly
     */
    private static long rangeLength(HttpURLConnection http, long offset, String expectedTag) throws IOException {
        Matcher range = RANGE.matcher(String.valueOf(http.getHeaderField("Content-Range")));
        boolean validStart = offset > 0 && range.matches() && range.group(1).equals(Long.toString(offset));
        boolean validTag = expectedTag == null || expectedTag.equals(http.getHeaderField("ETag"));
        if (!validStart || !validTag) {
            throw new IOException("Invalid download range");
        }
        try {
            long end = Long.parseLong(range.group(2));
            long length = Long.parseLong(range.group(3));
            if (end < offset || end != length - 1) {
                throw new IOException("Invalid download range length");
            }
            checkLength(length - offset, http.getContentLengthLong());
            return length;
        } catch (NumberFormatException e) {
            throw new IOException("Invalid download length", e);
        }
    }

    /**
     * @param tag an {@code ETag}, may be {@code null}
     * @return {@code true} if it is a strong tag (quoted, not {@code W/}) without control characters
     */
    private static boolean isStrong(String tag) {
        if (tag == null || tag.length() < 2 || !tag.startsWith("\"") || !tag.endsWith("\"")) {
            return false;
        }
        return tag.chars().noneMatch(c -> c < 32 || c == 127);
    }

    /**
     * @param part a partial file
     * @return its metadata file
     */
    private static Path metadata(Path part) {
        return part.resolveSibling(part.getFileName() + ".meta");
    }

    /**
     * Deletes a partial file and its metadata. Errors are only logged.
     *
     * @param part the partial file
     */
    static void discard(Path part) {
        try {
            Files.deleteIfExists(part);
            Files.deleteIfExists(metadata(part));
        } catch (IOException e) {
            LOGGER.warn("Could not remove partial download: " + e.getMessage());
        }
    }
}

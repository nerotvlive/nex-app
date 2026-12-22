package com.zyneonstudios.apex.nexapp.minecraft;

import com.zyneonstudios.apex.nexapp.downloads.DownloadManager;
import com.zyneonstudios.apex.nexapp.downloads.ResumableDownload;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.io.OutputStream;
import java.util.Map;

/**
 * Downloads files in parallel and checks them against their size and SHA-1 checksum.
 */
public final class Downloader {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Minecraft");
    /** How many files are downloaded at once. */
    private static final int PARALLEL_DOWNLOADS = 16;
    /** How often a download is tried. */
    private static final int ATTEMPTS = 3;
    /** The user agent of the requests. */
    private static final String USER_AGENT = "NEX App";
    /** The HTTP client of the downloads. */
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    /** Only static methods. */
    private Downloader() {
    }

    /**
     * A file to download.
     *
     * @param url    the source
     * @param target the destination
     * @param sha1   the expected SHA-1 checksum or {@code null}
     * @param size   the expected size or a negative value if unknown
     */
    public record Download(String url, Path target, String sha1, long size) {
    }

    /**
     * @param url the address
     * @return the response body
     * @throws IOException if the request fails or doesn't answer with a 2xx status
     */
    static String text(String url) throws IOException {
        DownloadManager.Job job = DownloadManager.current();
        if (job == null) return send(url, HttpResponse.BodyHandlers.ofString()).body();
        return ResumableDownload.text(url, job);
    }

    /**
     * @param url the address of a JSON document
     * @return the parsed document
     * @throws IOException if the request fails or the response is no JSON
     */
    static JsonNode json(String url) throws IOException {
        return Nodes.parse(text(url), url);
    }

    /**
     * @param url     the address
     * @param handler what to do with the body
     * @param <T>     the type of the body
     * @return the answer
     * @throws IOException if it fails or the status isn't 200
     */
    private static <T> HttpResponse<T> send(String url, HttpResponse.BodyHandler<T> handler) throws IOException {
        DownloadManager.Job job = DownloadManager.current();
        if (job != null) job.checkpoint();
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(60))
                .header("User-Agent", USER_AGENT)
                .GET()
                .build();
        try {
            HttpResponse<T> response = CLIENT.send(request, handler);
            if (response.statusCode() / 100 != 2) {
                if (response.body() instanceof InputStream body) body.close();
                throw new IOException("HTTP " + response.statusCode() + " from " + url);
            }
            return response;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Interrupted while loading " + url);
        }
    }

    /**
     * @param file a file
     * @param sha1 the expected checksum or {@code null} to skip the check
     * @param size the expected size or a negative value to skip the check
     * @return {@code true} if the file exists and matches
     * @throws IOException if the file can't be read
     */
    static boolean isValid(Path file, String sha1, long size) throws IOException {
        if (!Files.isRegularFile(file)) return false;
        if (size >= 0 && Files.size(file) != size) return false;
        return sha1 == null || sha1.isBlank() || sha1.equalsIgnoreCase(sha1(file));
    }

    /**
     * @param file a file
     * @return the SHA-1 checksum as lower case hex text
     * @throws IOException if the file can't be read
     */
    static String sha1(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] buffer = new byte[65536];
            int read;
            while ((read = in.read(buffer)) > 0) digest.update(buffer, 0, read);
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /**
     * Downloads a file unless a matching one exists, with retries.
     *
     * @param download the file
     * @param quick    {@code true} to accept an existing file by its size only, used for content addressed assets
     * @throws IOException if every attempt failed
     */
    static void download(Download download, boolean quick) throws IOException {
        if (isValid(download.target(), quick ? null : download.sha1(), download.size())) return;
        downloadMissing(download, planFile(download.size()));
    }

    /**
     * Registers an uncached payload once, independently of the number of HTTP attempts.
     *
     * @param bytes the expected size, negative if unknown
     * @return the progress record of the file
     */
    static DownloadManager.Job.FileTransfer planFile(long bytes) {
        DownloadManager.Job job = DownloadManager.current();
        return job == null ? null : job.planFile(bytes);
    }

    /**
     * Downloads a required file, reusing its size and progress record on retry.
     *
     * @param download the file
     * @param file     its progress record
     * @throws IOException if every attempt failed
     */
    static void downloadMissing(Download download, DownloadManager.Job.FileTransfer file) throws IOException {
        IOException failure = null;
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            try {
                fetch(download, file);
                return;
            } catch (InterruptedIOException e) {
                throw e;
            } catch (IOException e) {
                failure = e;
            }
        }
        throw failure;
    }

    /**
     * Writes one download attempt and validates it before publication.
     *
     * @param download the file
     * @param file     its progress record
     * @throws IOException if it fails or the file doesn't match
     */
    private static void fetch(Download download, DownloadManager.Job.FileTransfer file) throws IOException {
        Path target = download.target();
        Files.createDirectories(target.getParent());
        Path part = Files.createTempFile(target.getParent(), target.getFileName().toString(), ".part");
        try {
            HttpResponse<InputStream> response = send(download.url(), HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body(); OutputStream output = Files.newOutputStream(part)) {
                if (file == null) body.transferTo(output);
                else file.copy(body, output, response.headers().firstValueAsLong("Content-Length").orElse(-1));
            }
            if (!isValid(part, download.sha1(), download.size())) {
                throw new IOException("Checksum mismatch for " + download.url());
            }
            try {
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(part);
        }
    }

    /**
     * Downloads many files in parallel and reports the number of finished files.
     *
     * @param downloads the files, duplicates of the same target are downloaded once
     * @param listener  receives the progress
     * @param quick     {@code true} to accept existing files by their size only
     * @throws IOException if at least one file failed, after all others were tried
     */
    public static void downloadAll(Collection<Download> downloads, InstallListener listener, boolean quick) throws IOException {
        Map<Path, Download> unique = new LinkedHashMap<>();
        for (Download download : downloads) unique.putIfAbsent(download.target(), download);
        int total = unique.size();
        if (total == 0) return;
        List<IOException> failures = Collections.synchronizedList(new ArrayList<>());
        listener.onProgress(0, total);
        DownloadManager.Job job = DownloadManager.current();
        Map<Download, DownloadManager.Job.FileTransfer> missing = new LinkedHashMap<>();
        for (Download download : unique.values()) {
            if (job != null) job.checkpoint();
            try {
                if (!isValid(download.target(), quick ? null : download.sha1(), download.size())) {
                    missing.put(download, planFile(download.size()));
                }
            } catch (IOException e) {
                failures.add(e);
                LOGGER.warn("Failed to check " + download.target() + ": " + e.getMessage());
            }
        }
        AtomicInteger done = new AtomicInteger(total - missing.size());
        if (done.get() > 0) listener.onProgress(done.get(), total);
        try (ExecutorService executor = Executors.newFixedThreadPool(PARALLEL_DOWNLOADS, Thread.ofVirtual().name("nex-download-", 0).factory())) {
            for (Map.Entry<Download, DownloadManager.Job.FileTransfer> entry : missing.entrySet()) {
                Download download = entry.getKey();
                DownloadManager.Job.FileTransfer file = entry.getValue();
                executor.submit(() -> {
                    try {
                        if (job == null) downloadMissing(download, file);
                        else job.worker(() -> {
                            downloadMissing(download, file);
                            return null;
                        });
                    } catch (DownloadManager.Cancelled e) {
                        return;
                    } catch (IOException e) {
                        failures.add(e);
                        LOGGER.warn("Failed to download " + download.url() + ": " + e.getMessage());
                    }
                    listener.onProgress(done.incrementAndGet(), total);
                });
            }
        }
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Download interrupted");
        if (!failures.isEmpty()) {
            GameInstallException exception = new GameInstallException(failures.size() + " of " + total + " files failed to download: " + failures.getFirst().getMessage());
            failures.stream().skip(1).limit(10).forEach(exception::addSuppressed);
            throw exception;
        }
    }
}

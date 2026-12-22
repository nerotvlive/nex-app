package com.zyneonstudios.apex.nexapp.utils;

import com.zyneonstudios.apex.nexapp.downloads.DownloadManager;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.io.OutputStream;

/**
 * Small HTTP helper around a single shared {@link HttpClient}.
 * <p>
 * Sharing one client keeps connections pooled and avoids creating a new thread pool for every request.
 */
public final class Http {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Http");

    /** How long a request may take. */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    /** The user agent of the requests. */
    private static final String USER_AGENT = "NEX App";
    /** The shared HTTP client. */
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    /** Only static methods. */
    private Http() {
    }

    /**
     * @return the shared HTTP client
     */
    public static HttpClient client() {
        return CLIENT;
    }

    /**
     * Creates a request builder with the default timeout and user agent.
     *
     * @param url the target URL
     * @return a GET request builder
     */
    public static HttpRequest.Builder request(String url) {
        return HttpRequest.newBuilder(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .header("User-Agent", USER_AGENT);
    }

    /**
     * Loads a JSON object and never throws.
     *
     * @param url the URL of the JSON document
     * @return the parsed object or {@code null} if the request or the parsing failed
     */
    public static ObjectNode getJson(String url) {
        try {
            return getJsonOrThrow(url);
        } catch (Exception e) {
            LOGGER.warn("Failed to get JSON from \"" + url + "\": " + e.getMessage());
            return null;
        }
    }

    /**
     * Loads a JSON object.
     *
     * @param url the URL of the JSON document
     * @return the parsed object
     * @throws IOException if the request fails, returns an error status or the response is no JSON object
     * @throws InterruptedException if the calling thread is interrupted
     */
    public static ObjectNode getJsonOrThrow(String url) throws IOException, InterruptedException {
        HttpResponse<InputStream> response = CLIENT.send(request(url).header("Accept", "application/json").GET().build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IOException("HTTP " + response.statusCode() + " from " + url);
            }
            JsonNode tree = Json.mapper().readTree(body);
            if (!(tree instanceof ObjectNode objectNode)) {
                throw new IOException("Expected a JSON object, got " + tree.getNodeType());
            }
            return objectNode;
        }
    }

    /**
     * Downloads a file. The download is written to a temporary file first, so a broken download never leaves a
     * half written target behind.
     *
     * @param url    the URL to download
     * @param target the target file, parent directories are created
     * @return the downloaded file
     * @throws IOException if the download fails
     * @throws InterruptedException if the calling thread is interrupted
     */
    public static Path download(String url, Path target) throws IOException, InterruptedException {
        Files.createDirectories(target.toAbsolutePath().getParent());
        Path temp = Files.createTempFile(target.toAbsolutePath().getParent(), "nex-update-", ".download");
        try {
            HttpResponse<InputStream> response = CLIENT.send(request(url).timeout(Duration.ofMinutes(10)).GET().build(), HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body(); OutputStream output = Files.newOutputStream(temp)) {
                if (response.statusCode() / 100 != 2) throw new IOException("HTTP " + response.statusCode());
                long size = response.headers().firstValueAsLong("Content-Length").orElse(-1);
                DownloadManager.Job job = DownloadManager.current();
                if (job != null) job.progress(0, Math.max(0, size));
                long copied = job == null ? body.transferTo(output) : job.planFile(size).copy(body, output, size);
                if (size >= 0 && copied != size) throw new IOException("Incomplete update download");
            }
            return Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}

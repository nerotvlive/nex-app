package com.zyneonstudios.apex.nexapp.connect;

import com.zyneonstudios.apex.connect.protocol.error.ErrorCode;
import com.zyneonstudios.apex.connect.protocol.error.ProblemFields;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;

/**
 * REST calls to the Apex server with {@link java.net.http.HttpClient}. Requests and answers are JSON, errors become
 * {@link ApexApiException}s with the stable code of the problem response. Tokens only go into the
 * {@code Authorization} header and are never logged.
 */
final class ApexHttpClient {

    /** The time a request may take. */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);
    /** The largest answer that is read. */
    private static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;

    /** The HTTP client, also used for the WebSocket. */
    private final HttpClient http;
    /** The server URL without trailing slash. */
    private final URI server;
    /** The {@code User-Agent} header. */
    private final String userAgent;

    /**
     * @param server    the server URL without trailing slash
     * @param userAgent the {@code User-Agent} header
     */
    ApexHttpClient(URI server, String userAgent) {
        this.server = server;
        this.userAgent = userAgent;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /**
     * @return the HTTP client
     */
    HttpClient http() {
        return http;
    }

    /**
     * @return the server URL without trailing slash
     */
    URI server() {
        return server;
    }

    /**
     * @return the {@code User-Agent} header
     */
    String userAgent() {
        return userAgent;
    }

    /**
     * Sends a {@code POST} request with a JSON body.
     *
     * @param path        the path below the server URL, like {@code /v1/auth/refresh}
     * @param body        the body, serialized as JSON, {@code null} for none
     * @param accessToken the access token, {@code null} for unauthenticated requests
     * @param type        the type of the answer, {@code Void.class} to ignore it
     * @param <T>         the type of the answer
     * @return the answer, {@code null} for {@code Void.class} or an empty answer
     * @throws IOException          if the server couldn't be reached
     * @throws ApexApiException     if the server answered with an error
     * @throws InterruptedException if the thread was interrupted
     */
    <T> T post(String path, Object body, String accessToken, Class<T> type) throws IOException, ApexApiException, InterruptedException {
        return send("POST", path, body, accessToken, type);
    }

    /**
     * Sends a {@code GET} request.
     *
     * @param path        the path below the server URL
     * @param accessToken the access token
     * @param type        the type of the answer
     * @param <T>         the type of the answer
     * @return the answer
     * @throws IOException          if the server couldn't be reached
     * @throws ApexApiException     if the server answered with an error
     * @throws InterruptedException if the thread was interrupted
     */
    <T> T get(String path, String accessToken, Class<T> type) throws IOException, ApexApiException, InterruptedException {
        return send("GET", path, null, accessToken, type);
    }

    /**
     * Sends a request.
     *
     * @param method      the HTTP method
     * @param path        the path below the server URL
     * @param body        the JSON body or {@code null}
     * @param accessToken the access token or {@code null}
     * @param type        the type of the answer
     * @param <T>         the type of the answer
     * @return the answer
     * @throws IOException          if the server couldn't be reached
     * @throws ApexApiException     if the server answered with an error
     * @throws InterruptedException if the thread was interrupted
     */
    private <T> T send(String method, String path, Object body, String accessToken, Class<T> type) throws IOException, ApexApiException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(server + path))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("User-Agent", userAgent);
        if (accessToken != null) request.header("Authorization", "Bearer " + accessToken);
        if (body != null) {
            request.header("Content-Type", "application/json");
            request.method(method, HttpRequest.BodyPublishers.ofString(ApexJson.MAPPER.writeValueAsString(body), StandardCharsets.UTF_8));
        } else {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        }
        HttpResponse<byte[]> response = http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        byte[] bytes = response.body() == null ? new byte[0] : response.body();
        if (bytes.length > MAX_RESPONSE_BYTES) throw new IOException("The answer of the Apex server is too large");
        if (response.statusCode() >= 200 && response.statusCode() < 300) {
            if (type == Void.class || bytes.length == 0) return null;
            return ApexJson.MAPPER.readValue(bytes, type);
        }
        throw problem(response.statusCode(), bytes, response.headers().firstValue("Retry-After").orElse(null));
    }

    /**
     * Reads a problem response.
     *
     * @param status     the HTTP status
     * @param body       the body
     * @param retryAfter the {@code Retry-After} header or {@code null}
     * @return the exception
     */
    static ApexApiException problem(int status, byte[] body, String retryAfter) {
        ErrorCode code = ErrorCode.UNKNOWN;
        String detail = null;
        String banReason = null;
        Instant banExpiresAt = null;
        try {
            JsonNode node = body.length == 0 ? null : ApexJson.MAPPER.readTree(body);
            if (node != null && node.isObject()) {
                code = ErrorCode.fromCode(text(node, ProblemFields.CODE));
                detail = text(node, "detail");
                banReason = text(node, ProblemFields.BAN_REASON);
                String expires = text(node, ProblemFields.BAN_EXPIRES_AT);
                if (expires != null) banExpiresAt = Instant.parse(expires);
            }
        } catch (RuntimeException e) {
            detail = null;
        }
        return new ApexApiException(status, code, detail, retryAfter(retryAfter), banReason, banExpiresAt);
    }

    /**
     * @param node  a JSON object
     * @param field the field
     * @return the text of the field, {@code null} if it is missing or no string
     */
    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.isString() ? value.asString() : null;
    }

    /**
     * @param value the {@code Retry-After} header in seconds, may be {@code null}
     * @return the delay, {@code null} if there is none or it can't be read
     */
    private static Duration retryAfter(String value) {
        if (value == null) return null;
        try {
            long seconds = Long.parseLong(value.strip());
            return seconds < 0 ? null : Duration.ofSeconds(Math.min(seconds, 86_400));
        } catch (NumberFormatException | DateTimeParseException e) {
            return null;
        }
    }
}

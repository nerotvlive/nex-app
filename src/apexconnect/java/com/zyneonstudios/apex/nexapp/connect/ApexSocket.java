package com.zyneonstudios.apex.nexapp.connect;

import com.zyneonstudios.apex.connect.protocol.ApexProtocol;
import com.zyneonstudios.apex.connect.protocol.realtime.Envelope;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The WebSocket connection to {@code /v1/ws}. It reads envelopes and hands them to a {@link Handler}, sends client
 * operations and reports the end of the connection exactly once. Pings of the server are answered by
 * {@link java.net.http.WebSocket} itself. Unknown envelope types are passed on and ignored by the service.
 */
final class ApexSocket implements WebSocket.Listener {

    /** The largest text message that is accepted, the server limits frames far below. */
    private static final int MAX_MESSAGE_CHARS = 1024 * 1024;

    /**
     * Receives what happens on the connection.
     */
    interface Handler {

        /**
         * Called for every envelope the server sends.
         *
         * @param envelope the envelope, its {@code data} still untyped
         */
        void onEnvelope(Envelope envelope);

        /**
         * Called once when the connection ended.
         *
         * @param code   the close code, {@code -1} if the connection failed without one
         * @param reason the close reason or error message, may be empty
         */
        void onClosed(int code, String reason);
    }

    /** The receiver of envelopes and of the end of the connection. */
    private final Handler handler;
    /** Collects the parts of a text message. */
    private final StringBuilder buffer = new StringBuilder();
    /** Set when the end of the connection was reported. */
    private final AtomicBoolean ended = new AtomicBoolean();
    /** The connection, set once it is open. */
    private volatile WebSocket webSocket;

    /**
     * @param handler the receiver of envelopes and of the end of the connection
     */
    private ApexSocket(Handler handler) {
        this.handler = handler;
    }

    /**
     * Opens the connection.
     *
     * @param http        the HTTP client
     * @param server      the server URL, {@code https} becomes {@code wss}
     * @param accessToken the access token for the handshake
     * @param userAgent   the {@code User-Agent} header
     * @param handler     the receiver of envelopes and of the end of the connection
     * @return the open connection
     */
    static CompletableFuture<ApexSocket> connect(HttpClient http, URI server, String accessToken, String userAgent, Handler handler) {
        ApexSocket socket = new ApexSocket(handler);
        String scheme = "https".equalsIgnoreCase(server.getScheme()) ? "wss" : "ws";
        URI uri = URI.create(scheme + server.toString().substring(server.getScheme().length()) + ApexProtocol.WEBSOCKET_PATH);
        return http.newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + accessToken)
                .header("User-Agent", userAgent)
                .buildAsync(uri, socket)
                .thenApply(webSocket -> socket);
    }

    /**
     * Sends a client operation.
     *
     * @param type the envelope type
     * @param data the data, serialized as JSON
     * @return {@code true} if it was sent
     */
    synchronized boolean send(String type, Object data) {
        WebSocket current = webSocket;
        if (current == null || ended.get() || current.isOutputClosed()) return false;
        try {
            String text = ApexJson.MAPPER.writeValueAsString(new Envelope(ApexProtocol.VERSION, type, UUID.randomUUID(), null, data));
            current.sendText(text, true).get(15, TimeUnit.SECONDS);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Closes the connection normally. The handler is not told about it.
     */
    void close() {
        ended.set(true);
        WebSocket current = webSocket;
        if (current == null) return;
        current.sendClose(WebSocket.NORMAL_CLOSURE, "")
                .orTimeout(5, TimeUnit.SECONDS)
                .whenComplete((ignored, error) -> current.abort());
    }

    @Override
    public void onOpen(WebSocket webSocket) {
        this.webSocket = webSocket;
        webSocket.request(1);
    }

    @Override
    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
        buffer.append(data);
        if (buffer.length() > MAX_MESSAGE_CHARS) {
            buffer.setLength(0);
            webSocket.abort();
            end(-1, "Message too large");
            return null;
        }
        if (last) {
            String text = buffer.toString();
            buffer.setLength(0);
            Envelope envelope = null;
            try {
                envelope = ApexJson.MAPPER.readValue(text, Envelope.class);
            } catch (RuntimeException ignored) {
            }
            if (envelope != null && envelope.type() != null && !ended.get()) handler.onEnvelope(envelope);
        }
        webSocket.request(1);
        return null;
    }

    @Override
    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
        end(statusCode, reason);
        return null;
    }

    @Override
    public void onError(WebSocket webSocket, Throwable error) {
        end(-1, error == null || error.getMessage() == null ? "" : error.getMessage());
    }

    /**
     * Reports the end of the connection once, unless it was closed by {@link #close()}.
     *
     * @param code   the close code
     * @param reason the reason
     */
    private void end(int code, String reason) {
        if (ended.compareAndSet(false, true)) handler.onClosed(code, reason == null ? "" : reason);
    }
}

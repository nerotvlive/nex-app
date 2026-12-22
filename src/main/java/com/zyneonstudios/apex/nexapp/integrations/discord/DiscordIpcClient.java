package com.zyneonstudios.apex.nexapp.integrations.discord;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.Closeable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;

/**
 * A connection to the local Discord client over its IPC socket or named pipe.
 * <p>
 * {@link DiscordRichPresence} handles reconnecting and rate limits, use this class directly only for other commands.
 */
public final class DiscordIpcClient implements Closeable {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Discord");

    /** How long Discord may take to answer the handshake. */
    private static final Duration READY_TIMEOUT = Duration.ofSeconds(10);
    /** How long Discord may take to answer a command. */
    private static final Duration COMMAND_TIMEOUT = Duration.ofSeconds(10);

    /** The socket or pipe to Discord. */
    private final DiscordTransport transport;
    /** Reads and writes the JSON payloads. */
    private final ObjectMapper mapper = Json.mapper();
    /** The commands waiting for an answer, by nonce. */
    private final Map<String, CompletableFuture<JsonNode>> pending = new ConcurrentHashMap<>();
    /** Completes with the user when Discord accepted the handshake. */
    private final CompletableFuture<DiscordUser> ready = new CompletableFuture<>();
    /** Completes when the connection is closed. */
    private final CompletableFuture<Void> closed = new CompletableFuture<>();
    /** Reads the frames from Discord. */
    private final Thread reader;

    /** @param transport the connection to Discord */
    private DiscordIpcClient(DiscordTransport transport) {
        this.transport = transport;
        this.reader = Thread.ofPlatform().daemon().name("nex-discord-reader").unstarted(this::readLoop);
    }

    /**
     * Connects and waits for Discord to accept the handshake.
     *
     * @param clientId the id of the Discord application
     * @return the connected client
     * @throws IOException if Discord isn't running or rejected the handshake
     */
    public static DiscordIpcClient connect(String clientId) throws IOException {
        DiscordIpcClient client = new DiscordIpcClient(DiscordTransport.connect());
        try {
            ObjectNode handshake = client.mapper.createObjectNode().put("v", 1).put("client_id", clientId);
            client.transport.write(new DiscordFrame(DiscordOpcode.HANDSHAKE, client.mapper.writeValueAsBytes(handshake)));
            client.reader.start();
            client.ready.get(READY_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
            return client;
        } catch (ExecutionException e) {
            client.close();
            throw e.getCause() instanceof IOException io ? io : new IOException(e.getCause().getMessage(), e.getCause());
        } catch (TimeoutException e) {
            client.close();
            throw new IOException("Discord did not answer the handshake", e);
        } catch (InterruptedException e) {
            client.close();
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while connecting to Discord", e);
        } catch (RuntimeException | IOException e) {
            client.close();
            throw e;
        }
    }

    /**
     * @return the user Discord reported on connect
     */
    public DiscordUser getUser() {
        return ready.getNow(null);
    }

    /**
     * @return {@code true} while the connection is open
     */
    public boolean isConnected() {
        return transport.isOpen() && !closed.isDone();
    }

    /**
     * @return a future that completes when the connection is closed
     */
    public CompletableFuture<Void> onClose() {
        return closed;
    }

    /**
     * @param activity the activity, {@code null} clears it
     * @return a future with Discord's answer
     */
    public CompletableFuture<JsonNode> setActivity(DiscordActivity activity) {
        ObjectNode args = mapper.createObjectNode().put("pid", ProcessHandle.current().pid());
        if (activity == null) args.putNull("activity");
        else args.set("activity", activity.toJson(mapper));
        return command("SET_ACTIVITY", args);
    }

    /**
     * Sends an RPC command.
     *
     * @param command the command, for example {@code SET_ACTIVITY}
     * @param args    the command arguments
     * @return a future with the {@code data} of Discord's answer, it fails after ten seconds without answer
     */
    public CompletableFuture<JsonNode> command(String command, ObjectNode args) {
        String nonce = UUID.randomUUID().toString();
        CompletableFuture<JsonNode> future = new CompletableFuture<JsonNode>().orTimeout(COMMAND_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        future.whenComplete((_, _) -> pending.remove(nonce));
        pending.put(nonce, future);
        try {
            ObjectNode payload = mapper.createObjectNode().put("cmd", command).put("nonce", nonce);
            payload.set("args", args);
            transport.write(new DiscordFrame(DiscordOpcode.FRAME, mapper.writeValueAsBytes(payload)));
        } catch (Exception e) {
            future.completeExceptionally(e);
        }
        return future;
    }

    /** Reads frames until the connection closes and answers pings. */
    private void readLoop() {
        IOException cause = null;
        try {
            while (transport.isOpen()) {
                DiscordFrame frame = transport.read();
                switch (frame.opcode()) {
                    case PING -> transport.write(new DiscordFrame(DiscordOpcode.PONG, frame.payload()));
                    case FRAME -> handle(mapper.readTree(frame.payload()));
                    case CLOSE -> {
                        JsonNode data = mapper.readTree(frame.payload());
                        throw new IOException("Discord closed the connection: " + data.path("message").asString(new String(frame.payload(), StandardCharsets.UTF_8)));
                    }
                    default -> {
                    }
                }
            }
        } catch (IOException e) {
            cause = e;
        } catch (RuntimeException e) {
            cause = new IOException(e.getMessage(), e);
        } finally {
            shutdown(cause != null ? cause : new IOException("Discord connection closed"));
        }
    }

    /**
     * @param message a payload from Discord: the ready event, an answer to a command or an error
     */
    private void handle(JsonNode message) {
        String event = message.path("evt").asString("");
        if ("READY".equals(event) && "DISPATCH".equals(message.path("cmd").asString(""))) {
            ready.complete(DiscordUser.of(message.path("data").path("user")));
            return;
        }
        String nonce = message.path("nonce").asString("");
        CompletableFuture<JsonNode> future = nonce.isEmpty() ? null : pending.get(nonce);
        if ("ERROR".equals(event)) {
            IOException error = new IOException("Discord error " + message.path("data").path("code").asInt() + ": " + message.path("data").path("message").asString(""));
            if (future != null) future.completeExceptionally(error);
            else ready.completeExceptionally(error);
            return;
        }
        if (future != null) future.complete(message.path("data"));
    }

    /**
     * Closes the connection and fails everything that still waits.
     *
     * @param cause why it closes, {@code null} if it was closed on purpose
     */
    private void shutdown(IOException cause) {
        try {
            transport.close();
        } catch (IOException e) {
            LOGGER.warn("Failed to close the connection: " + e.getMessage());
        }
        ready.completeExceptionally(cause);
        for (CompletableFuture<JsonNode> future : pending.values()) future.completeExceptionally(cause);
        closed.complete(null);
    }

    /** Closes the connection. */
    @Override
    public void close() {
        if (transport.isOpen()) {
            try {
                transport.write(new DiscordFrame(DiscordOpcode.CLOSE, mapper.writeValueAsBytes(mapper.createObjectNode())));
            } catch (Exception ignored) {
            }
        }
        if (!reader.isAlive()) shutdown(new IOException("Discord connection closed"));
        else {
            try {
                transport.close();
            } catch (IOException e) {
                LOGGER.warn("Failed to close the connection: " + e.getMessage());
            }
        }
    }
}

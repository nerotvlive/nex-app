package com.zyneonstudios.apex.nexapp.integrations.discord;

import com.zyneonstudios.apex.nexapp.springboot.controllers.ApiController;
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

public final class DiscordIpcClient implements Closeable {

    private static final Duration READY_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration COMMAND_TIMEOUT = Duration.ofSeconds(10);

    private final DiscordTransport transport;
    private final ObjectMapper mapper = ApiController.getObjectMapper();
    private final Map<String, CompletableFuture<JsonNode>> pending = new ConcurrentHashMap<>();
    private final CompletableFuture<DiscordUser> ready = new CompletableFuture<>();
    private final CompletableFuture<Void> closed = new CompletableFuture<>();
    private final Thread reader;

    private DiscordIpcClient(DiscordTransport transport) {
        this.transport = transport;
        this.reader = Thread.ofPlatform().daemon().name("nex-discord-reader").unstarted(this::readLoop);
    }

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

    public DiscordUser getUser() {
        return ready.getNow(null);
    }

    public boolean isConnected() {
        return transport.isOpen() && !closed.isDone();
    }

    public CompletableFuture<Void> onClose() {
        return closed;
    }

    public CompletableFuture<JsonNode> setActivity(DiscordActivity activity) {
        ObjectNode args = mapper.createObjectNode().put("pid", ProcessHandle.current().pid());
        if (activity == null) args.putNull("activity");
        else args.set("activity", activity.toJson(mapper));
        return command("SET_ACTIVITY", args);
    }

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

    private void shutdown(IOException cause) {
        try {
            transport.close();
        } catch (IOException e) {
            System.err.println("[Discord] Failed to close the connection: " + e.getMessage());
        }
        ready.completeExceptionally(cause);
        for (CompletableFuture<JsonNode> future : pending.values()) future.completeExceptionally(cause);
        closed.complete(null);
    }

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
                System.err.println("[Discord] Failed to close the connection: " + e.getMessage());
            }
        }
    }
}

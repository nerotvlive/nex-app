package com.zyneonstudios.apex.nexapp.server.controller;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import com.zyneonstudios.apex.nexapp.window.WebviewWindow;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import static com.zyneonstudios.apex.nexapp.server.controller.AuthenticationController.CSRF_HEADER;

/**
 * Connects browser tabs to the app as remote windows, so a browser showing the frontend while the app runs (the
 * development server or the official web version connected to the app) behaves like a window of the app.
 * <p>
 * {@code GET /api/window/events} opens a server-sent event stream. Its first event {@code hello} holds the window
 * {@code id}, the secret {@code token} and the names of the {@code bindings}; after that every {@code command} event is
 * a window operation, see {@link WebviewWindow#connectRemote(String, boolean, java.util.function.Consumer)}.
 * {@code POST /api/window/call} runs a binding for the tab and needs the header
 * {@value AuthenticationController#CSRF_HEADER}.
 */
@RestController
@RequestMapping("/api/window")
public class WindowController {

    private static final Logger LOGGER = Logger.get("Window");
    private static final long KEEP_ALIVE_SECONDS = 20;
    private static final ScheduledExecutorService KEEP_ALIVE = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("nex-window-keepalive").factory());

    /**
     * Connects a browser tab.
     *
     * @param mode {@code secondary} for a secondary window, otherwise the tab counts as main window
     * @param path the frontend path the tab shows
     * @return the event stream
     */
    @GetMapping("/events")
    public SseEmitter events(@RequestParam(defaultValue = "primary") String mode, @RequestParam(defaultValue = "/") String path) {
        SseEmitter emitter = new SseEmitter(0L);
        String page = path.startsWith("/") ? path : "/" + path;
        WebviewWindow window = WebviewWindow.connectRemote(page, "secondary".equals(mode), command -> send(emitter, "command", command));
        ScheduledFuture<?> keepAlive = KEEP_ALIVE.scheduleAtFixedRate(() -> {
            try {
                synchronized (emitter) {
                    emitter.send(SseEmitter.event().comment("keep-alive"));
                }
            } catch (IOException | IllegalStateException e) {
                emitter.complete();
            }
        }, KEEP_ALIVE_SECONDS, KEEP_ALIVE_SECONDS, TimeUnit.SECONDS);
        Runnable disconnect = () -> {
            keepAlive.cancel(false);
            WebviewWindow.disconnectRemote(window.getId());
        };
        emitter.onCompletion(disconnect);
        emitter.onTimeout(disconnect);
        emitter.onError(_ -> disconnect.run());
        ObjectNode hello = Json.object();
        hello.put("id", window.getId());
        hello.put("token", window.getRemoteToken());
        hello.set("bindings", Json.mapper().valueToTree(new TreeSet<>(window.getBindingNames())));
        send(emitter, "hello", Json.mapper().writeValueAsString(hello));
        return emitter;
    }

    private static void send(SseEmitter emitter, String event, String data) {
        try {
            synchronized (emitter) {
                emitter.send(SseEmitter.event().name(event).data(data));
            }
        } catch (IOException | IllegalStateException e) {
            emitter.complete();
        }
    }

    /**
     * Runs a binding for a browser tab, body: {@code id}, {@code token}, {@code name} and {@code args} (an array).
     *
     * @param csrf the {@value AuthenticationController#CSRF_HEADER} header
     * @param body the request body
     * @return {@code status} {@code ok} with the {@code result} of the binding, or {@code error} with a {@code message}
     */
    @PostMapping("/call")
    public ResponseEntity<ObjectNode> call(@RequestHeader(value = CSRF_HEADER, required = false) String csrf, @RequestBody(required = false) Map<String, Object> body) {
        ObjectNode answer = Json.object();
        if (csrf == null || body == null) {
            answer.put("status", "error").put("message", "Missing " + CSRF_HEADER + " header");
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(answer);
        }
        try {
            String args = Json.mapper().writeValueAsString(body.get("args") == null ? List.of() : body.get("args"));
            String result = WebviewWindow.invokeRemote(string(body, "id"), string(body, "token"), string(body, "name"), args);
            JsonNode value = result == null || result.isBlank() ? null : Json.mapper().readTree(result);
            answer.put("status", "ok").set("result", value);
            return ResponseEntity.ok(answer);
        } catch (IllegalArgumentException e) {
            answer.put("status", "error").put("message", e.getMessage());
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(answer);
        } catch (Exception e) {
            LOGGER.warn("Binding {} failed for a browser tab: {}", string(body, "name"), e.getMessage());
            answer.put("status", "error").put("message", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            return ResponseEntity.ok(answer);
        }
    }

    private static String string(Map<String, Object> body, String key) {
        Object value = body.get(key);
        return value == null ? null : value.toString();
    }
}

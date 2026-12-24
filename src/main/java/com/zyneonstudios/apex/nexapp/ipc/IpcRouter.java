package com.zyneonstudios.apex.nexapp.ipc;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.metrics.Metrics;
import com.zyneonstudios.apex.nexapp.utils.Json;
import com.zyneonstudios.apex.nexapp.window.WebviewWindow;
import io.avaje.webview.WebviewBindingException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * The bridge between the frontend and the backend, the replacement of the local REST API.
 * <p>
 * Every window gets the asynchronous binding {@value #BINDING}{@code (command, payload)}. The binding only starts
 * the command and returns at once, so the UI thread never waits for it. The handler runs on a virtual thread (or a
 * platform thread for commands registered with {@link #registerNative(String, IpcHandler)}); its result resolves the
 * promise of {@code ipcInvoke()} in the frontend. Failures reject it with a JSON object of an HTTP-like
 * {@code status} and a {@code message}.
 * <p>
 * Only pages in native windows can call commands. There is no network endpoint, so no website and no other process
 * can reach them. Command names are dot-separated identifiers like {@code downloads.control}.
 */
public final class IpcRouter {

    /** The name of the binding every window gets. */
    public static final String BINDING = "nexIpc";

    /** The logger of the bridge. */
    private static final Logger LOGGER = Logger.get("IPC");

    /** The allowed command names. */
    private static final Pattern COMMAND = Pattern.compile("[A-Za-z][A-Za-z0-9]*(\\.[A-Za-z][A-Za-z0-9]*)*");

    /** The shared router of the application. */
    private static final IpcRouter INSTANCE = new IpcRouter();

    /** The registered commands by name. */
    private final Map<String, Registration> handlers = new ConcurrentHashMap<>();

    /** Runs the commands, one virtual thread per call. */
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    /** {@code true} once the backend services the commands use are ready. */
    private volatile boolean ready = false;

    /**
     * A registered command.
     *
     * @param handler the handler
     * @param platformThread {@code true} if the handler needs its own platform thread, for example for native dialogs
     */
    private record Registration(IpcHandler handler, boolean platformThread) {
    }

    /** Use {@link #get()}. */
    private IpcRouter() {
    }

    /**
     * @return the shared router of the application
     */
    public static IpcRouter get() {
        return INSTANCE;
    }

    /**
     * Registers a command that runs on a virtual thread.
     *
     * @param command the command name, dot-separated identifiers like {@code downloads.control}
     * @param handler the handler
     * @throws IllegalArgumentException if the name is invalid
     * @throws IllegalStateException    if the command is already registered
     */
    public void register(String command, IpcHandler handler) {
        add(command, new Registration(handler, false));
    }

    /**
     * Registers a command that runs on its own platform thread. Use it for handlers that call native code which
     * depends on the thread, for example COM file dialogs on Windows.
     *
     * @param command the command name, dot-separated identifiers like {@code java.choose}
     * @param handler the handler
     * @throws IllegalArgumentException if the name is invalid
     * @throws IllegalStateException    if the command is already registered
     */
    public void registerNative(String command, IpcHandler handler) {
        add(command, new Registration(handler, true));
    }

    /**
     * Removes a command.
     *
     * @param command the command name
     * @return {@code true} if the command was registered
     */
    public boolean unregister(String command) {
        return command != null && handlers.remove(command) != null;
    }

    /**
     * @return the names of all registered commands, sorted
     */
    public Set<String> commands() {
        return new TreeSet<>(handlers.keySet());
    }

    /**
     * @param ready {@code true} once the backend services the commands use are ready; before that every command
     *              fails with status {@code 503}
     */
    public void setReady(boolean ready) {
        this.ready = ready;
    }

    /**
     * @return {@code true} if commands are accepted
     */
    public boolean isReady() {
        return ready;
    }

    /**
     * Adds the binding {@value #BINDING} to a window. Call it again after the webview was recreated.
     *
     * @param window the window
     */
    public void install(WebviewWindow window) {
        window.bindAsync(BINDING, args -> accept(window, args));
    }

    /**
     * Executes a command directly on the calling thread, for example from a test.
     *
     * @param command the command name
     * @param payload the payload, may be {@code null}
     * @param window  the window the call belongs to, may be {@code null}
     * @return the result of the handler
     * @throws Exception if the command is unknown, the backend isn't ready or the handler failed
     */
    public Object invoke(String command, JsonNode payload, WebviewWindow window) throws Exception {
        if (!ready) {
            throw IpcException.unavailable("The backend is starting");
        }
        Registration registration = command == null ? null : handlers.get(command);
        if (registration == null) {
            throw IpcException.notFound("Unknown command");
        }
        return registration.handler().handle(new IpcRequest(command, payload, window));
    }

    /**
     * Validates and registers a command.
     *
     * @param command      the command name
     * @param registration the handler and its thread mode
     */
    private void add(String command, Registration registration) {
        if (command == null || !COMMAND.matcher(command).matches()) {
            throw new IllegalArgumentException("Invalid command name: " + command);
        }
        if (registration.handler() == null) {
            throw new IllegalArgumentException("Missing handler for " + command);
        }
        if (handlers.putIfAbsent(command, registration) != null) {
            throw new IllegalStateException("Command already registered: " + command);
        }
    }

    /**
     * Receives a call of the binding on the UI thread and starts it on another thread.
     *
     * @param window the calling window
     * @param args   the arguments as JSON array: command name and payload
     * @return the pending result as JSON
     */
    private CompletableFuture<String> accept(WebviewWindow window, String args) {
        JsonNode arguments;
        try {
            arguments = Json.mapper().readTree(args);
        } catch (JacksonException e) {
            arguments = null;
        }
        if (arguments == null || !arguments.isArray() || arguments.isEmpty()) {
            return CompletableFuture.failedFuture(new WebviewBindingException(error(400, "Invalid request")));
        }
        String command = arguments.get(0).asString("");
        JsonNode payload = arguments.get(1);
        Registration registration = handlers.get(command);
        Executor target = executor;
        if (registration != null && registration.platformThread()) {
            target = task -> Thread.ofPlatform().daemon().name("nex-ipc-" + command).start(task);
        }
        return CompletableFuture.supplyAsync(() -> answer(window, command, payload), target);
    }

    /**
     * Executes a call and counts its time for the measurements of the development mode ({@link Metrics}).
     *
     * @param window  the calling window
     * @param command the command name
     * @param payload the payload, may be {@code null}
     * @return the result as JSON
     * @throws Exception if the command is unknown, the backend isn't ready or the handler failed
     */
    private String complete(WebviewWindow window, String command, JsonNode payload) throws Exception {
        long started = System.nanoTime();
        try {
            return Json.mapper().writeValueAsString(invoke(command, payload, window));
        } finally {
            Metrics.get().command(command, System.nanoTime() - started);
        }
    }

    /**
     * Turns the result or the failure of a call into the answer for the page.
     *
     * @param window  the calling window
     * @param command the command name
     * @param payload the payload, may be {@code null}
     * @return the result as JSON
     * @throws WebviewBindingException with the error as JSON object if the command failed
     */
    private String answer(WebviewWindow window, String command, JsonNode payload) {
        try {
            return complete(window, command, payload);
        } catch (IpcException e) {
            throw new WebviewBindingException(error(e.status(), e.getMessage()));
        } catch (IllegalArgumentException e) {
            throw new WebviewBindingException(error(400, "Invalid request"));
        } catch (Throwable e) {
            LOGGER.error("IPC command {} failed: {}", command, e.getMessage(), e);
            throw new WebviewBindingException(error(500, "Internal error"));
        }
    }

    /**
     * @param status  the HTTP-like status
     * @param message the message for the page, may be {@code null}
     * @return the error as JSON object with {@code status} and {@code message}
     */
    private static String error(int status, String message) {
        ObjectNode error = Json.object();
        error.put("status", status);
        error.put("message", message == null ? "Error" : message);
        return error.toString();
    }
}

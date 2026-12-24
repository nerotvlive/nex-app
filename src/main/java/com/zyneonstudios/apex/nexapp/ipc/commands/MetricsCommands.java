package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.ipc.IpcRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.metrics.Metrics;
import tools.jackson.databind.JsonNode;

import java.util.Map;

/**
 * The commands of the measurements ({@link Metrics}), they only record while the development mode writes them:
 * {@code metrics.mark} (a startup phase of the frontend), {@code metrics.page} (a page switch),
 * {@code metrics.frontend} (a sample of the frontend) and {@code metrics.snapshot} (everything known now, for the debug
 * overlay).
 */
final class MetricsCommands {

    /** Not instantiable. */
    private MetricsCommands() {
    }

    /**
     * Registers the commands.
     *
     * @param router the router
     */
    static void register(IpcRouter router) {
        router.register("metrics.mark", MetricsCommands::mark);
        router.register("metrics.page", MetricsCommands::page);
        router.register("metrics.frontend", request -> {
            Metrics.get().frontend(request.field("values"));
            return Map.of();
        });
        router.register("metrics.snapshot", _ -> Metrics.get().snapshot());
    }

    /**
     * @param request the payload contains {@code name} and optional {@code at}, when the phase was reached in epoch
     *                milliseconds, the time of the call if omitted
     * @return an empty object
     */
    private static Object mark(IpcRequest request) {
        JsonNode at = request.field("at");
        long time = at != null && at.isNumber() ? at.asLong() : System.currentTimeMillis();
        Metrics.get().mark(request.string("name"), time);
        return Map.of();
    }

    /**
     * @param request the payload contains {@code path}, {@code ms} and {@code first}
     * @return an empty object
     */
    private static Object page(IpcRequest request) {
        JsonNode ms = request.field("ms");
        if (ms != null && ms.isNumber()) {
            Metrics.get().page(request.string("path"), ms.asDouble(), request.bool("first", false));
        }
        return Map.of();
    }
}

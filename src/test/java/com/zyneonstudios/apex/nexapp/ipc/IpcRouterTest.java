package com.zyneonstudios.apex.nexapp.ipc;

import com.zyneonstudios.apex.nexapp.utils.Json;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Checks registration, dispatching and the typed payload access of the IPC router without a window. */
class IpcRouterTest {

    /** The shared router under test. */
    private final IpcRouter router = IpcRouter.get();

    /** Removes the test commands and marks the router as not ready again. */
    @AfterEach
    void cleanUp() {
        router.unregister("test.echo");
        router.unregister("test.fail");
        router.setReady(false);
    }

    /** A registered command gets its typed payload and returns its result. */
    @Test
    void invokesRegisteredCommand() throws Exception {
        router.register("test.echo", request -> Map.of("value", request.string("value"), "count", request.integer("count", 1)));
        router.setReady(true);
        ObjectNode payload = Json.object().put("value", "hi").put("count", 3);
        assertEquals(Map.of("value", "hi", "count", 3), router.invoke("test.echo", payload, null));
    }

    /** Commands fail with 503 until the backend is ready and with 404 when they are unknown. */
    @Test
    void rejectsUnknownAndEarlyCalls() {
        router.register("test.echo", _ -> null);
        IpcException early = assertThrows(IpcException.class, () -> router.invoke("test.echo", null, null));
        assertEquals(503, early.status());
        router.setReady(true);
        IpcException unknown = assertThrows(IpcException.class, () -> router.invoke("test.missing", null, null));
        assertEquals(404, unknown.status());
    }

    /** Invalid names and duplicate registrations are refused. */
    @Test
    void validatesRegistrations() {
        assertThrows(IllegalArgumentException.class, () -> router.register("bad name", _ -> null));
        assertThrows(IllegalArgumentException.class, () -> router.register("test..echo", _ -> null));
        router.register("test.echo", _ -> null);
        assertThrows(IllegalStateException.class, () -> router.register("test.echo", _ -> null));
    }

    /** Payload fields of the wrong type fail with status 400. */
    @Test
    void rejectsInvalidPayload() {
        router.register("test.fail", request -> request.integer("count", 0));
        router.setReady(true);
        ObjectNode payload = Json.object().put("count", "three");
        IpcException error = assertThrows(IpcException.class, () -> router.invoke("test.fail", payload, null));
        assertEquals(400, error.status());
    }
}

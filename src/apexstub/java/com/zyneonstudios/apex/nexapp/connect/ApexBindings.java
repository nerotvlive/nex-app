package com.zyneonstudios.apex.nexapp.connect;

import com.zyneonstudios.apex.nexapp.utils.Json;
import com.zyneonstudios.apex.nexapp.window.WebviewWindow;

import java.util.Map;
import java.util.function.Supplier;

/**
 * The Apex Connect bindings of a window: {@code apexConnectStatus()} answers with the state of
 * {@link ApexConnectService#snapshot()}, and every change is pushed to all windows as
 * {@code window.nexApexConnectChanged(state)}. The state never contains tokens.
 */
public final class ApexBindings {

    /** Not instantiable. */
    private ApexBindings() {
    }

    /**
     * Registers the bindings in a window.
     *
     * @param window  the window
     * @param service the service, {@code null} while NEX App is not launched yet
     */
    public static void register(WebviewWindow window, Supplier<ApexConnectService> service) {
        window.bind("apexConnectStatus", (_) -> {
            ApexConnectService current = service.get();
            Map<String, Object> snapshot = current == null ? Map.of("enabled", false, "status", "disabled") : current.snapshot();
            return Json.mapper().writeValueAsString(snapshot);
        });
    }

    /**
     * Pushes every state change of the service to all windows.
     *
     * @param service the service
     */
    public static void forwardToWindows(ApexConnectService service) {
        service.addListener(snapshot -> WebviewWindow.callAll("nexApexConnectChanged", snapshot));
    }
}

package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.app.NEXApp;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;

import java.lang.management.ManagementFactory;
import java.util.Locale;
import java.util.Map;

/**
 * The commands {@code app.status} (version, update state, system, development mode and measurement step of the app) and
 * {@code app.focused} (a window got the focus, the updater checks again if its last check is old enough).
 */
public final class AppCommands {

    /** Not instantiable. */
    private AppCommands() {
    }

    /**
     * Registers the commands.
     *
     * @param router the router
     */
    static void register(IpcRouter router) {
        router.register("app.status", _ -> status());
        router.register("app.focused", _ -> {
            Main.getNEXApp().getUpdater().checkOnFocus();
            return Map.of();
        });
    }

    /**
     * @return the status of the app, the same structure the former {@code GET /api/status} returned
     */
    public static Map<String, Object> status() {
        NEXApp app = Main.getNEXApp();
        Map<String, Object> os = Map.of(
                "name", System.getProperty("os.name"),
                "version", System.getProperty("os.version"),
                "arch", System.getProperty("os.arch")
        );
        Map<String, Object> version = Map.of(
                "number", app.getVersion(),
                "build", app.getVersionBuild(),
                "latest", app.getVersionLatest(),
                "name", app.getVersionName(),
                "type", app.getVersionType(),
                "update", app.isUpdateAvailable(),
                "updateState", app.getUpdater().getState().name().toLowerCase(Locale.ROOT),
                "updateQueued", app.getUpdater().isInstallQueued(),
                "updateMethod", app.getUpdater().getUpdatePackage().method().name().toLowerCase(Locale.ROOT)
        );
        return Map.of(
                "service", "NEX App API by Zyneon Apex, a Zyneon Studios Division",
                "status", "online",
                "dev", Main.isDev(),
                "measure", Main.getMeasureStep() == null ? "" : Main.getMeasureStep(),
                "system", Map.of("os", os, "memory", Map.of("totalMb", totalMemoryMegabytes())),
                "version", version,
                "scheme", "2026.12"
        );
    }

    /**
     * @return the physical memory of the system in megabytes, 0 if the system does not tell
     */
    private static long totalMemoryMegabytes() {
        if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean bean) {
            return bean.getTotalMemorySize() / (1024L * 1024L);
        }
        return 0L;
    }
}

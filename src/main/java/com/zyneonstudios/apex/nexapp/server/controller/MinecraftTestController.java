package com.zyneonstudios.apex.nexapp.server.controller;

import com.zyneonstudios.apex.nexapp.downloads.DownloadManager;
import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.minecraft.*;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.List;

/** Temporary launcher test tool, independent of the future instance manager. */
@RestController
@RequestMapping("/api/tools/minecraft")
public class MinecraftTestController {

    /** Logger for test game output and failures. */
    private static final Logger LOGGER = Logger.get("MinecraftTest");

    /** Shared installation directory for every test target. */
    private final MinecraftLauncher launcher = new MinecraftLauncher(Main.getAppDirectory().resolve("minecraft"));

    /** Current operation, shared by all app windows. */
    private volatile Status status = new Status("IDLE", "", 0, 0);

    /** Current test game, if any. */
    private volatile Process game;

    /**
     * Test launch configuration.
     * @param minecraftVersion Minecraft version
     * @param loader mod loader
     * @param loaderVersion optional loader version
     * @param minMemory initial heap in MB
     * @param maxMemory maximum heap in MB
     * @param width window width
     * @param height window height
     * @param server optional server address
     * @param jvmArguments additional JVM arguments
     * @param gameArguments additional game arguments
     */
    public record Request(String minecraftVersion, ModLoader loader, String loaderVersion, int minMemory,
                          int maxMemory, int width, int height, String server,
                          List<String> jvmArguments, List<String> gameArguments) {}

    /**
     * Current test operation.
     * @param state operation state
     * @param step progress description
     * @param done completed units
     * @param total total units
     */
    public record Status(String state, String step, long done, long total) {}

    /**
     * @param loader the selected mod loader
     * @return compatible Minecraft versions
     * @throws IOException if version metadata cannot be loaded
     */
    @GetMapping("/versions")
    public List<GameVersion> versions(@RequestParam(defaultValue = "VANILLA") ModLoader loader) throws IOException {
        return launcher.compatibleVersions(loader);
    }

    /**
     * @param loader the mod loader
     * @param minecraftVersion the Minecraft version
     * @return available loader versions
     * @throws IOException if listing fails
     */
    @GetMapping("/loaders")
    public List<String> loaders(@RequestParam ModLoader loader, @RequestParam String minecraftVersion) throws IOException {
        validateVersion(minecraftVersion);
        return launcher.loaderVersions(loader, minecraftVersion);
    }

    /** @return the operation status */
    @GetMapping("/status")
    public Status status() {
        return status;
    }

    /** @param request the target and options
     * @return the initial installation status
     */
    @PostMapping("/install")
    public Status install(@RequestBody Request request) {
        return start(request, false);
    }

    /** @param request the target and options
     * @return the initial launch status
     */
    @PostMapping("/launch")
    public Status launch(@RequestBody Request request) {
        return start(request, true);
    }

    /** Starts one background operation at a time. */
    private synchronized Status start(Request request, boolean launch) {
        if ("WORKING".equals(status.state()) || "RUNNING".equals(status.state())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A test operation is already running");
        }
        validateVersion(request.minecraftVersion());
        if (request.loaderVersion() != null && !request.loaderVersion().isBlank()) validateVersion(request.loaderVersion());
        if (request.minMemory() < 0 || request.maxMemory() < 0 ||
                request.maxMemory() > 0 && request.minMemory() > request.maxMemory() ||
                request.width() < 0 || request.height() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid launch settings");
        }
        status = new Status("WORKING", "", 0, 0);
        var job = DownloadManager.INSTANCE.enqueue("minecraft", request.minecraftVersion());
        Thread.ofVirtual().name("minecraft-test").start(() -> run(request, launch, job));
        return status;
    }

    /** Installs the selected version and optionally starts an authenticated game. */
    private void run(Request request, boolean launch, DownloadManager.Job job) {
        try {
            InstallListener progress = new InstallListener() {
                /** Updates the current installation step. */
                @Override
                public synchronized void onStep(String step) {
                    job.progress(0, 0);
                    status = new Status("WORKING", step, 0, 0);
                }

                /** Updates the current step's progress. */
                @Override
                public synchronized void onProgress(long done, long total) {
                    long completed = Math.max(status.done(), done);
                    job.progress(completed, total);
                    status = new Status("WORKING", status.step(), completed, total);
                }
            };
            String id = job.execute(() -> launcher.install(
                    new GameTarget(request.minecraftVersion(), request.loader(), request.loaderVersion()), progress));
            if (!launch) {
                status = new Status("INSTALLED", id, 0, 0);
                return;
            }
            status = new Status("WORKING", "Signing in", 0, 0);
            var accounts = Main.getNEXApp().getAccountManager();
            MinecraftSession session = accounts == null ? null : accounts.getSessionOrReauthenticate();
            if (session == null) {
                status = new Status("AUTH_REQUIRED", "", 0, 0);
                return;
            }
            status = new Status("WORKING", "Starting Minecraft", 0, 0);
            LaunchOptions options = LaunchOptions.builder(session, Main.getAppDirectory().resolve("minecraft-test").resolve(id))
                    .memory(request.minMemory(), request.maxMemory())
                    .resolution(request.width(), request.height())
                    .server(request.server())
                    .jvmArguments(request.jvmArguments() == null ? List.of() : request.jvmArguments())
                    .gameArguments(request.gameArguments() == null ? List.of() : request.gameArguments())
                    .launcher("NEX App", Main.getNEXApp().getVersion())
                    .output(line -> LOGGER.info(line.replace(session.accessToken(), "***")))
                    .build();
            game = launcher.launch(id, options);
            status = new Status("RUNNING", id, 0, 0);
            int exitCode = game.waitFor();
            status = new Status(exitCode == 0 ? "EXITED" : "FAILED", Integer.toString(exitCode), 0, 0);
        } catch (DownloadManager.Cancelled e) {
            status = new Status("CANCELLED", "", 0, 0);
        } catch (Exception e) {
            LOGGER.warn("Minecraft test failed: " + e.getClass().getSimpleName());
            status = new Status("FAILED", e.getClass().getSimpleName(), 0, 0);
        }
    }

    /** Rejects unsafe or empty version identifiers. */
    private static void validateVersion(String version) {
        if (version == null || version.endsWith(".") || version.endsWith(" ") || !version.matches("[A-Za-z0-9][A-Za-z0-9._+~ -]{0,127}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid version identifier");
        }
    }
}

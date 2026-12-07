package com.zyneonstudios.apex.nexapp.server.controller;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.data.JsonStorage;
import com.zyneonstudios.apex.nexapp.downloads.DownloadManager;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.minecraft.InstallListener;
import com.zyneonstudios.apex.nexapp.minecraft.JavaRuntimes;
import com.zyneonstudios.apex.nexapp.minecraft.JavaRuntimes.Slot;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import com.zyneonstudios.apex.nexapp.window.NativeFileDialog;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Manages shared Java installations and user-selected executables for the desktop launcher. */
@RestController
@RequestMapping("/api/java")
public class JavaRuntimeController {
    /** Reports installer failures separately from user cancellations. */
    private static final Logger LOGGER = Logger.get("Java");
    /** Installer also used by the Minecraft launcher. */
    private final JavaRuntimes runtimes = Main.getNEXApp().getMinecraftLauncher().runtimes();
    /** Persisted executable preferences. */
    private final JsonStorage settings = Main.getNEXApp().getSettings();
    /** Manual installations currently queued, running or failed. Guarded by this controller. */
    private final Map<Slot, DownloadManager.Job> operations = new HashMap<>();

    /** Manual download status. */
    public enum State {
        /** No pending operation. */ IDLE,
        /** Queued or downloading. */ INSTALLING,
        /** Last download failed. */ FAILED
    }

    /** Settings row for a major version and architecture.
     * @param major Java feature version
     * @param arch target architecture
     * @param x64 whether to request emulated x64
     * @param managedPath managed executable, if installed
     * @param customPath saved custom executable, if selected
     * @param customValid whether the saved executable is currently usable
     * @param inUse whether a game or installer is using the managed runtime
     * @param state manual download status
     */
    public record RuntimeInfo(int major, String arch, boolean x64, String managedPath, String customPath,
                              boolean customValid, boolean inUse, State state) {}

    /** Lists current choices and installations across all app windows. */
    @GetMapping
    public synchronized List<RuntimeInfo> list() throws IOException {
        var result = new ArrayList<RuntimeInfo>();
        for (Slot slot : JavaRuntimes.SUPPORTED) {
            Path managed = runtimes.managed(slot);
            result.add(new RuntimeInfo(slot.major(), slot.arch(), slot.x64(), managed == null ? null : managed.toString(),
                    runtimes.configured(slot), runtimes.custom(slot) != null, runtimes.inUse(slot), state(slot)));
        }
        return result;
    }

    /** Queues one managed install or replacement, even when a custom executable is selected. */
    @PostMapping("/{major}/install")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public synchronized void install(@PathVariable int major, @RequestParam(defaultValue = "false") boolean x64,
                                    @RequestParam(defaultValue = "false") boolean replace) {
        Slot slot = slot(major, x64);
        if (state(slot) == State.FAILED && DownloadManager.INSTANCE.change(operations.get(slot).saved().id(),
                DownloadManager.Action.RETRY, null)) return;
        checkIdle(slot);
        start(slot, DownloadManager.INSTANCE.enqueue("java", label(slot), replace));
    }

    /** Reattaches a persisted install to a runtime supported on this machine. */
    synchronized boolean restore(DownloadManager.Job job) {
        for (Slot slot : JavaRuntimes.SUPPORTED) {
            if (label(slot).equals(job.saved().version()) && !operations.containsKey(slot)) {
                start(slot, job);
                return true;
            }
        }
        return false;
    }

    /** Identifies a managed Java version and architecture. */
    private static String label(Slot slot) { return slot.major() + " (" + slot.arch() + ")"; }

    /** Returns the same failure state displayed on the download card. */
    private State state(Slot slot) {
        var job = operations.get(slot);
        if (job == null) return State.IDLE;
        return job.failed() ? State.FAILED : State.INSTALLING;
    }

    /** Starts the worker for both new and restored requests. */
    private void start(Slot slot, DownloadManager.Job job) {
        operations.put(slot, job);
        Thread.ofVirtual().name("java-install-" + slot.major()).start(() -> {
            try {
                job.execute(() -> runtimes.download(slot, job.saved().replace(), new InstallListener() {
                    /** Reports the expected archive size to the download card. */
                    @Override
                    public void onProgress(long done, long total) { job.progress(done, total); }
                }));
            } catch (DownloadManager.Cancelled ignored) {
            } catch (Exception e) {
                LOGGER.warn("Could not install Java " + slot.major() + ": " + e.getMessage());
            } finally {
                synchronized (this) { operations.remove(slot, job); }
            }
        });
    }

    /** Deletes the managed copy and keeps any separately configured executable. */
    @PostMapping("/{major}/remove")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public synchronized void remove(@PathVariable int major, @RequestParam(defaultValue = "false") boolean x64) throws IOException {
        Slot slot = slot(major, x64);
        synchronized (DownloadManager.INSTANCE) {
            var job = operations.get(slot);
            if (job != null && job.failed() && DownloadManager.INSTANCE.change(job.saved().id(), DownloadManager.Action.CANCEL, null))
                operations.remove(slot, job);
        }
        checkIdle(slot);
        runtimes.remove(slot);
        operations.remove(slot);
    }

    /** Opens the native file chooser and saves only the executable selected there. */
    @PostMapping("/{major}/choose")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void choose(@PathVariable int major, @RequestParam(defaultValue = "false") boolean x64) {
        Slot slot = slot(major, x64);
        var options = new NativeFileDialog.Options("Java " + major + " (" + slot.arch() + ")", "Java",
                OperatingSystem.isWindows() ? List.of("exe") : List.of(), null, null);
        var window = Main.getNEXApp().getWindow().getWebview();
        var owner = window == null ? MemorySegment.NULL : window.nativeWindowPointer();
        var dialog = NativeFileDialog.open(options, owner);
        if (!dialog.available()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "File dialog unavailable");
        if (dialog.cancelled()) return;
        Path java;
        try {
            java = JavaRuntimes.validate(slot, dialog.path());
        } catch (IOException | IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "Incompatible Java executable");
        }
        if (!settings.set(slot.setting(), java.toString()))
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not save Java preference");
    }

    /**
     * Opens the folder containing the selected Java executable in the system file manager.
     * @param major Java feature version
     * @param x64 whether to use the emulated x64 build
     * @param custom whether to show the custom executable instead of the managed copy
     * @throws IOException if the runtime cannot be located or the file manager cannot be started
     */
    @PostMapping("/{major}/folder")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void openFolder(@PathVariable int major, @RequestParam(defaultValue = "false") boolean x64,
                           @RequestParam(defaultValue = "false") boolean custom) throws IOException {
        Slot slot = slot(major, x64);
        Path executable = custom ? runtimes.custom(slot) : runtimes.managed(slot);
        if (executable == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Java runtime unavailable");
        OperatingSystem.openDirectory(executable.getParent());
    }

    /** Clears a preference so the launcher resolves the managed installation on its next use. */
    @PostMapping("/{major}/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset(@PathVariable int major, @RequestParam(defaultValue = "false") boolean x64) {
        if (!settings.delete(slot(major, x64).setting()))
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not reset Java preference");
    }

    /** Maps only supported version and architecture combinations to managed directories. */
    private static Slot slot(int major, boolean x64) {
        Slot slot = new Slot(major, x64);
        if (!JavaRuntimes.SUPPORTED.contains(slot)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported runtime");
        return slot;
    }

    /** Prevents competing manual changes to a queued or running installation. */
    private void checkIdle(Slot slot) {
        if (runtimes.inUse(slot)) throw new ResponseStatusException(HttpStatus.CONFLICT, "Java runtime in use");
        if (operations.containsKey(slot)) throw new ResponseStatusException(HttpStatus.CONFLICT, "Installation pending");
    }
}

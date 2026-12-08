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
import io.avaje.webview.Webview;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * REST access to the Java runtimes of the launcher: installs and removes the managed Azul runtimes (through the
 * download queue) and lets the user choose an own Java executable per version and architecture.
 */
@RestController
@RequestMapping("/api/java")
public class JavaRuntimeController {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Java");

    /** The runtimes, the same instance the Minecraft launcher uses. */
    private final JavaRuntimes runtimes = Main.getNEXApp().getMinecraftLauncher().runtimes();

    /** The settings of the app, they hold the chosen executables. */
    private final JsonStorage settings = Main.getNEXApp().getSettings();

    /** The installations that are queued, running or failed, guarded by this controller. */
    private final Map<Slot, DownloadManager.Job> operations = new HashMap<>();

    /** The state of the managed installation of a runtime. */
    public enum State {

        /** Nothing is going on. */
        IDLE,

        /** Queued or downloading. */
        INSTALLING,

        /** The last installation failed. */
        FAILED
    }

    /**
     * One runtime as the Java settings show it.
     *
     * @param major       the Java version
     * @param arch        the architecture
     * @param x64         {@code true} for the x64 runtime on an ARM computer
     * @param managedPath the managed {@code java} executable, {@code null} if it is not installed
     * @param customPath  the chosen executable, {@code null} if none is chosen
     * @param customValid {@code true} if the chosen executable still works
     * @param inUse       {@code true} while a running game uses the runtime
     * @param state       the state of the managed installation
     */
    public record RuntimeInfo(int major, String arch, boolean x64, String managedPath, String customPath,
                              boolean customValid, boolean inUse, State state) {
    }

    /**
     * @return all supported runtimes of this computer
     * @throws IOException if a runtime directory can't be read
     */
    @GetMapping
    public synchronized List<RuntimeInfo> list() throws IOException {
        List<RuntimeInfo> result = new ArrayList<>();
        for (Slot slot : JavaRuntimes.SUPPORTED) {
            Path managed = runtimes.managed(slot);
            String managedPath = managed == null ? null : managed.toString();
            boolean customValid = runtimes.custom(slot) != null;
            result.add(new RuntimeInfo(slot.major(), slot.arch(), slot.x64(), managedPath, runtimes.configured(slot),
                    customValid, runtimes.inUse(slot), state(slot)));
        }
        return result;
    }

    /**
     * Queues the installation of a managed runtime. A failed installation is retried instead.
     *
     * @param major   the Java version
     * @param x64     {@code true} for the x64 runtime on an ARM computer
     * @param replace {@code true} to replace an installed runtime
     */
    @PostMapping("/{major}/install")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public synchronized void install(@PathVariable int major, @RequestParam(defaultValue = "false") boolean x64,
                                     @RequestParam(defaultValue = "false") boolean replace) {
        Slot slot = slot(major, x64);
        if (state(slot) == State.FAILED) {
            DownloadManager.Job failed = operations.get(slot);
            if (DownloadManager.INSTANCE.change(failed.saved().id(), DownloadManager.Action.RETRY, null)) {
                return;
            }
        }
        checkIdle(slot);
        start(slot, DownloadManager.INSTANCE.enqueue("java", label(slot), replace));
    }

    /**
     * Continues an installation that was saved in the download journal.
     *
     * @param job the restored group
     * @return {@code false} if the group belongs to no supported runtime of this computer
     */
    synchronized boolean restore(DownloadManager.Job job) {
        for (Slot slot : JavaRuntimes.SUPPORTED) {
            if (label(slot).equals(job.saved().version()) && !operations.containsKey(slot)) {
                start(slot, job);
                return true;
            }
        }
        return false;
    }

    /**
     * @param slot a runtime
     * @return the version shown on the download card, for example {@code 21 (x64)}
     */
    private static String label(Slot slot) {
        return slot.major() + " (" + slot.arch() + ")";
    }

    /**
     * @param slot a runtime
     * @return the state of its managed installation
     */
    private State state(Slot slot) {
        DownloadManager.Job job = operations.get(slot);
        if (job == null) {
            return State.IDLE;
        }
        if (job.failed()) {
            return State.FAILED;
        }
        return State.INSTALLING;
    }

    /**
     * Starts the installation of a new or restored group in the background.
     *
     * @param slot the runtime
     * @param job  the group
     */
    private void start(Slot slot, DownloadManager.Job job) {
        operations.put(slot, job);
        InstallListener listener = new InstallListener() {

            /**
             * Forwards the progress to the download card.
             *
             * @param done  the downloaded bytes
             * @param total the size of the archive
             */
            @Override
            public void onProgress(long done, long total) {
                job.progress(done, total);
            }
        };

        Thread.ofVirtual().name("java-install-" + slot.major()).start(() -> {
            try {
                job.execute(() -> runtimes.download(slot, job.saved().replace(), listener));
            } catch (DownloadManager.Cancelled ignored) {
                LOGGER.debug("Java " + slot.major() + " installation cancelled");
            } catch (Exception e) {
                LOGGER.warn("Could not install Java " + slot.major() + ": " + e.getMessage());
            } finally {
                synchronized (this) {
                    operations.remove(slot, job);
                }
            }
        });
    }

    /**
     * Removes the managed runtime. A chosen executable stays. A failed installation of it is cancelled first.
     *
     * @param major the Java version
     * @param x64   {@code true} for the x64 runtime on an ARM computer
     * @throws IOException if the runtime can't be deleted
     */
    @PostMapping("/{major}/remove")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public synchronized void remove(@PathVariable int major, @RequestParam(defaultValue = "false") boolean x64) throws IOException {
        Slot slot = slot(major, x64);
        DownloadManager.Job job = operations.get(slot);
        if (job != null && job.failed()) {
            if (DownloadManager.INSTANCE.change(job.saved().id(), DownloadManager.Action.CANCEL, null)) {
                operations.remove(slot, job);
            }
        }
        checkIdle(slot);
        runtimes.remove(slot);
        operations.remove(slot);
    }

    /**
     * Lets the user choose an own Java executable in the native file dialog and saves it if it fits the runtime.
     *
     * @param major the Java version
     * @param x64   {@code true} for the x64 runtime on an ARM computer
     */
    @PostMapping("/{major}/choose")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void choose(@PathVariable int major, @RequestParam(defaultValue = "false") boolean x64) {
        Slot slot = slot(major, x64);
        List<String> extensions = OperatingSystem.isWindows() ? List.of("exe") : List.of();
        NativeFileDialog.Options options = new NativeFileDialog.Options("Java " + major + " (" + slot.arch() + ")",
                "Java", extensions, null, null);
        Webview window = Main.getNEXApp().getWindow().getWebview();
        MemorySegment owner = window == null ? MemorySegment.NULL : window.nativeWindowPointer();

        NativeFileDialog.Result dialog = NativeFileDialog.open(options, owner);
        if (!dialog.available()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "File dialog unavailable");
        }
        if (dialog.cancelled()) {
            return;
        }

        Path java;
        try {
            java = JavaRuntimes.validate(slot, dialog.path());
        } catch (IOException | IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "Incompatible Java executable");
        }
        if (!settings.set(slot.setting(), java.toString())) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not save Java preference");
        }
    }

    /**
     * Opens the folder of a runtime in the file manager.
     *
     * @param major  the Java version
     * @param x64    {@code true} for the x64 runtime on an ARM computer
     * @param custom {@code true} for the chosen executable, {@code false} for the managed runtime
     * @throws IOException if the file manager can't be started
     */
    @PostMapping("/{major}/folder")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void openFolder(@PathVariable int major, @RequestParam(defaultValue = "false") boolean x64,
                           @RequestParam(defaultValue = "false") boolean custom) throws IOException {
        Slot slot = slot(major, x64);
        Path executable = custom ? runtimes.custom(slot) : runtimes.managed(slot);
        if (executable == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Java runtime unavailable");
        }
        OperatingSystem.openDirectory(executable.getParent());
    }

    /**
     * Forgets the chosen executable, the managed runtime is used again.
     *
     * @param major the Java version
     * @param x64   {@code true} for the x64 runtime on an ARM computer
     */
    @PostMapping("/{major}/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset(@PathVariable int major, @RequestParam(defaultValue = "false") boolean x64) {
        if (!settings.delete(slot(major, x64).setting())) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not reset Java preference");
        }
    }

    /**
     * @param major the Java version
     * @param x64   {@code true} for the x64 runtime on an ARM computer
     * @return the runtime
     * @throws ResponseStatusException 400 if this computer doesn't support the runtime
     */
    private static Slot slot(int major, boolean x64) {
        Slot slot = new Slot(major, x64);
        if (!JavaRuntimes.SUPPORTED.contains(slot)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported runtime");
        }
        return slot;
    }

    /**
     * @param slot a runtime
     * @throws ResponseStatusException 409 if a game uses the runtime or an installation is pending
     */
    private void checkIdle(Slot slot) {
        if (runtimes.inUse(slot)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Java runtime in use");
        }
        if (operations.containsKey(slot)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Installation pending");
        }
    }
}

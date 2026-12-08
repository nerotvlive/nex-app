package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.data.JsonStorage;
import com.zyneonstudios.apex.nexapp.downloads.DownloadManager;
import com.zyneonstudios.apex.nexapp.ipc.IpcException;
import com.zyneonstudios.apex.nexapp.ipc.IpcRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.minecraft.InstallListener;
import com.zyneonstudios.apex.nexapp.minecraft.JavaRuntimes;
import com.zyneonstudios.apex.nexapp.minecraft.JavaRuntimes.Slot;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import com.zyneonstudios.apex.nexapp.window.NativeFileDialog;
import io.avaje.webview.Webview;

import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The Java runtime commands of the settings: {@code java.list}, {@code java.install}, {@code java.remove},
 * {@code java.choose}, {@code java.folder} and {@code java.reset}. Every command except {@code java.list} takes
 * {@code major} and {@code x64} in the payload. Installs run in the {@link DownloadManager}.
 */
public final class JavaRuntimeCommands {

    /** The logger of the Java runtimes. */
    private static final Logger LOGGER = Logger.get("Java");

    /** The managed and custom runtimes. */
    private final JavaRuntimes runtimes = Main.getNEXApp().getMinecraftLauncher().runtimes();

    /** The settings with the custom runtime paths. */
    private final JsonStorage settings = Main.getNEXApp().getSettings();

    /** The running or failed installs by runtime. */
    private final Map<Slot, DownloadManager.Job> operations = new HashMap<>();

    /** The state of a runtime install. */
    public enum State {

        /** No install is pending. */
        IDLE,

        /** An install is queued or running. */
        INSTALLING,

        /** The last install failed and can be retried. */
        FAILED
    }

    /**
     * A runtime as the settings show it.
     *
     * @param major       the Java major version
     * @param arch        the architecture label
     * @param x64         {@code true} for the x64 runtime on ARM systems
     * @param managedPath the executable of the managed runtime, {@code null} if it isn't installed
     * @param customPath  the configured custom executable, {@code null} without one
     * @param customValid {@code true} if the custom executable is usable
     * @param inUse       {@code true} while a game uses the runtime
     * @param state       the install state
     */
    public record RuntimeInfo(int major, String arch, boolean x64, String managedPath, String customPath,
                              boolean customValid, boolean inUse, State state) {
    }

    /**
     * Registers the commands.
     *
     * @param router the router
     */
    void register(IpcRouter router) {
        router.register("java.list", _ -> list());
        router.register("java.install", this::install);
        router.register("java.remove", this::remove);
        router.registerNative("java.choose", this::choose);
        router.register("java.folder", this::openFolder);
        router.register("java.reset", this::reset);
    }

    /**
     * @return every supported runtime
     * @throws IOException if a runtime folder couldn't be read
     */
    private synchronized List<RuntimeInfo> list() throws IOException {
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
     * Queues the install of a runtime or retries a failed one.
     *
     * @param request the payload may contain {@code replace} to reinstall an existing runtime
     * @return {@code null}
     */
    private synchronized Object install(IpcRequest request) {
        Slot slot = slot(request);
        if (state(slot) == State.FAILED) {
            DownloadManager.Job failed = operations.get(slot);
            if (DownloadManager.INSTANCE.change(failed.saved().id(), DownloadManager.Action.RETRY, null)) {
                return null;
            }
        }
        checkIdle(slot);
        start(slot, DownloadManager.INSTANCE.enqueue("java", label(slot), request.bool("replace", false)));
        return null;
    }

    /**
     * Continues a saved install after a restart.
     *
     * @param job the saved download job
     * @return {@code true} if the job belongs to a supported runtime without a running install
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
     * @param slot the runtime
     * @return the label of the download job, for example {@code 21 (x64)}
     */
    private static String label(Slot slot) {
        return slot.major() + " (" + slot.arch() + ")";
    }

    /**
     * @param slot the runtime
     * @return the install state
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
     * Runs an install job on a virtual thread.
     *
     * @param slot the runtime
     * @param job  the download job
     */
    private void start(Slot slot, DownloadManager.Job job) {
        operations.put(slot, job);
        InstallListener listener = new InstallListener() {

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
     * Removes a managed runtime, a failed install is cancelled first.
     *
     * @param request the request
     * @return {@code null}
     * @throws IOException if the runtime couldn't be deleted
     */
    private synchronized Object remove(IpcRequest request) throws IOException {
        Slot slot = slot(request);
        DownloadManager.Job job = operations.get(slot);
        if (job != null && job.failed()) {
            if (DownloadManager.INSTANCE.change(job.saved().id(), DownloadManager.Action.CANCEL, null)) {
                operations.remove(slot, job);
            }
        }
        checkIdle(slot);
        runtimes.remove(slot);
        operations.remove(slot);
        return null;
    }

    /**
     * Lets the user choose a custom Java executable with the native file dialog and saves it.
     *
     * @param request the request
     * @return {@code null}, also if the dialog was cancelled
     * @throws IpcException with status {@code 422} if the executable isn't compatible
     */
    private Object choose(IpcRequest request) {
        Slot slot = slot(request);
        List<String> extensions = OperatingSystem.isWindows() ? List.of("exe") : List.of();
        NativeFileDialog.Options options = new NativeFileDialog.Options("Java " + slot.major() + " (" + slot.arch() + ")",
                "Java", extensions, null, null);
        Webview window = Main.getNEXApp().getWindow().getWebview();
        MemorySegment owner = window == null ? MemorySegment.NULL : window.nativeWindowPointer();

        NativeFileDialog.Result dialog = NativeFileDialog.open(options, owner);
        if (!dialog.available()) {
            throw IpcException.unavailable("File dialog unavailable");
        }
        if (dialog.cancelled()) {
            return null;
        }

        Path java;
        try {
            java = JavaRuntimes.validate(slot, dialog.path());
        } catch (IOException | IllegalArgumentException e) {
            throw IpcException.unprocessable("Incompatible Java executable");
        }
        if (!settings.set(slot.setting(), java.toString())) {
            throw IpcException.internal("Could not save Java preference");
        }
        return null;
    }

    /**
     * Opens the folder of a runtime in the file manager.
     *
     * @param request the payload may contain {@code custom} to open the custom runtime instead of the managed one
     * @return {@code null}
     * @throws IOException if the folder couldn't be opened
     */
    private Object openFolder(IpcRequest request) throws IOException {
        Slot slot = slot(request);
        Path executable;
        if (request.bool("custom", false)) {
            executable = runtimes.custom(slot);
        } else {
            executable = runtimes.managed(slot);
        }
        if (executable == null) {
            throw IpcException.notFound("Java runtime unavailable");
        }
        OperatingSystem.openDirectory(executable.getParent());
        return null;
    }

    /**
     * Removes the custom executable of a runtime from the settings.
     *
     * @param request the request
     * @return {@code null}
     */
    private Object reset(IpcRequest request) {
        if (!settings.delete(slot(request).setting())) {
            throw IpcException.internal("Could not reset Java preference");
        }
        return null;
    }

    /**
     * @param request the payload contains {@code major} and may contain {@code x64}
     * @return the runtime
     * @throws IpcException with status {@code 400} if the runtime isn't supported
     */
    private static Slot slot(IpcRequest request) {
        Slot slot = new Slot(request.requireInteger("major"), request.bool("x64", false));
        if (!JavaRuntimes.SUPPORTED.contains(slot)) {
            throw IpcException.badRequest("Unsupported runtime");
        }
        return slot;
    }

    /**
     * @param slot the runtime
     * @throws IpcException with status {@code 409} if a game uses the runtime or an install is pending
     */
    private void checkIdle(Slot slot) {
        if (runtimes.inUse(slot)) {
            throw IpcException.conflict("Java runtime in use");
        }
        if (operations.containsKey(slot)) {
            throw IpcException.conflict("Installation pending");
        }
    }
}

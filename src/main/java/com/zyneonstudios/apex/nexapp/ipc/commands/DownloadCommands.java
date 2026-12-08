package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.data.JsonStorage;
import com.zyneonstudios.apex.nexapp.downloads.DownloadManager;
import com.zyneonstudios.apex.nexapp.downloads.DownloadManager.Action;
import com.zyneonstudios.apex.nexapp.downloads.DownloadManager.Preferences;
import com.zyneonstudios.apex.nexapp.downloads.DownloadManager.Unit;
import com.zyneonstudios.apex.nexapp.ipc.IpcException;
import com.zyneonstudios.apex.nexapp.ipc.IpcRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;

import java.util.UUID;

/**
 * The download manager commands {@code downloads.snapshot}, {@code downloads.control} and {@code downloads.settings}.
 * Creating it restores the saved queue of the last session.
 */
public final class DownloadCommands {

    /** The settings key of the download preferences. */
    private static final String SETTINGS = "settings.downloads";

    /** The highest bandwidth limit in bytes per second. */
    private static final long MAX_LIMIT = 1_000_000_000_000L;

    /** The download manager of the app. */
    private final DownloadManager manager = DownloadManager.INSTANCE;

    /** The settings of the app. */
    private final JsonStorage storage = Main.getNEXApp().getSettings();

    /**
     * A change of the queue.
     *
     * @param id     the download card
     * @param action the action
     * @param before the card a moved card goes in front of, {@code null} for the end of the queue
     */
    public record Change(UUID id, Action action, UUID before) {
    }

    /**
     * Applies the saved preferences and hands the saved jobs back to their owners. Jobs nobody restores are cancelled
     * and their partial files deleted.
     *
     * @param javaRuntimes the Java runtime commands, which continue saved Java installs
     */
    DownloadCommands(JavaRuntimeCommands javaRuntimes) {
        manager.configure(loadPreferences());
        for (DownloadManager.Job job : manager.openForApp(Main.getAppDirectory())) {
            DownloadManager.Saved saved = job.saved();
            boolean restored = switch (saved.kind()) {
                case "java" -> javaRuntimes.restore(job);
                case "update" -> Main.getNEXApp().getUpdater().restore(job);
                default -> false;
            };
            if (!restored) {
                manager.change(saved.id(), Action.CANCEL, null);
                job.discardPartial();
            }
        }
    }

    /**
     * Registers the commands.
     *
     * @param router the router
     */
    void register(IpcRouter router) {
        router.register("downloads.snapshot", _ -> manager.snapshot());
        router.register("downloads.control", this::control);
        router.register("downloads.settings", this::settings);
    }

    /**
     * @return the saved preferences, no limit if none are saved
     */
    private Preferences loadPreferences() {
        long bytes = 0;
        Object limit = storage.get(SETTINGS + ".limitBytesPerSecond");
        if (limit instanceof Number number) {
            bytes = Math.clamp(number.longValue(), 0, MAX_LIMIT);
        }
        Unit unit = Unit.MB;
        if ("Mbit".equals(storage.getString(SETTINGS + ".unit"))) {
            unit = Unit.Mbit;
        }
        return new Preferences(unit, bytes);
    }

    /**
     * Applies a queue operation to a card.
     *
     * @param request the payload is a {@link Change}
     * @return {@code null}
     * @throws IpcException with status {@code 409} if the queue changed in the meantime
     */
    private Object control(IpcRequest request) {
        Change change = request.payload(Change.class);
        if (change.id() == null || change.action() == null) {
            throw IpcException.badRequest("Missing id or action");
        }
        if (!manager.change(change.id(), change.action(), change.before())) {
            throw IpcException.conflict("Download queue changed");
        }
        return null;
    }

    /**
     * Saves and applies the unit and the bandwidth limit.
     *
     * @param request the payload is a {@link Preferences}
     * @return {@code null}
     */
    private synchronized Object settings(IpcRequest request) {
        Preferences preferences = request.payload(Preferences.class);
        if (!storage.set(SETTINGS, preferences)) {
            throw IpcException.internal("Could not save download settings");
        }
        manager.configure(preferences);
        return null;
    }
}

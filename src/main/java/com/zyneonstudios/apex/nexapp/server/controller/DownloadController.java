package com.zyneonstudios.apex.nexapp.server.controller;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.data.JsonStorage;
import com.zyneonstudios.apex.nexapp.downloads.DownloadManager;
import com.zyneonstudios.apex.nexapp.downloads.DownloadManager.Action;
import com.zyneonstudios.apex.nexapp.downloads.DownloadManager.Preferences;
import com.zyneonstudios.apex.nexapp.downloads.DownloadManager.Unit;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/**
 * REST access to the {@link DownloadManager}: the state of the queue, the actions on its groups and the download
 * settings. On start it loads the settings and restarts the groups that were saved in the journal.
 */
@RestController
@RequestMapping("/api/downloads")
public class DownloadController {

    /** The settings path of the download settings. */
    private static final String SETTINGS = "settings.downloads";

    /** The highest bandwidth limit that is accepted from the settings file. */
    private static final long MAX_LIMIT = 1_000_000_000_000L;

    /** The download queue. */
    private final DownloadManager manager = DownloadManager.INSTANCE;

    /** The settings of the app. */
    private final JsonStorage storage = Main.getNEXApp().getSettings();

    /**
     * Loads the settings and restarts the saved groups. Groups of an unknown kind are cancelled.
     *
     * @param javaRuntimes restarts Java installations
     */
    public DownloadController(JavaRuntimeController javaRuntimes) {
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
     * @return the stored download settings, broken values fall back to no limit and MB/s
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
     * @return the state of the queue
     */
    @GetMapping
    public DownloadManager.Snapshot snapshot() {
        return manager.snapshot();
    }

    /**
     * An action on a group.
     *
     * @param action the action
     * @param before for {@link Action#MOVE}: the group to move in front of, {@code null} for the end
     */
    public record Change(Action action, UUID before) {
    }

    /**
     * Applies an action to a group.
     *
     * @param id     the group
     * @param change the action
     */
    @PostMapping("/{id}/control")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void control(@PathVariable UUID id, @RequestBody Change change) {
        if (!manager.change(id, change.action(), change.before())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Download queue changed");
        }
    }

    /**
     * Saves new download settings and applies them right away.
     *
     * @param preferences the new settings
     */
    @PostMapping("/settings")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public synchronized void settings(@RequestBody Preferences preferences) {
        if (!storage.set(SETTINGS, preferences)) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not save download settings");
        }
        manager.configure(preferences);
    }
}

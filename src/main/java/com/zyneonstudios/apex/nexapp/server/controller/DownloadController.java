package com.zyneonstudios.apex.nexapp.server.controller;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.data.JsonStorage;
import com.zyneonstudios.apex.nexapp.downloads.DownloadManager;
import com.zyneonstudios.apex.nexapp.downloads.DownloadManager.Action;
import com.zyneonstudios.apex.nexapp.downloads.DownloadManager.Preferences;
import com.zyneonstudios.apex.nexapp.downloads.DownloadManager.Unit;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/** Controls existing application downloads and their bandwidth preferences. */
@RestController
@RequestMapping("/api/downloads")
public class DownloadController {
    /** Application session queue. */
    private final DownloadManager manager = DownloadManager.INSTANCE;
    /** Application settings containing the saved unit and bandwidth limit. */
    private final JsonStorage storage = Main.getNEXApp().getSettings();

    /** Loads persisted preferences when the local API starts. */
    public DownloadController(JavaRuntimeController javaRuntimes) {
        Object limit = storage.get("settings.downloads.limitBytesPerSecond");
        long bytes = limit instanceof Number n ? Math.clamp(n.longValue(), 0, 1_000_000_000_000L) : 0;
        Unit unit = "Mbit".equals(storage.getString("settings.downloads.unit")) ? Unit.Mbit : Unit.MB;
        manager.configure(new Preferences(unit, bytes));
        for (var job : manager.openForApp(Main.getAppDirectory())) {
            var intent = job.saved();
            boolean supported = switch (intent.kind()) {
                case "java" -> javaRuntimes.restore(job);
                case "update" -> Main.getNEXApp().getUpdater().restore(job);
                default -> false;
            };
            if (!supported) {
                manager.change(intent.id(), Action.CANCEL, null);
                job.discardPartial();
            }
        }
    }

    /** {@return pending groups, completed downloads and measured transfer rates} */
    @GetMapping
    public DownloadManager.Snapshot snapshot() {
        return manager.snapshot();
    }

    /** A queue operation addressed by stable group identifiers.
     * @param action requested operation
     * @param before optional insertion target for MOVE
     */
    public record Change(Action action, UUID before) {}

    /** Applies a control to a live group. */
    @PostMapping("/{id}/control")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void control(@PathVariable UUID id, @RequestBody Change change) {
        if (!manager.change(id, change.action(), change.before()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Download queue changed");
    }

    /** Persists a unit and a canonical bandwidth limit together. */
    @PostMapping("/settings")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public synchronized void settings(@RequestBody Preferences preferences) {
        if (!storage.set("settings.downloads", preferences))
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not save download settings");
        manager.configure(preferences);
    }
}

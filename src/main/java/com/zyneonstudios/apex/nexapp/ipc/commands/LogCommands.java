package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.ipc.IpcRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.logging.LogEntry;
import com.zyneonstudios.apex.nexapp.logging.LogLevel;
import com.zyneonstudios.apex.nexapp.logging.Logger;

import java.util.List;

/**
 * The command {@code logs.list}: the recent entries of the backend logger.
 */
public final class LogCommands {

    /** Not instantiable. */
    private LogCommands() {
    }

    /**
     * Registers the commands.
     *
     * @param router the router
     */
    static void register(IpcRouter router) {
        router.register("logs.list", LogCommands::list);
    }

    /**
     * @param request the payload may contain {@code level} (default {@code info}) and {@code limit} (default 200)
     * @return the newest entries at or above the level, oldest first
     */
    private static List<LogEntry> list(IpcRequest request) {
        String level = request.string("level");
        LogLevel minimum = LogLevel.parse(level == null ? "info" : level, LogLevel.INFO);
        int limit = Math.clamp(request.integer("limit", 200), 0, Logger.HISTORY_SIZE);
        List<LogEntry> entries = Logger.getHistory().stream().filter(entry -> entry.level().isAtLeast(minimum)).toList();
        if (entries.size() > limit) {
            return entries.subList(entries.size() - limit, entries.size());
        }
        return entries;
    }
}

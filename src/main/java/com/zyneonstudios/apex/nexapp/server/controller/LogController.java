package com.zyneonstudios.apex.nexapp.server.controller;

import com.zyneonstudios.apex.nexapp.logging.LogEntry;
import com.zyneonstudios.apex.nexapp.logging.LogLevel;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Serves the recent log entries of the {@link Logger}, for example for a log view in the frontend. New warnings and
 * errors are also pushed to the open windows, see {@code window.nexLogReceived} in the frontend.
 */
@RestController
@RequestMapping("/api/logs")
public class LogController {

    /**
     * @param level the lowest level to return, {@code info} if missing
     * @param limit how many of the newest entries to return at most
     * @return the entries, oldest first
     */
    @GetMapping({"", "/"})
    public List<LogEntry> getLogs(@RequestParam(defaultValue = "info") String level, @RequestParam(defaultValue = "200") int limit) {
        LogLevel minimum = LogLevel.parse(level, LogLevel.INFO);
        List<LogEntry> entries = Logger.getHistory().stream().filter(entry -> entry.level().isAtLeast(minimum)).toList();
        int size = Math.clamp(limit, 0, Logger.HISTORY_SIZE);
        return entries.size() > size ? entries.subList(entries.size() - size, entries.size()) : entries;
    }
}

package com.zyneonstudios.apex.nexapp.window;

import java.nio.file.Path;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Files the user dropped on a window. The page only gets a token and the file names; commands that accept dropped
 * files ask for the paths with the token, so a page can only reach files the user really dropped.
 */
public final class DroppedFiles {

    /** How long a drop can be used, in milliseconds. */
    private static final long TTL = 2L * 60 * 1000;

    /** The most drops that are kept. */
    private static final int MAX_DROPS = 16;

    /**
     * A drop.
     *
     * @param paths   the dropped files and folders
     * @param created when they were dropped, in milliseconds
     */
    private record Drop(List<Path> paths, long created) {
    }

    /** The drops by token, oldest first. */
    private static final Map<String, Drop> DROPS = new LinkedHashMap<>();

    /**
     * Only static methods.
     */
    private DroppedFiles() {
    }

    /**
     * @param paths dropped files and folders
     * @return the token for them
     */
    public static synchronized String remember(List<Path> paths) {
        prune(System.currentTimeMillis());
        while (DROPS.size() >= MAX_DROPS) {
            Iterator<String> oldest = DROPS.keySet().iterator();
            oldest.next();
            oldest.remove();
        }
        String token = UUID.randomUUID().toString();
        DROPS.put(token, new Drop(List.copyOf(paths), System.currentTimeMillis()));
        return token;
    }

    /**
     * Hands out the files of a drop once.
     *
     * @param token the token of the drop
     * @return the dropped files and folders, {@code null} if the token is unknown or too old
     */
    public static synchronized List<Path> take(String token) {
        prune(System.currentTimeMillis());
        if (token == null) return null;
        Drop drop = DROPS.remove(token);
        if (drop == null) return null;
        return drop.paths();
    }

    /**
     * Forgets drops that are too old.
     *
     * @param now the current time
     */
    private static void prune(long now) {
        DROPS.values().removeIf(drop -> now - drop.created() > TTL);
    }
}

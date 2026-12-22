package com.zyneonstudios.apex.nexapp.integrations.packs;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Modpack files the app was opened with, for example by a double click on a {@code .nexpack} in the file manager.
 * The main window takes them and imports them; only files handed out here may be imported without a file dialog.
 */
public final class PendingPacks {

    /** The files that wait for the main window. */
    private static final Set<Path> waiting = new LinkedHashSet<>();

    /** The files that were handed to the main window and may be imported once. */
    private static final Set<Path> allowed = new LinkedHashSet<>();

    /**
     * Not to be instantiated.
     */
    private PendingPacks() {
    }

    /**
     * @param files modpack files to import
     */
    public static synchronized void add(List<Path> files) {
        for (Path file : files) {
            waiting.add(file.toAbsolutePath().normalize());
        }
    }

    /**
     * @return {@code true} if files wait for the main window
     */
    public static synchronized boolean hasWaiting() {
        return !waiting.isEmpty();
    }

    /**
     * Hands the waiting files to the main window.
     *
     * @return the files
     */
    public static synchronized List<Path> take() {
        List<Path> files = new ArrayList<>(waiting);
        allowed.addAll(waiting);
        waiting.clear();
        return files;
    }

    /**
     * @param file a file the page wants to import
     * @return {@code true} if it was handed out by {@link #take()}; it can't be used again
     */
    public static synchronized boolean claim(Path file) {
        return allowed.remove(file.toAbsolutePath().normalize());
    }
}

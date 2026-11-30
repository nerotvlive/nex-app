package com.zyneonstudios.apex.nexapp.utils;

import com.zyneonstudios.apex.nexapp.logging.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** The operating system NEX App runs on and helpers to open files and links with it. */
public enum OperatingSystem {

    WINDOWS,
    MACOS,
    LINUX,
    OTHER;

    private static final Logger LOGGER = Logger.get("System");

    private static final OperatingSystem CURRENT = detect();

    private static OperatingSystem detect() {
        String name = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (name.contains("win")) return WINDOWS;
        if (name.contains("mac") || name.contains("darwin")) return MACOS;
        if (name.contains("linux")) return LINUX;
        return OTHER;
    }

    /**
     * @return the running operating system
     */
    public static OperatingSystem current() {
        return CURRENT;
    }

    /**
     * @return {@code true} on Windows
     */
    public static boolean isWindows() {
        return CURRENT == WINDOWS;
    }

    /**
     * @return {@code true} on macOS
     */
    public static boolean isMacOS() {
        return CURRENT == MACOS;
    }

    /**
     * @return {@code true} on Linux
     */
    public static boolean isLinux() {
        return CURRENT == LINUX;
    }

    /**
     * Opens a link or file with its default application.
     *
     * @param target the link or path
     * @throws IOException if the opener couldn't be started
     */
    public static void open(String target) throws IOException {
        List<String> command = switch (CURRENT) {
            case WINDOWS -> List.of("rundll32", "url.dll,FileProtocolHandler", target);
            case MACOS -> List.of("open", target);
            default -> List.of("xdg-open", target);
        };
        new ProcessBuilder(command).start();
    }

    /**
     * Opens a directory in the file manager.
     *
     * @param directory the directory
     * @throws IOException if the file manager couldn't be started
     */
    public static void openDirectory(Path directory) throws IOException {
        String path = directory.toAbsolutePath().toString();
        if (CURRENT == WINDOWS && Files.isDirectory(directory)) new ProcessBuilder("explorer.exe", path).start();
        else open(path);
    }

    /**
     * Opens a link or file with its default application in the background, errors are only logged.
     *
     * @param target the link or path, ignored if empty
     */
    public static void openAsync(String target) {
        if (target == null || target.isBlank()) return;
        Thread.ofPlatform().daemon().name("nex-open").start(() -> {
            try {
                open(target);
            } catch (IOException e) {
                LOGGER.error("Failed to open " + target + ": " + e.getMessage());
            }
        });
    }
}

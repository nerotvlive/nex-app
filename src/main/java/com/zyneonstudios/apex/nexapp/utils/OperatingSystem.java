package com.zyneonstudios.apex.nexapp.utils;

import com.zyneonstudios.apex.nexapp.logging.Logger;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** The operating system NEX App runs on and helpers to open files and links with it. */
public enum OperatingSystem {

    /** Windows. */
    WINDOWS,
    /** macOS. */
    MACOS,
    /** Linux. */
    LINUX,
    /** Any other system. */
    OTHER;

    /** The logger. */
    private static final Logger LOGGER = Logger.get("System");

    /** The running system. */
    private static final OperatingSystem CURRENT = detect();

    /** @return the running system */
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
     * Checks if a link may be handed to the system opener: only absolute {@code http}, {@code https} and {@code mailto}
     * links pass. Everything else, like local files, network shares or custom protocols, could start programs.
     *
     * @param target the link
     * @return {@code true} if the link is safe to open
     */
    public static boolean isWebLink(String target) {
        if (target == null || target.isBlank() || !target.equals(target.strip())) return false;
        try {
            URI uri = new URI(target);
            String scheme = uri.getScheme();
            if (scheme == null) return false;
            return switch (scheme.toLowerCase(Locale.ROOT)) {
                case "http", "https" -> uri.getHost() != null && !uri.getHost().isBlank();
                case "mailto" -> true;
                default -> false;
            };
        } catch (Exception e) {
            return false;
        }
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

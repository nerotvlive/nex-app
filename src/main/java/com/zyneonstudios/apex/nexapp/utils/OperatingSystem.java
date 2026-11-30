package com.zyneonstudios.apex.nexapp.utils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

public enum OperatingSystem {

    WINDOWS,
    MACOS,
    LINUX,
    OTHER;

    private static final OperatingSystem CURRENT = detect();

    private static OperatingSystem detect() {
        String name = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (name.contains("win")) return WINDOWS;
        if (name.contains("mac") || name.contains("darwin")) return MACOS;
        if (name.contains("linux")) return LINUX;
        return OTHER;
    }

    public static OperatingSystem current() {
        return CURRENT;
    }

    public static boolean isWindows() {
        return CURRENT == WINDOWS;
    }

    public static boolean isMacOS() {
        return CURRENT == MACOS;
    }

    public static boolean isLinux() {
        return CURRENT == LINUX;
    }

    public static void open(String target) throws IOException {
        List<String> command = switch (CURRENT) {
            case WINDOWS -> List.of("rundll32", "url.dll,FileProtocolHandler", target);
            case MACOS -> List.of("open", target);
            default -> List.of("xdg-open", target);
        };
        new ProcessBuilder(command).start();
    }

    public static void openDirectory(Path directory) throws IOException {
        String path = directory.toAbsolutePath().toString();
        if (CURRENT == WINDOWS && Files.isDirectory(directory)) new ProcessBuilder("explorer.exe", path).start();
        else open(path);
    }

    public static void openAsync(String target) {
        if (target == null || target.isBlank()) return;
        Thread.ofPlatform().daemon().name("nex-open").start(() -> {
            try {
                open(target);
            } catch (IOException e) {
                System.err.println("Failed to open " + target + ": " + e.getMessage());
            }
        });
    }
}

package com.zyneonstudios.apex.nexapp.app.instance;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What a NEX App launch asks for.
 *
 * @param skinEditor {@code true} if the skin editor should open instead of the main window
 * @param files      skin files (.png or .nexskin) to open in the skin editor
 * @param packs      modpack files (.nexpack, .mrpack, CurseForge .zip) to import into the library
 */
public record LaunchRequest(boolean skinEditor, List<Path> files, List<Path> packs) {

    /** The file types that are imported as modpack. */
    private static final List<String> PACK_TYPES = List.of(".nexpack", ".mrpack", ".zip");

    /** The file types that open the skin editor. */
    private static final List<String> SKIN_TYPES = List.of(".png", ".nexskin");

    /**
     * Reads files the operating system opened the app with, for example on macOS, where they don't come on the command
     * line.
     *
     * @param paths the files
     * @return the launch request, opening skin files implies the skin editor
     */
    public static LaunchRequest ofFiles(List<Path> paths) {
        return parse(paths.stream().map(path -> path.toAbsolutePath().toString()).toArray(String[]::new), null);
    }

    /**
     * @return {@code true} if it asks for nothing but the main window
     */
    public boolean isEmpty() {
        return !skinEditor && files.isEmpty() && packs.isEmpty();
    }

    /**
     * Reads a command line.
     *
     * @param args             the command line arguments
     * @param workingDirectory the directory relative file paths are resolved against
     * @return the launch request, opening skin files implies the skin editor
     */
    public static LaunchRequest parse(String[] args, Path workingDirectory) {
        boolean skinEditor = false;
        List<Path> files = new ArrayList<>();
        List<Path> packs = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg == null || arg.isBlank()) continue;
            switch (arg.toLowerCase(Locale.ROOT)) {
                case "-se", "--skineditor" -> skinEditor = true;
                case "-p", "--path", "--measure" -> i++;
                default -> {
                    if (arg.startsWith("-")) continue;
                    Path file = resolveFile(arg, workingDirectory);
                    if (file == null) continue;
                    boolean pack = hasType(file, PACK_TYPES);
                    List<Path> target = pack ? packs : files;
                    if (!target.contains(file)) target.add(file);
                }
            }
        }
        return new LaunchRequest(skinEditor || !files.isEmpty(), List.copyOf(files), List.copyOf(packs));
    }

    /**
     * @param arg              a command line argument
     * @param workingDirectory the directory relative paths are resolved against, may be {@code null}
     * @return the existing skin ({@link #SKIN_TYPES}) or modpack ({@link #PACK_TYPES}) file it names, {@code null} otherwise
     */
    private static Path resolveFile(String arg, Path workingDirectory) {
        try {
            Path path = arg.regionMatches(true, 0, "file:", 0, 5) ? Path.of(URI.create(arg)) : Path.of(arg);
            if (!path.isAbsolute() && workingDirectory != null) path = workingDirectory.resolve(path);
            path = path.toAbsolutePath().normalize();
            if (!hasType(path, SKIN_TYPES) && !hasType(path, PACK_TYPES)) return null;
            return Files.isRegularFile(path) ? path : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * @param path  a file
     * @param types file types with the dot, lower case
     * @return {@code true} if the name of the file ends with one of them
     */
    private static boolean hasType(Path path, List<String> types) {
        String name = path.getFileName() == null ? "" : path.getFileName().toString().toLowerCase(Locale.ROOT);
        return types.stream().anyMatch(name::endsWith);
    }
}

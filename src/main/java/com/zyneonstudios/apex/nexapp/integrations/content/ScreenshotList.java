package com.zyneonstudios.apex.nexapp.integrations.content;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * The screenshots of an instance, the pictures in {@code screenshots}.
 */
public final class ScreenshotList {

    /** The largest picture that is sent to the page. */
    public static final long MAX_SIZE = 32L * 1024 * 1024;

    /**
     * A screenshot.
     *
     * @param file     the file name
     * @param size     the size in bytes
     * @param modified when it was taken, in milliseconds
     */
    public record Screenshot(String file, long size, long modified) {
    }

    /**
     * Only static methods.
     */
    private ScreenshotList() {
    }

    /**
     * @param instance an instance
     * @return its {@code screenshots} folder
     */
    public static Path folder(LocalInstance instance) {
        return instance.directory().resolve("screenshots");
    }

    /**
     * @param instance an instance
     * @return its screenshots, newest first
     * @throws IOException if the folder can't be read
     */
    public static List<Screenshot> list(LocalInstance instance) throws IOException {
        Path folder = folder(instance);
        if (!Files.isDirectory(folder)) return List.of();
        List<Screenshot> screenshots = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
            for (Path file : stream) {
                if (Files.isRegularFile(file) && mimeType(file.getFileName().toString()) != null) {
                    screenshots.add(new Screenshot(file.getFileName().toString(), Files.size(file), Files.getLastModifiedTime(file).toMillis()));
                }
            }
        }
        screenshots.sort(Comparator.comparingLong(Screenshot::modified).reversed().thenComparing(Screenshot::file));
        return screenshots;
    }

    /**
     * @param instance an instance
     * @param fileName a screenshot file name
     * @return the picture as a {@code data:} URL, {@code null} if it is missing or too large
     * @throws IOException if the file can't be read
     * @throws IllegalArgumentException if the name isn't a picture of the folder
     */
    public static String dataUrl(LocalInstance instance, String fileName) throws IOException {
        Path file = ContentManager.child(folder(instance), fileName);
        String type = mimeType(fileName);
        if (type == null) throw new IllegalArgumentException("Not a picture");
        if (!Files.isRegularFile(file) || Files.size(file) > MAX_SIZE) return null;
        return "data:" + type + ";base64," + Base64.getEncoder().encodeToString(Files.readAllBytes(file));
    }

    /**
     * @param instance an instance
     * @param fileName a screenshot file name
     * @return the file of the picture
     * @throws IOException if it doesn't exist
     * @throws IllegalArgumentException if the name isn't a picture of the folder
     */
    public static Path file(LocalInstance instance, String fileName) throws IOException {
        if (mimeType(fileName) == null) throw new IllegalArgumentException("Not a picture");
        Path file = ContentManager.child(folder(instance), fileName);
        if (!Files.isRegularFile(file)) throw new NoSuchFileException(fileName);
        return file;
    }

    /**
     * @param fileName a file name
     * @return the MIME type of a picture, {@code null} for other files
     */
    private static String mimeType(String fileName) {
        String name = fileName.toLowerCase(Locale.ROOT);
        if (name.endsWith(".png")) return "image/png";
        if (name.endsWith(".jpg") || name.endsWith(".jpeg")) return "image/jpeg";
        if (name.endsWith(".webp")) return "image/webp";
        return null;
    }
}

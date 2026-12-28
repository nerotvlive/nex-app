package com.zyneonstudios.apex.nexapp.server;

import io.avaje.webview.WebviewAsset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks the pictures of the instances the app scheme serves as files. */
class LocalFilesTest {

    /** A folder of its own per test, standing in for the instances. */
    @TempDir
    Path folder;

    /**
     * Finds files like the app: {@code screenshots} in {@code <instance>/screenshots}, {@code style} as
     * {@code <instance>/<kind>.png}, refused names like {@code ScreenshotList} refuses them.
     *
     * @param area     the area
     * @param instance the instance
     * @param name     the file name or kind
     * @return the file, {@code null} for an unknown instance or area
     * @throws IOException if a screenshot is missing
     */
    private Path resolve(String area, String instance, String name) throws IOException {
        if (!instance.equals("pack")) return null;
        if (name.contains("/") || name.contains("..")) throw new IllegalArgumentException("Invalid name");
        Path file = switch (area) {
            case LocalFiles.SCREENSHOTS -> folder.resolve("screenshots").resolve(name);
            case LocalFiles.STYLE -> folder.resolve(name + ".png");
            default -> null;
        };
        if (file != null && area.equals(LocalFiles.SCREENSHOTS) && !Files.exists(file)) throw new NoSuchFileException(name);
        return file;
    }

    /**
     * @param path the decoded request path
     * @param uri  the whole address
     * @return the answer
     * @throws IOException if a file can't be read
     */
    private WebviewAsset load(String path, String uri) throws IOException {
        return LocalFiles.load(path, uri, this::resolve);
    }

    /**
     * A screenshot comes with its type; with the right version it may be cached for good, with an old or missing one
     * not at all.
     *
     * @throws IOException if a file can't be written
     */
    @Test
    void servesScreenshotsWithTheirVersion() throws IOException {
        Path shot = Files.createDirectories(folder.resolve("screenshots")).resolve("2026-12-21_10.00.00.png");
        Files.write(shot, new byte[]{1, 2, 3});
        Files.setLastModifiedTime(shot, FileTime.fromMillis(1_700_000_000_000L));
        WebviewAsset current = load("/_local/screenshots/pack/2026-12-21_10.00.00.png", "nex://localhost/_local/screenshots/pack/2026-12-21_10.00.00.png?v=1700000000000");
        assertEquals(200, current.status());
        assertEquals("image/png", current.contentType());
        assertArrayEquals(new byte[]{1, 2, 3}, current.body());
        assertTrue(current.headers().get("Cache-Control").contains("immutable"));
        WebviewAsset old = load("/_local/screenshots/pack/2026-12-21_10.00.00.png", "https://nex.localhost/_local/screenshots/pack/2026-12-21_10.00.00.png?v=5");
        assertEquals(200, old.status());
        assertTrue(old.headers().get("Cache-Control").contains("no-store"));
        assertFalse(load("/_local/screenshots/pack/2026-12-21_10.00.00.png", "/x").headers().get("Cache-Control").contains("immutable"));
    }

    /**
     * Unknown instances, areas and files, other file types, traversal and unsafe paths are refused.
     *
     * @throws IOException if a file can't be written
     */
    @Test
    void refusesWhatIsNoPicture() throws IOException {
        Files.writeString(folder.resolve("background.png"), "png");
        Files.writeString(Files.createDirectories(folder.resolve("screenshots")).resolve("notes.txt"), "text");
        assertEquals(200, load("/_local/style/pack/background", null).status());
        assertEquals(404, load("/_local/style/other/background", null).status());
        assertEquals(404, load("/_local/files/pack/background", null).status());
        assertEquals(404, load("/_local/screenshots/pack/missing.png", null).status());
        assertEquals(404, load("/_local/screenshots/pack/notes.txt", null).status());
        assertEquals(404, load("/_local/screenshots/pack", null).status());
        assertEquals(404, load("/_local/screenshots/pack/a/b.png", null).status());
        assertEquals(400, load("/_local/screenshots/pack/../background.png", null).status());
        assertEquals(400, load("/_local/style/pack/C:background", null).status());
    }

    /**
     * Only {@code v} of the query counts, wherever it stands.
     */
    @Test
    void readsTheVersion() {
        assertEquals("12", LocalFiles.version("nex://localhost/_local/style/a/icon?x=1&v=12#top"));
        assertNull(LocalFiles.version("nex://localhost/_local/style/a/icon"));
        assertNull(LocalFiles.version(null));
        assertTrue(LocalFiles.handles("/_local/style/a/icon"));
        assertFalse(LocalFiles.handles("/assets/app.js"));
    }
}

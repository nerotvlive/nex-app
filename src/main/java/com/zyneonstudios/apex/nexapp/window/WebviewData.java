package com.zyneonstudios.apex.nexapp.window;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/**
 * The browser data of the windows (local storage, cookies, caches): {@code <app>/.cache}, hidden on Windows like
 * {@code .downloads} and {@code .secrets}. macOS keeps it in the WebKit container of the app instead.
 */
public final class WebviewData {

    /** The logger of the windows. */
    private static final Logger LOGGER = Logger.get("Window");

    /** The folder once it is prepared, {@code null} before. */
    private static Path directory;

    /** Not instantiable. */
    private WebviewData() {
    }

    /**
     * Creates the folder on first use and hides it on Windows.
     *
     * @return {@code <app>/.cache}
     */
    public static synchronized Path directory() {
        if (directory != null) {
            return directory;
        }
        Path target = Main.getAppDirectory().resolve(".cache");
        try {
            Files.createDirectories(target);
            if (OperatingSystem.isWindows()) {
                Files.setAttribute(target, "dos:hidden", true, LinkOption.NOFOLLOW_LINKS);
            }
        } catch (IOException | UnsupportedOperationException e) {
            LOGGER.warn("Could not prepare the browser data folder: " + e.getMessage());
        }
        directory = target;
        return target;
    }
}

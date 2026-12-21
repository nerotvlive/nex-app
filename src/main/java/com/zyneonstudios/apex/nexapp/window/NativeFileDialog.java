package com.zyneonstudios.apex.nexapp.window;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import io.avaje.webview.FileFilter;
import io.avaje.webview.Webview;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Opens the file dialogs of the operating system through the webview of a window: they belong to that window and block
 * the calling thread until the user is done. Never call them from the thread that runs the window.
 */
public final class NativeFileDialog {

    /** The logger of the dialogs. */
    private static final Logger LOGGER = Logger.get("FileDialog");

    /**
     * Options of a file dialog.
     *
     * @param title      the dialog title
     * @param filterName the name of the file filter
     * @param extensions the allowed extensions without dot, or an empty list for all files
     * @param directory  the start directory, may be {@code null}
     * @param fileName   the suggested file name for save dialogs, may be {@code null}
     */
    public record Options(String title, String filterName, List<String> extensions, Path directory, String fileName) { }

    /**
     * The result of a file dialog.
     *
     * @param available {@code false} if no dialog could be shown
     * @param path      the chosen file or {@code null} if the dialog was cancelled
     */
    public record Result(boolean available, Path path) {

        /** No dialog could be shown. */
        static final Result UNAVAILABLE = new Result(false, null);

        /** The dialog was shown and closed without a choice. */
        static final Result CANCELLED = new Result(true, null);

        /**
         * @return {@code true} if a dialog was shown but no file was chosen
         */
        public boolean cancelled() {
            return available && path == null;
        }
    }

    /** Not instantiable. */
    private NativeFileDialog() { }

    /**
     * Shows an open dialog and blocks until it was closed.
     *
     * @param options the dialog options
     * @param webview the webview of the window the dialog belongs to, may be {@code null}
     * @return the result
     */
    public static Result open(Options options, Webview webview) {
        if (webview == null) {
            return Result.UNAVAILABLE;
        }
        try {
            Optional<Path> choice = webview.openFile(options.title(), options.directory(), filters(options)).join();
            return result(choice);
        } catch (RuntimeException e) {
            LOGGER.warn("The open dialog failed: " + e.getMessage());
            return Result.UNAVAILABLE;
        }
    }

    /**
     * Shows the native dialog to open several files.
     *
     * @param options the title, filter and start folder
     * @param webview the webview that owns the dialog
     * @return the chosen files, empty if cancelled, {@code null} if there is no dialog
     */
    public static List<Path> openMany(Options options, Webview webview) {
        if (webview == null) {
            return null;
        }
        try {
            return webview.openFiles(options.title(), options.directory(), filters(options)).join();
        } catch (RuntimeException e) {
            LOGGER.warn("The open dialog failed: " + e.getMessage());
            return null;
        }
    }

    /**
     * Shows a save dialog and blocks until it was closed.
     *
     * @param options the dialog options
     * @param webview the webview of the window the dialog belongs to, may be {@code null}
     * @return the result
     */
    public static Result save(Options options, Webview webview) {
        if (webview == null) {
            return Result.UNAVAILABLE;
        }
        try {
            Optional<Path> choice = webview.saveFile(options.title(), options.directory(), options.fileName(), filters(options)).join();
            return result(choice);
        } catch (RuntimeException e) {
            LOGGER.warn("The save dialog failed: " + e.getMessage());
            return Result.UNAVAILABLE;
        }
    }

    /**
     * Shows a dialog to choose a folder and blocks until it was closed.
     *
     * @param options the title and the start directory of the dialog, the other values are ignored
     * @param webview the webview of the window the dialog belongs to, may be {@code null}
     * @return the chosen folder, or {@link Result#cancelled()} / unavailable
     */
    public static Result folder(Options options, Webview webview) {
        if (webview == null) {
            return Result.UNAVAILABLE;
        }
        try {
            Optional<Path> choice = webview.pickFolder(options.title(), options.directory()).join();
            return result(choice);
        } catch (RuntimeException e) {
            LOGGER.warn("The folder dialog failed: " + e.getMessage());
            return Result.UNAVAILABLE;
        }
    }

    /**
     * @param options the dialog options
     * @return the file filter of the dialog, none for all files
     */
    private static FileFilter[] filters(Options options) {
        if (options.extensions().isEmpty()) {
            return new FileFilter[0];
        }
        String name = options.filterName() == null ? "Files" : options.filterName();
        return new FileFilter[]{new FileFilter(name, options.extensions())};
    }

    /**
     * @param choice what the dialog reported
     * @return the matching result
     */
    private static Result result(Optional<Path> choice) {
        if (choice.isPresent()) {
            return new Result(true, choice.get());
        }
        return Result.CANCELLED;
    }
}

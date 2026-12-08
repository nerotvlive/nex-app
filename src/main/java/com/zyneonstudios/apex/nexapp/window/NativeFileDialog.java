package com.zyneonstudios.apex.nexapp.window;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;

import java.io.IOException;
import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_CHAR;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/**
 * Opens the file dialogs of the operating system without AWT or Swing: the Win32 common dialogs over FFM, AppleScript
 * on macOS and zenity or kdialog on Linux.
 */
public final class NativeFileDialog {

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
     * @param available {@code false} if no dialog could be shown on this system
     * @param path      the chosen file or {@code null} if the dialog was cancelled
     */
    public record Result(boolean available, Path path) {
        static final Result UNAVAILABLE = new Result(false, null);
        static final Result CANCELLED = new Result(true, null);
        /**
         * @return {@code true} if a dialog was shown but no file was chosen
         */
        public boolean cancelled() {
            return available && path == null;
        }
    }

    private NativeFileDialog() { }

    /**
     * Shows an open dialog and blocks until it was closed.
     *
     * @param options the dialog options
     * @param owner   the native window the dialog belongs to, may be {@link MemorySegment#NULL}
     * @return the result
     */
    public static Result open(Options options, MemorySegment owner) {
        return show(false, options, owner);
    }

    /**
     * Shows a save dialog and blocks until it was closed.
     *
     * @param options the dialog options
     * @param owner   the native window the dialog belongs to, may be {@link MemorySegment#NULL}
     * @return the result
     */
    public static Result save(Options options, MemorySegment owner) {
        return show(true, options, owner);
    }

    /**
     * Shows a dialog to choose a folder.
     *
     * @param options the title of the dialog, the other values are ignored
     * @param owner   the native window that owns the dialog, may be {@code null}
     * @return the chosen folder, or {@link Result#cancelled()} / unavailable
     */
    public static Result folder(Options options, MemorySegment owner) {
        try {
            if (OperatingSystem.isWindows()) {
                return Windows.folder(options, owner);
            }
            if (OperatingSystem.isMacOS()) {
                return macFolder(options);
            }
            Result result = zenityFolder(options);
            if (!result.available()) {
                result = kdialogFolder(options);
            }
            return result;
        } catch (Throwable e) {
            LOGGER.warn("" + e.getMessage());
            return Result.UNAVAILABLE;
        }
    }

    private static Result show(boolean save, Options options, MemorySegment owner) {
        try {
            if (OperatingSystem.isWindows()) return Windows.show(save, options, owner);
            if (OperatingSystem.isMacOS()) return mac(save, options);
            Result result = zenity(save, options);
            if (!result.available()) result = kdialog(save, options);
            return result;
        } catch (Throwable e) {
            LOGGER.warn("" + e.getMessage());
            return Result.UNAVAILABLE;
        }
    }

    private static final class Windows {

        private static final int OFN_OVERWRITEPROMPT = 0x00000002;
        private static final int OFN_NOCHANGEDIR = 0x00000008;
        private static final int OFN_PATHMUSTEXIST = 0x00000800;
        private static final int OFN_FILEMUSTEXIST = 0x00001000;
        private static final int OFN_EXPLORER = 0x00080000;
        private static final int COINIT_APARTMENTTHREADED = 0x2;
        private static final int COINIT_DISABLE_OLE1DDE = 0x4;

        private static final int BIF_RETURNONLYFSDIRS = 0x00000001;
        private static final int BIF_NEWDIALOGSTYLE = 0x00000040;
        private static final long BROWSE_INFO_SIZE = 64;
        private static final long BROWSE_OWNER = 0;
        private static final long BROWSE_DISPLAY_NAME = 16;
        private static final long BROWSE_TITLE = 24;
        private static final long BROWSE_FLAGS = 32;
        private static final long BROWSE_PATH_BYTES = 520;

        private static final long OFN_SIZE = 152;
        private static final int FILE_BUFFER_CHARS = 32768;

        private static final long STRUCT_SIZE = 0;
        private static final long OWNER = 8;
        private static final long FILTER = 24;
        private static final long FILTER_INDEX = 44;
        private static final long FILE = 48;
        private static final long MAX_FILE = 56;
        private static final long INITIAL_DIR = 80;
        private static final long TITLE = 88;
        private static final long FLAGS = 96;
        private static final long DEFAULT_EXTENSION = 104;

        static Result show(boolean save, Options options, MemorySegment owner) throws Throwable {
            Linker linker = Linker.nativeLinker();
            try (Arena arena = Arena.ofConfined()) {
                SymbolLookup comdlg32 = SymbolLookup.libraryLookup("comdlg32", arena);
                SymbolLookup ole32 = SymbolLookup.libraryLookup("ole32", arena);
                MethodHandle dialog = linker.downcallHandle(comdlg32.find(save ? "GetSaveFileNameW" : "GetOpenFileNameW").orElseThrow(),
                        FunctionDescriptor.of(JAVA_INT, ADDRESS));
                MethodHandle coInitialize = linker.downcallHandle(ole32.find("CoInitializeEx").orElseThrow(),
                        FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT));
                MethodHandle coUninitialize = linker.downcallHandle(ole32.find("CoUninitialize").orElseThrow(),
                        FunctionDescriptor.ofVoid());

                int initialized = (int) coInitialize.invokeExact(MemorySegment.NULL, COINIT_APARTMENTTHREADED | COINIT_DISABLE_OLE1DDE);
                try {
                    MemorySegment file = arena.allocate(FILE_BUFFER_CHARS * 2L, 2);
                    if (save && options.fileName() != null) {
                        byte[] name = options.fileName().getBytes(StandardCharsets.UTF_16LE);
                        if (name.length < file.byteSize() - 2) file.copyFrom(MemorySegment.ofArray(name));
                    }

                    StringBuilder pattern = new StringBuilder();
                    for (String extension : options.extensions()) {
                        if (!pattern.isEmpty()) pattern.append(';');
                        pattern.append("*.").append(extension);
                    }
                    if (pattern.isEmpty()) pattern.append("*");
                    String filter = options.filterName() + " (" + pattern.toString().replace(";", ", ") + ")\0" + pattern + "\0";

                    MemorySegment ofn = arena.allocate(OFN_SIZE, 8);
                    ofn.set(JAVA_INT, STRUCT_SIZE, (int) OFN_SIZE);
                    ofn.set(ADDRESS, OWNER, owner == null ? MemorySegment.NULL : owner);
                    ofn.set(ADDRESS, FILTER, wide(arena, filter));
                    ofn.set(JAVA_INT, FILTER_INDEX, 1);
                    ofn.set(ADDRESS, FILE, file);
                    ofn.set(JAVA_INT, MAX_FILE, FILE_BUFFER_CHARS);
                    if (options.directory() != null) ofn.set(ADDRESS, INITIAL_DIR, wide(arena, options.directory().toString()));
                    if (options.title() != null) ofn.set(ADDRESS, TITLE, wide(arena, options.title()));
                    int flags = OFN_EXPLORER | OFN_NOCHANGEDIR | OFN_PATHMUSTEXIST | (save ? OFN_OVERWRITEPROMPT : OFN_FILEMUSTEXIST);
                    ofn.set(JAVA_INT, FLAGS, flags);
                    if (save && !options.extensions().isEmpty()) ofn.set(ADDRESS, DEFAULT_EXTENSION, wide(arena, options.extensions().getFirst()));

                    int ok = (int) dialog.invokeExact(ofn);
                    if (ok == 0) return Result.CANCELLED;
                    String path = readWide(file);
                    return path.isBlank() ? Result.CANCELLED : new Result(true, Path.of(path));
                } finally {
                    if (initialized >= 0) coUninitialize.invokeExact();
                }
            }
        }

        /**
         * Shows the folder dialog of the shell.
         *
         * @param options the title of the dialog
         * @param owner   the native window that owns the dialog, may be {@code null}
         * @return the chosen folder or a cancelled result
         * @throws Throwable if a native call fails
         */
        static Result folder(Options options, MemorySegment owner) throws Throwable {
            Linker linker = Linker.nativeLinker();
            try (Arena arena = Arena.ofConfined()) {
                SymbolLookup shell32 = SymbolLookup.libraryLookup("shell32", arena);
                SymbolLookup ole32 = SymbolLookup.libraryLookup("ole32", arena);
                MethodHandle browse = linker.downcallHandle(shell32.find("SHBrowseForFolderW").orElseThrow(),
                        FunctionDescriptor.of(ADDRESS, ADDRESS));
                MethodHandle toPath = linker.downcallHandle(shell32.find("SHGetPathFromIDListW").orElseThrow(),
                        FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
                MethodHandle free = linker.downcallHandle(ole32.find("CoTaskMemFree").orElseThrow(),
                        FunctionDescriptor.ofVoid(ADDRESS));
                MethodHandle coInitialize = linker.downcallHandle(ole32.find("CoInitializeEx").orElseThrow(),
                        FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT));
                MethodHandle coUninitialize = linker.downcallHandle(ole32.find("CoUninitialize").orElseThrow(),
                        FunctionDescriptor.ofVoid());

                int initialized = (int) coInitialize.invokeExact(MemorySegment.NULL, COINIT_APARTMENTTHREADED | COINIT_DISABLE_OLE1DDE);
                try {
                    MemorySegment display = arena.allocate(BROWSE_PATH_BYTES, 2);
                    MemorySegment info = arena.allocate(BROWSE_INFO_SIZE, 8);
                    if (owner != null) {
                        info.set(ADDRESS, BROWSE_OWNER, owner);
                    }
                    info.set(ADDRESS, BROWSE_DISPLAY_NAME, display);
                    if (options.title() != null) {
                        info.set(ADDRESS, BROWSE_TITLE, wide(arena, options.title()));
                    }
                    info.set(JAVA_INT, BROWSE_FLAGS, BIF_RETURNONLYFSDIRS | BIF_NEWDIALOGSTYLE);

                    MemorySegment item = (MemorySegment) browse.invokeExact(info);
                    if (item.address() == 0L) {
                        return Result.CANCELLED;
                    }
                    try {
                        MemorySegment buffer = arena.allocate(BROWSE_PATH_BYTES, 2);
                        int ok = (int) toPath.invokeExact(item, buffer);
                        if (ok == 0) {
                            return Result.CANCELLED;
                        }
                        String path = readWide(buffer);
                        if (path.isBlank()) {
                            return Result.CANCELLED;
                        }
                        return new Result(true, Path.of(path));
                    } finally {
                        free.invokeExact(item);
                    }
                } finally {
                    if (initialized >= 0) {
                        coUninitialize.invokeExact();
                    }
                }
            }
        }

        private static MemorySegment wide(Arena arena, String value) {
            byte[] bytes = (value + "\0").getBytes(StandardCharsets.UTF_16LE);
            MemorySegment segment = arena.allocate(bytes.length, 2);
            segment.copyFrom(MemorySegment.ofArray(bytes));
            return segment;
        }

        private static String readWide(MemorySegment segment) {
            StringBuilder out = new StringBuilder();
            for (long offset = 0; offset + 1 < segment.byteSize(); offset += 2) {
                char c = segment.get(JAVA_CHAR, offset);
                if (c == 0) break;
                out.append(c);
            }
            return out.toString();
        }
    }

    private static Result mac(boolean save, Options options) {
        String location = options.directory() != null ? " default location (POSIX file \"" + escapeAppleScript(options.directory().toString()) + "\")" : "";
        String prompt = " with prompt \"" + escapeAppleScript(options.title() != null ? options.title() : "") + "\"";
        String script;
        if (save) {
            String name = options.fileName() != null ? " default name \"" + escapeAppleScript(options.fileName()) + "\"" : "";
            script = "POSIX path of (choose file name" + prompt + name + location + ")";
        } else {
            StringBuilder types = new StringBuilder();
            for (String extension : options.extensions()) {
                if (!types.isEmpty()) types.append(", ");
                types.append('"').append(escapeAppleScript(extension)).append('"');
                if (extension.equals("png")) types.append(", \"public.png\"");
            }
            script = "POSIX path of (choose file" + prompt + (types.isEmpty() ? "" : " of type {" + types + "}") + location + ")";
        }
        return run(List.of("osascript", "-e", "tell current application to activate", "-e", script));
    }

    private static String escapeAppleScript(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String globs(Options options) {
        StringBuilder out = new StringBuilder();
        for (String extension : options.extensions()) {
            if (!out.isEmpty()) out.append(' ');
            out.append("*.").append(extension);
        }
        return out.isEmpty() ? "*" : out.toString();
    }

    private static Result zenity(boolean save, Options options) {
        List<String> command = new ArrayList<>(List.of("zenity", "--file-selection"));
        if (options.title() != null) command.add("--title=" + options.title());
        command.add("--file-filter=" + options.filterName() + " | " + globs(options));
        if (save) {
            command.add("--save");
            if (options.directory() != null && options.fileName() != null) command.add("--filename=" + options.directory().resolve(options.fileName()));
        } else if (options.directory() != null) {
            command.add("--filename=" + options.directory() + "/");
        }
        return run(command);
    }

    private static Result kdialog(boolean save, Options options) {
        List<String> command = new ArrayList<>(List.of("kdialog"));
        if (options.title() != null) command.addAll(List.of("--title", options.title()));
        command.add(save ? "--getsavefilename" : "--getopenfilename");
        Path start = options.directory();
        if (save && start != null && options.fileName() != null) start = start.resolve(options.fileName());
        command.add(start != null ? start.toString() : System.getProperty("user.home"));
        command.add(globs(options) + "|" + options.filterName());
        return run(command);
    }

    private static Result macFolder(Options options) {
        String title = "";
        if (options.title() != null) {
            title = options.title();
        }
        String script = "POSIX path of (choose folder with prompt \"" + escapeAppleScript(title) + "\")";
        return run(List.of("osascript", "-e", "tell current application to activate", "-e", script));
    }

    private static Result zenityFolder(Options options) {
        List<String> command = new ArrayList<>(List.of("zenity", "--file-selection", "--directory"));
        if (options.title() != null) {
            command.add("--title=" + options.title());
        }
        return run(command);
    }

    private static Result kdialogFolder(Options options) {
        List<String> command = new ArrayList<>(List.of("kdialog"));
        if (options.title() != null) {
            command.addAll(List.of("--title", options.title()));
        }
        command.add("--getexistingdirectory");
        command.add(System.getProperty("user.home"));
        return run(command);
    }

    private static Result run(List<String> command) {
        try {
            Process process = new ProcessBuilder(command).start();
            String output;
            try (InputStream stream = process.getInputStream()) {
                output = new String(stream.readAllBytes(), StandardCharsets.UTF_8).trim();
            }
            if (!process.waitFor(30, TimeUnit.MINUTES)) {
                process.destroy();
                return Result.CANCELLED;
            }
            int exitCode = process.exitValue();
            if (exitCode == 0 && !output.isBlank()) return new Result(true, Path.of(output));
            if (exitCode == 1) return Result.CANCELLED;
            return Result.UNAVAILABLE;
        } catch (IOException e) {
            return Result.UNAVAILABLE;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.CANCELLED;
        }
    }
}

package com.zyneonstudios.apex.nexapp.window;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import io.avaje.webview.Webview;

import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Lets the frontend open and save small text files, for example exported themes, with the file dialogs of the
 * operating system. Every call answers later through {@code nexTextFileResolve(requestId, result)}, the result has a
 * {@code status} of {@code ok}, {@code cancelled}, {@code unavailable} (no dialog on this system) or {@code error}.
 * Only {@code .json} and {@code .txt} files can be opened and saved, so a page can't create scripts or programs.
 */
public final class TextFileBridge {

    private static final Logger LOGGER = Logger.get("Files");
    private static final long MAX_FILE_SIZE = 1024 * 1024;
    private static final Set<String> EXTENSIONS = Set.of("json", "txt");

    private final WebviewWindow window;

    private TextFileBridge(WebviewWindow window) {
        this.window = window;
    }

    /**
     * Registers {@code textFileOpen(requestId, title, filterName, extension)} and
     * {@code textFileSave(requestId, title, filterName, extension, fileName, text)}.
     *
     * @param window the window to register the bindings in
     */
    public static void register(WebviewWindow window) {
        TextFileBridge bridge = new TextFileBridge(window);

        window.bind("textFileOpen", (args) -> {
            List<?> params = Json.arguments(args);
            String requestId = Json.argument(params, 0);
            if (requestId == null) return null;
            String title = Json.argument(params, 1);
            String filterName = Json.argument(params, 2);
            String extension = Json.argument(params, 3);
            Thread.ofPlatform().name("nex-text-open").start(() -> bridge.resolve(requestId, bridge.open(title, filterName, extension)));
            return null;
        });

        window.bind("textFileSave", (args) -> {
            List<?> params = Json.arguments(args);
            String requestId = Json.argument(params, 0);
            if (requestId == null) return null;
            String title = Json.argument(params, 1);
            String filterName = Json.argument(params, 2);
            String extension = Json.argument(params, 3);
            String fileName = Json.argument(params, 4);
            String text = Json.argument(params, 5);
            Thread.ofPlatform().name("nex-text-save").start(() -> bridge.resolve(requestId, bridge.save(title, filterName, extension, fileName, text)));
            return null;
        });
    }

    private Map<String, Object> open(String title, String filterName, String extension) {
        try {
            String ext = normalizeExtension(extension);
            if (ext == null) return error("Unsupported file type");
            NativeFileDialog.Result dialog = NativeFileDialog.open(options(title, filterName, ext, null), owner());
            if (!dialog.available()) return result("unavailable");
            if (dialog.cancelled()) return result("cancelled");
            Path file = dialog.path();
            if (normalizeExtension(extensionOf(file)) == null) return error("Unsupported file type");
            if (Files.size(file) > MAX_FILE_SIZE) return error("The file is too large");
            Map<String, Object> result = result("ok");
            result.put("name", file.getFileName().toString());
            result.put("text", Files.readString(file, StandardCharsets.UTF_8));
            return result;
        } catch (Exception e) {
            LOGGER.error("Failed to open file: " + e.getMessage());
            return error(e.getMessage());
        }
    }

    private Map<String, Object> save(String title, String filterName, String extension, String fileName, String text) {
        try {
            if (text == null) return error("No data");
            String ext = normalizeExtension(extension);
            if (ext == null) return error("Unsupported file type");
            String name = sanitizeFileName(fileName == null || fileName.isBlank() ? "export." + ext : fileName);
            NativeFileDialog.Result dialog = NativeFileDialog.save(options(title, filterName, ext, name), owner());
            if (!dialog.available()) return result("unavailable");
            if (dialog.cancelled()) return result("cancelled");
            Path target = dialog.path();
            if (!target.getFileName().toString().toLowerCase(Locale.ROOT).endsWith("." + ext)) {
                target = target.resolveSibling(target.getFileName() + "." + ext);
            }
            Path parent = target.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            Files.writeString(target, text, StandardCharsets.UTF_8);
            Map<String, Object> result = result("ok");
            result.put("name", target.getFileName().toString());
            return result;
        } catch (Exception e) {
            LOGGER.error("Failed to save file: " + e.getMessage());
            return error(e.getMessage());
        }
    }

    private static NativeFileDialog.Options options(String title, String filterName, String extension, String fileName) {
        Path home = Path.of(System.getProperty("user.home"));
        return new NativeFileDialog.Options(title == null ? "" : title, filterName == null ? extension.toUpperCase(Locale.ROOT) : filterName,
                List.of(extension), Files.isDirectory(home) ? home : null, fileName);
    }

    private static String normalizeExtension(String extension) {
        String ext = extension == null ? "" : extension.trim().toLowerCase(Locale.ROOT);
        if (ext.startsWith(".")) ext = ext.substring(1);
        return EXTENSIONS.contains(ext) ? ext : null;
    }

    private static String extensionOf(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(dot + 1) : "";
    }

    private static String sanitizeFileName(String name) {
        String clean = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        return clean.isEmpty() ? "export" : clean;
    }

    private void resolve(String requestId, Map<String, Object> result) {
        try {
            window.call("nexTextFileResolve", requestId, result);
        } catch (Exception e) {
            LOGGER.warn("Failed to answer request: " + e.getMessage());
        }
    }

    private MemorySegment owner() {
        try {
            Webview webview = window.getWebview();
            return webview == null ? MemorySegment.NULL : webview.nativeWindowPointer();
        } catch (Throwable e) {
            return MemorySegment.NULL;
        }
    }

    private static Map<String, Object> result(String status) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", status);
        return result;
    }

    private static Map<String, Object> error(String message) {
        Map<String, Object> result = result("error");
        result.put("message", message == null ? "Unknown error" : message);
        return result;
    }
}

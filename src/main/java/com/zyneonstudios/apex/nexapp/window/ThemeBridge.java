package com.zyneonstudios.apex.nexapp.window;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Stores the custom themes of the appearance settings as files in {@code <data>/themes}, one theme per
 * {@code <id>.json} in the format of exported theme files. Clearing the cache of the UI keeps them, and all windows of
 * the app share them. After every change all windows get
 * {@code nexThemesChanged()}.
 * <p>
 * The bindings answer directly: {@code themeList()} with {@code {status, themes: [{id, name, values}]}},
 * {@code themeWrite(id, name, values)} and {@code themeDelete(id)} with {@code {status}}. The values are checked by the
 * frontend when it reads them, the backend only limits ids, names and sizes.
 */
public final class ThemeBridge {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Themes");
    /** The allowed theme ids. */
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9-]{1,64}");
    /** The format name of theme files. */
    private static final String FORMAT = "nexapp-themes";
    /** The longest theme name. */
    private static final int MAX_NAME_LENGTH = 40;
    /** The largest theme file, in bytes. */
    private static final long MAX_FILE_SIZE = 64 * 1024;
    /** The most custom themes. */
    private static final int MAX_THEMES = 500;

    /** Only static methods. */
    private ThemeBridge() { }

    /**
     * Registers {@code themeList}, {@code themeWrite} and {@code themeDelete}.
     *
     * @param window the window to register the bindings in
     */
    public static void register(WebviewWindow window) {
        window.bind("themeList", (_) -> answer(list()));

        window.bind("themeWrite", (args) -> {
            List<?> params = Json.arguments(args);
            Object values = params.size() > 2 ? params.get(2) : null;
            return answer(write(Json.argument(params, 0), Json.argument(params, 1), values));
        });

        window.bind("themeDelete", (args) -> answer(delete(Json.argument(Json.arguments(args), 0))));
    }

    /**
     * @return the directory of the custom themes
     */
    public static Path getThemesDirectory() {
        return Main.getAppDirectory().resolve("themes");
    }

    /** @return the custom themes */
    private static ObjectNode list() {
        ObjectNode result = status("ok");
        ArrayNode themes = result.putArray("themes");
        Path directory = getThemesDirectory();
        if (!Files.isDirectory(directory)) return result;
        List<Path> files = new ArrayList<>();
        try (Stream<Path> stream = Files.list(directory)) {
            stream.filter(file -> Files.isRegularFile(file) && idOf(file) != null).forEach(files::add);
        } catch (IOException e) {
            LOGGER.error("Failed to list themes: " + e.getMessage());
            return error(e.getMessage());
        }
        files.sort(Comparator.comparing(ThemeBridge::modified).thenComparing(file -> file.getFileName().toString()));
        for (Path file : files) {
            if (themes.size() >= MAX_THEMES) break;
            try {
                if (Files.size(file) > MAX_FILE_SIZE) continue;
                JsonNode data = Json.mapper().readTree(Files.readString(file, StandardCharsets.UTF_8));
                JsonNode theme = data.path("themes").isArray() ? data.path("themes").path(0) : data;
                if (!theme.path("values").isObject()) continue;
                ObjectNode entry = themes.addObject();
                entry.put("id", idOf(file));
                String name = theme.path("name").isString() ? theme.path("name").asString().strip() : "";
                entry.put("name", name.isEmpty() ? "Theme" : limit(name));
                entry.set("values", theme.path("values"));
            } catch (Exception e) {
                LOGGER.warn("Skipped the theme file " + file.getFileName() + ": " + e.getMessage());
            }
        }
        return result;
    }

    /**
     * @param id     the theme id
     * @param name   the name
     * @param values the theme values
     * @return the status
     */
    private static ObjectNode write(String id, String name, Object values) {
        if (id == null || !ID.matcher(id).matches()) return error("Invalid theme id");
        if (!(values instanceof Map<?, ?>)) return error("Invalid theme values");
        try {
            ObjectNode file = Json.object();
            file.put("format", FORMAT);
            file.put("version", 1);
            ObjectNode theme = file.putArray("themes").addObject();
            String clean = name == null ? "" : name.strip();
            theme.put("name", clean.isEmpty() ? "Theme" : limit(clean));
            theme.set("values", Json.mapper().valueToTree(values));
            String text = Json.mapper().writerWithDefaultPrettyPrinter().writeValueAsString(file);
            if (text.length() > MAX_FILE_SIZE) return error("The theme is too large");
            Path directory = getThemesDirectory();
            Files.createDirectories(directory);
            Path target = directory.resolve(id + ".json");
            Path temp = directory.resolve(id + ".json.tmp");
            Files.writeString(temp, text, StandardCharsets.UTF_8);
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            changed();
            return status("ok");
        } catch (Exception e) {
            LOGGER.error("Failed to save the theme " + id + ": " + e.getMessage());
            return error(e.getMessage());
        }
    }

    /**
     * @param id the theme id
     * @return the status
     */
    private static ObjectNode delete(String id) {
        if (id == null || !ID.matcher(id).matches()) return error("Invalid theme id");
        try {
            Files.deleteIfExists(getThemesDirectory().resolve(id + ".json"));
            changed();
            return status("ok");
        } catch (IOException e) {
            LOGGER.error("Failed to delete the theme " + id + ": " + e.getMessage());
            return error(e.getMessage());
        }
    }

    /** Tells every window that the themes changed. */
    private static void changed() {
        Thread.ofPlatform().daemon().name("nex-themes-changed").start(() -> WebviewWindow.callAll("nexThemesChanged"));
    }

    /**
     * @param file a theme file
     * @return its id, {@code null} if it isn't a valid theme file
     */
    private static String idOf(Path file) {
        String name = file.getFileName().toString();
        if (!name.toLowerCase(Locale.ROOT).endsWith(".json")) return null;
        String id = name.substring(0, name.length() - 5);
        return ID.matcher(id).matches() ? id : null;
    }

    /**
     * @param file a file
     * @return its modification time in milliseconds, 0 if unknown
     */
    private static long modified(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }

    /**
     * @param name a theme name
     * @return it cut to {@link #MAX_NAME_LENGTH} characters
     */
    private static String limit(String name) {
        return name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH) : name;
    }

    /**
     * @param result an answer
     * @return it as JSON text
     */
    private static String answer(ObjectNode result) {
        return Json.mapper().writeValueAsString(result);
    }

    /**
     * @param status a status
     * @return an answer with it
     */
    private static ObjectNode status(String status) {
        ObjectNode result = Json.object();
        result.put("status", status);
        return result;
    }

    /**
     * @param message an error message
     * @return an error answer with it
     */
    private static ObjectNode error(String message) {
        ObjectNode result = status("error");
        result.put("message", message == null ? "Unknown error" : message);
        return result;
    }
}

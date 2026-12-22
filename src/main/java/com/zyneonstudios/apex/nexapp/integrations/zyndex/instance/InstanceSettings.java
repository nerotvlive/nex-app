package com.zyneonstudios.apex.nexapp.integrations.zyndex.instance;

import com.zyneonstudios.apex.nexapp.data.JsonStorage;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * The default settings of all instances, stored in {@code settings.instances.*} of the app settings. Every instance
 * can override each of these values for itself, see {@link LocalInstance#settings()}.
 *
 * <p>The fields are {@code fullscreen}, {@code width}, {@code height} (0 = game default), {@code memory} (maximum
 * memory in MB), {@code jvmArguments}, {@code environmentArguments}, {@code minimizeOnStart},
 * {@code restoreOnExit} and, for instances with a modpack, {@code backupBeforeUpdate} (copy the files an update changes
 * and put them back if it fails) and {@code restoreRemovedPackFiles} (pack files the user deleted come back with
 * updates). The folder for new instances is stored separately as {@code path}.
 */
public final class InstanceSettings {

    /** The names of all fields an instance can override. */
    public static final List<String> FIELDS = List.of("fullscreen", "width", "height", "memory", "jvmArguments",
            "environmentArguments", "minimizeOnStart", "restoreOnExit", "backupBeforeUpdate", "restoreRemovedPackFiles");

    /** The longest allowed text of an argument field. */
    private static final int MAX_TEXT = 2048;

    /** The highest allowed window size in pixels. */
    private static final int MAX_SIZE = 16384;

    /** The lowest and highest allowed maximum memory in MB. */
    private static final int MIN_MEMORY = 512;
    /** The most memory an instance may get, in MiB. */
    private static final int MAX_MEMORY = 262144;

    /** The prefix of all keys in the app settings. */
    private static final String PREFIX = "settings.instances.";

    /** The app settings. */
    private final JsonStorage settings;

    /**
     * @param settings the app settings
     */
    public InstanceSettings(JsonStorage settings) {
        this.settings = settings;
    }

    /**
     * @return the values a new or unchanged instance uses: the saved defaults, and for missing fields the built-in ones
     */
    public ObjectNode defaults() {
        ObjectNode values = fallbacks();
        for (String field : FIELDS) {
            JsonNode saved = settings.getNode(PREFIX + field);
            if (saved == null || saved.isNull()) {
                continue;
            }
            try {
                values.set(field, normalize(field, saved));
            } catch (IllegalArgumentException e) {
                continue;
            }
        }
        return values;
    }

    /**
     * @param overrides the values an instance changes, see {@link LocalInstance#settings()}
     * @return the values the instance uses: its own where it has one, the defaults otherwise
     */
    public ObjectNode effective(ObjectNode overrides) {
        ObjectNode values = defaults();
        for (String field : FIELDS) {
            JsonNode own = overrides.get(field);
            if (own == null || own.isNull()) {
                continue;
            }
            try {
                values.set(field, normalize(field, own));
            } catch (IllegalArgumentException e) {
                continue;
            }
        }
        return values;
    }

    /**
     * Changes a default value.
     *
     * @param field the name of the field
     * @param value the new value, {@code null} to use the built-in value again
     * @return {@code true} if the value was saved
     * @throws IllegalArgumentException if the field is unknown or the value is invalid
     */
    public boolean setDefault(String field, JsonNode value) {
        JsonNode normalized = normalize(field, value);
        if (normalized == null) {
            return settings.delete(PREFIX + field);
        }
        return settings.set(PREFIX + field, normalized);
    }

    /**
     * @param fallback the folder used when the user chose none or the chosen folder is gone
     * @return the folder for new instances
     */
    public Path root(Path fallback) {
        String saved = settings.getString(PREFIX + "path");
        if (saved == null || saved.isBlank()) {
            return fallback;
        }
        try {
            Path path = Path.of(saved);
            if (path.isAbsolute() && Files.isDirectory(path)) {
                return path;
            }
        } catch (RuntimeException e) {
            return fallback;
        }
        return fallback;
    }

    /**
     * @return the folder the user chose for new instances, {@code null} if none
     */
    public String chosenPath() {
        String saved = settings.getString(PREFIX + "path");
        if (saved == null || saved.isBlank()) {
            return null;
        }
        return saved;
    }

    /**
     * Saves the folder for new instances.
     *
     * @param path the folder, {@code null} to use the folder of the app again
     * @return {@code true} if the value was saved
     */
    public boolean setPath(Path path) {
        if (path == null) {
            return settings.delete(PREFIX + "path");
        }
        return settings.set(PREFIX + "path", path.toAbsolutePath().normalize().toString());
    }

    /**
     * @return the built-in default values
     */
    public static ObjectNode fallbacks() {
        ObjectNode values = Json.object();
        values.put("fullscreen", false);
        values.put("width", 0);
        values.put("height", 0);
        values.put("memory", 4096);
        values.put("jvmArguments", "");
        values.put("environmentArguments", "");
        values.put("minimizeOnStart", false);
        values.put("restoreOnExit", false);
        values.put("backupBeforeUpdate", true);
        values.put("restoreRemovedPackFiles", false);
        return values;
    }

    /**
     * Checks a value and brings it into its stored form.
     *
     * @param field the name of the field
     * @param value the value, {@code null} or a JSON null for "not set"
     * @return the value, {@code null} for "not set"
     * @throws IllegalArgumentException if the field is unknown or the value is invalid
     */
    public static JsonNode normalize(String field, JsonNode value) {
        if (!FIELDS.contains(field)) {
            throw new IllegalArgumentException("Unknown setting");
        }
        if (value == null || value.isNull()) {
            return null;
        }
        switch (field) {
            case "fullscreen", "minimizeOnStart", "restoreOnExit", "backupBeforeUpdate", "restoreRemovedPackFiles" -> {
                if (!value.isBoolean()) {
                    throw new IllegalArgumentException("Expected a boolean");
                }
                return value;
            }
            case "width", "height" -> {
                return requireInteger(value, 0, MAX_SIZE);
            }
            case "memory" -> {
                return requireInteger(value, MIN_MEMORY, MAX_MEMORY);
            }
            default -> {
                return requireText(value);
            }
        }
    }

    /**
     * @param value the value
     * @param min   the lowest allowed number
     * @param max   the highest allowed number
     * @return the value
     * @throws IllegalArgumentException if the value isn't an integer in the range
     */
    private static JsonNode requireInteger(JsonNode value, int min, int max) {
        if (!value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new IllegalArgumentException("Expected an integer");
        }
        int number = value.asInt();
        if (number < min || number > max) {
            throw new IllegalArgumentException("Number out of range");
        }
        return value;
    }

    /**
     * @param value the value
     * @return the stripped text as a JSON value
     * @throws IllegalArgumentException if the value isn't a single line of text of reasonable length
     */
    private static JsonNode requireText(JsonNode value) {
        if (!value.isString()) {
            throw new IllegalArgumentException("Expected text");
        }
        String text = value.asString().strip();
        if (text.length() > MAX_TEXT || text.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid text");
        }
        return Json.mapper().valueToTree(text);
    }
}

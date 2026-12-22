package com.zyneonstudios.apex.nexapp.integrations.imports;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.InstanceChanges;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Takes the values of a NEX App 3 instance over into an imported instance: summary, description, author, tags,
 * pictures, version and the settings that differed from the defaults.
 */
final class NexApp3Values {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("NexApp3Import");

    /** The largest file that is read. */
    private static final long MAX_FILE = 4L * 1024 * 1024;

    /** The longest summary. */
    private static final int MAX_SUMMARY = 256;

    /** The longest description. */
    private static final int MAX_DESCRIPTION = 100_000;

    /** The pictures of the NEX App 3 and the style fields they become. */
    private static final Map<String, String> PICTURES = Map.of("icon", "iconUrl", "logo", "logoUrl", "thumbnail", "thumbnailUrl", "background", "backgroundUrl");

    /** Not to be instantiated. */
    private NexApp3Values() {
    }

    /**
     * Takes the values over; values that don't fit are skipped and logged.
     *
     * @param instances the instances
     * @param instance  the imported instance
     * @param source    the game directory in the NEX App 3
     * @param editable  {@code false} for instances that stay linked to their modpack
     */
    static void apply(LocalInstances instances, LocalInstance instance, Path source, boolean editable) {
        JsonNode file = read(source.resolve(LauncherImports.NEX_APP_3_INSTANCE));
        JsonNode values = file == null ? Json.object() : file.has("instance") ? file.path("instance") : file;
        ObjectNode changes = changes(values);
        changes.put("editable", editable);
        try {
            instances.update(instance.id(), changes);
        } catch (IOException | IllegalArgumentException e) {
            LOGGER.warn("Some values of the NEX App 3 instance weren't taken over: " + e.getMessage());
        }
        JsonNode settings = read(source.resolve("zyneonSettings.json"));
        if (settings != null) {
            settings(settings.path("settings")).forEach((field, value) -> {
                try {
                    instances.setSetting(instance.id(), field, value);
                } catch (IllegalArgumentException e) {
                    LOGGER.debug("The setting " + field + " wasn't taken over: " + e.getMessage());
                }
            });
        }
    }

    /**
     * @param values the {@code instance} part of {@code zyneonInstance.json}
     * @return the changes for {@code instances.update}
     */
    static ObjectNode changes(JsonNode values) {
        JsonNode info = values.path("info");
        JsonNode meta = values.path("meta");
        ObjectNode changes = Json.object();
        String summary = info.path("summary").asString("").strip();
        if (!summary.isEmpty()) changes.put("summary", cut(summary, MAX_SUMMARY));
        String description = meta.path("description").asString(info.path("description").asString("")).strip();
        if (!description.isEmpty() && !description.equals(summary)) changes.put("description", cut(description, MAX_DESCRIPTION));
        String owner = info.path("author").asString("").strip();
        List<String> authors = texts(info.path("authors"));
        if (owner.isEmpty() && !authors.isEmpty()) owner = authors.getFirst();
        if (!owner.isEmpty()) changes.put("owner", cut(owner, MAX_SUMMARY));
        authors.remove(owner);
        if (!authors.isEmpty()) changes.set("contributors", array(authors));
        List<String> tags = texts(meta.path("tags"));
        if (!tags.isEmpty()) changes.set("additionalTags", array(tags));
        String version = info.path("version").asString("").strip();
        if (!version.isEmpty()) changes.put("version", cut(version, LocalInstances.MAX_LENGTH));
        ObjectNode style = Json.object();
        PICTURES.forEach((picture, field) -> {
            String url = values.path("resources").path(picture).asString("");
            if (url.startsWith("https://") && url.length() <= 1000 && InstanceChanges.STYLE_FIELDS.contains(field)) style.put(field, url);
        });
        if (!style.isEmpty()) changes.set("style", style);
        return changes;
    }

    /**
     * @param settings the {@code settings} part of {@code zyneonSettings.json}
     * @return the settings of the new instance by field
     */
    static Map<String, JsonNode> settings(JsonNode settings) {
        Map<String, JsonNode> result = new java.util.LinkedHashMap<>();
        if (settings.path("memory").isIntegralNumber()) result.put("memory", settings.path("memory"));
        if (settings.path("width").isIntegralNumber()) result.put("width", settings.path("width"));
        if (settings.path("height").isIntegralNumber()) result.put("height", settings.path("height"));
        if (settings.path("fullscreen").isBoolean()) result.put("fullscreen", settings.path("fullscreen"));
        List<String> jvm = texts(settings.path("jvmArgs"));
        if (!jvm.isEmpty()) result.put("jvmArguments", Json.mapper().valueToTree(String.join(" ", jvm)));
        List<String> environment = texts(settings.path("envArgs"));
        if (!environment.isEmpty()) result.put("environmentArguments", Json.mapper().valueToTree(String.join(" ", environment)));
        return result;
    }

    /**
     * @param array a JSON array
     * @return its texts without blank ones
     */
    private static List<String> texts(JsonNode array) {
        List<String> texts = new ArrayList<>();
        for (JsonNode value : array) {
            String text = value.asString("").strip();
            if (!text.isEmpty() && !texts.contains(text)) texts.add(text);
        }
        return texts;
    }

    /**
     * @param values texts
     * @return them as JSON array
     */
    private static ArrayNode array(List<String> values) {
        ArrayNode array = Json.array();
        values.forEach(array::add);
        return array;
    }

    /**
     * @param text a text
     * @param max  the longest allowed length
     * @return the text, cut to the length
     */
    private static String cut(String text, int max) {
        return text.length() > max ? text.substring(0, max) : text;
    }

    /**
     * @param file a JSON file
     * @return its content, {@code null} if it is missing, too large or broken
     */
    private static JsonNode read(Path file) {
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > MAX_FILE) return null;
            return Json.mapper().readTree(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}

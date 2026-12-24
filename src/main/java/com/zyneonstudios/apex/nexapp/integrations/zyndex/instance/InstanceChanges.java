package com.zyneonstudios.apex.nexapp.integrations.zyndex.instance;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.local.StoredInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceEnvironment;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceVersionType;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.net.MalformedURLException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Applies changes of the user to the {@value LocalInstances#INSTANCE_FILE} of an instance. The changes are a JSON
 * object: a field that is there is changed, {@code null} removes an optional value, fields that aren't there stay as
 * they are. Unknown fields and invalid values are refused, so nothing is half applied.
 *
 * <p>The fields are named like in {@code InstanceInfo}: {@code name}, {@code owner}, {@code contributors},
 * {@code summary}, {@code description}, {@code additionalTags}, {@code environment} and {@code hidden} change the
 * resource; {@code version}, {@code versionType}, {@code publisher}, {@code downloadUrl}, {@code minimumJavaVersion},
 * {@code archiveFormat}, {@code autoUpdate}, {@code editable}, {@code minecraftVersion}, {@code loader} and
 * {@code loaderVersion} change the version of the instance; {@code style} is an object with {@code iconUrl},
 * {@code logoUrl}, {@code thumbnailUrl} and {@code backgroundUrl}. The id is changed separately, it renames the game
 * directory, see {@link LocalInstances#rename}. For instances created in the app, the publisher of the version follows
 * the owner.
 */
public final class InstanceChanges {

    /** The longest text of a description, in characters. */
    public static final int MAX_DESCRIPTION_LENGTH = 100_000;

    /** The longest text of a short value like the owner or a tag, in characters. */
    public static final int MAX_TEXT_LENGTH = 256;

    /** The most entries of a list like the contributors or the tags. */
    public static final int MAX_LIST_SIZE = 100;

    /** The highest Java version that can be required. */
    private static final int MAX_JAVA_VERSION = 99;

    /** The fields that change the resource. */
    private static final Set<String> RESOURCE_FIELDS = Set.of("name", "owner", "contributors", "summary", "description",
            "additionalTags", "environment", "hidden", "style");

    /** The fields that change the version of the instance. */
    private static final Set<String> VERSION_FIELDS = Set.of("version", "versionType", "publisher", "downloadUrl",
            "minimumJavaVersion", "archiveFormat", "autoUpdate", "editable", "minecraftVersion", "loader", "loaderVersion");

    /** The pictures of the style, by field. */
    public static final List<String> STYLE_FIELDS = List.of("iconUrl", "logoUrl", "thumbnailUrl", "backgroundUrl");

    /** Not instantiable. */
    private InstanceChanges() {
    }

    /**
     * Applies changes to the content of an instance file.
     *
     * @param resource the resource object of the file, changed in place
     * @param changes  the changes
     * @return {@code true} if the game has to be installed again because the Minecraft version or the mod loader changed
     * @throws IllegalArgumentException if a field is unknown or a value is invalid; nothing is changed then
     */
    public static boolean apply(ObjectNode resource, JsonNode changes) {
        if (!(changes instanceof ObjectNode values)) {
            throw new IllegalArgumentException("The changes must be an object");
        }
        if (!(resource.get("latestVersion") instanceof ObjectNode originalVersion)) {
            throw new IllegalArgumentException("The instance has no version");
        }
        for (String field : values.propertyNames()) {
            if (!RESOURCE_FIELDS.contains(field) && !VERSION_FIELDS.contains(field)) {
                throw new IllegalArgumentException("Unknown field " + field);
            }
        }

        ObjectNode changed = resource.deepCopy();
        ObjectNode version = (ObjectNode) changed.get("latestVersion");
        String gameBefore = Json.mapper().writeValueAsString(game(originalVersion));

        for (Map.Entry<String, JsonNode> entry : values.properties()) {
            String field = entry.getKey();
            JsonNode value = entry.getValue();
            switch (field) {
                case "name" -> changed.put("title", requiredName(value));
                case "owner", "summary" -> setText(changed, field, value, MAX_TEXT_LENGTH);
                case "description" -> setText(changed, field, value, MAX_DESCRIPTION_LENGTH);
                case "contributors", "additionalTags" -> changed.set(field, textList(field, value));
                case "environment" -> setEnum(changed, field, value, ZyndexResourceEnvironment.class);
                case "hidden" -> changed.put(field, bool(field, value));
                case "style" -> changed.set(field, style(changed.get("style"), value));
                case "version" -> version.put(field, requiredText(field, value, LocalInstances.MAX_LENGTH));
                case "versionType" -> {
                    if (value == null || value.isNull()) {
                        throw new IllegalArgumentException("versionType is required");
                    }
                    setEnum(version, field, value, ZyndexResourceVersionType.class);
                }
                case "publisher", "archiveFormat" -> setText(version, field, value, MAX_TEXT_LENGTH);
                case "downloadUrl" -> setUrl(version, field, value);
                case "minimumJavaVersion" -> setJavaVersion(version, value);
                case "autoUpdate", "editable" -> version.put(field, bool(field, value));
                case "minecraftVersion" -> version.putArray("gameVersions").add(requiredText(field, value, MAX_TEXT_LENGTH));
                case "loader" -> setLoader(version, value);
                case "loaderVersion" -> {
                }
                default -> throw new IllegalArgumentException("Unknown field " + field);
            }
        }
        if (values.has("owner") && StoredInstance.ORIGIN.equals(changed.path("origin").asString(null))) {
            JsonNode owner = changed.get("owner");
            if (owner == null) {
                version.remove("publisher");
            } else {
                version.set("publisher", owner);
            }
        }
        if (values.has("loaderVersion")) {
            setLoaderVersion(version, values.get("loaderVersion"));
        } else if (values.has("loader")) {
            version.putObject("modLoaderVersions");
        }

        boolean reinstall = !gameBefore.equals(Json.mapper().writeValueAsString(game(version)));
        if (reinstall) {
            version.remove("installedVersion");
        }
        resource.removeAll();
        resource.setAll(changed);
        return reinstall;
    }

    /**
     * @param version the version object of an instance
     * @return the values that decide what is installed: Minecraft version, mod loaders and their versions
     */
    private static ObjectNode game(ObjectNode version) {
        ObjectNode game = Json.object();
        game.set("gameVersions", version.get("gameVersions"));
        game.set("modLoaders", version.get("modLoaders"));
        game.set("modLoaderVersions", version.get("modLoaderVersions"));
        return game;
    }

    /**
     * @param value the new name
     * @return the name without control characters and direction marks, see {@link LocalInstances#cleanText}
     * @throws IllegalArgumentException if it is missing, too long or nothing is left after cleaning
     */
    private static String requiredName(JsonNode value) {
        String text = LocalInstances.cleanText(requiredText("name", value, LocalInstances.MAX_LENGTH), LocalInstances.MAX_LENGTH);
        if (text.isEmpty()) {
            throw new IllegalArgumentException("name is required");
        }
        return text;
    }

    /**
     * @param field     the name of the field, for the error
     * @param value     the value
     * @param maxLength the longest allowed text
     * @return the trimmed text
     * @throws IllegalArgumentException if the value isn't a text, is blank or too long
     */
    private static String requiredText(String field, JsonNode value, int maxLength) {
        String text = text(field, value, maxLength);
        if (text == null) {
            throw new IllegalArgumentException(field + " is required");
        }
        return text;
    }

    /**
     * @param field     the name of the field, for the error
     * @param value     the value
     * @param maxLength the longest allowed text
     * @return the trimmed text, {@code null} for {@code null} or a blank text
     * @throws IllegalArgumentException if the value isn't a text or is too long
     */
    private static String text(String field, JsonNode value, int maxLength) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isString()) {
            throw new IllegalArgumentException(field + " must be a text");
        }
        String text = value.asString().strip();
        if (text.length() > maxLength) {
            throw new IllegalArgumentException(field + " is too long");
        }
        return text.isEmpty() ? null : text;
    }

    /**
     * Sets or removes an optional text.
     *
     * @param target    the object to change
     * @param field     the field
     * @param value     the value, {@code null} or blank to remove it
     * @param maxLength the longest allowed text
     */
    private static void setText(ObjectNode target, String field, JsonNode value, int maxLength) {
        String text = text(field, value, maxLength);
        if (text == null) {
            target.remove(field);
        } else {
            target.put(field, text);
        }
    }

    /**
     * @param field the name of the field, for the error
     * @param value a list of texts, {@code null} for an empty list
     * @return the trimmed texts without blank and repeated entries
     * @throws IllegalArgumentException if the value isn't a list of texts or too long
     */
    private static ArrayNode textList(String field, JsonNode value) {
        ArrayNode list = Json.array();
        if (value == null || value.isNull()) {
            return list;
        }
        if (!value.isArray() || value.size() > MAX_LIST_SIZE) {
            throw new IllegalArgumentException(field + " must be a list of at most " + MAX_LIST_SIZE + " texts");
        }
        List<String> seen = new ArrayList<>();
        for (JsonNode entry : value) {
            String text = text(field, entry, MAX_TEXT_LENGTH);
            if (text != null && !seen.contains(text)) {
                seen.add(text);
                list.add(text);
            }
        }
        return list;
    }

    /**
     * Sets or removes an enum value, stored by its name.
     *
     * @param target the object to change
     * @param field  the field
     * @param value  the name, {@code null} to remove it
     * @param type   the enum
     * @param <E>    the enum
     */
    private static <E extends Enum<E>> void setEnum(ObjectNode target, String field, JsonNode value, Class<E> type) {
        if (value == null || value.isNull()) {
            target.remove(field);
            return;
        }
        if (!value.isString()) {
            throw new IllegalArgumentException(field + " must be a text");
        }
        try {
            target.put(field, Enum.valueOf(type, value.asString().toUpperCase(Locale.ROOT)).name());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown " + field + " " + value.asString());
        }
    }

    /**
     * @param field the name of the field, for the error
     * @param value the value
     * @return the value as a boolean
     * @throws IllegalArgumentException if the value isn't a boolean
     */
    private static boolean bool(String field, JsonNode value) {
        if (value == null || !value.isBoolean()) {
            throw new IllegalArgumentException(field + " must be true or false");
        }
        return value.asBoolean();
    }

    /**
     * @param field the name of the field, for the error
     * @param value an address, {@code null} or blank for none
     * @return the address, {@code null} for none
     * @throws IllegalArgumentException if the address isn't an absolute {@code http} or {@code https} address
     */
    static String url(String field, JsonNode value) {
        String text = text(field, value, 2048);
        if (text == null) {
            return null;
        }
        try {
            URI uri = URI.create(text);
            String scheme = uri.getScheme();
            if (scheme == null || uri.getHost() == null
                    || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
                throw new IllegalArgumentException(field + " must be an http or https address");
            }
            uri.toURL();
        } catch (IllegalArgumentException | MalformedURLException e) {
            throw new IllegalArgumentException(field + " must be an http or https address");
        }
        return text;
    }

    /**
     * Sets or removes an address.
     *
     * @param target the object to change
     * @param field  the field
     * @param value  the address, {@code null} or blank to remove it
     */
    private static void setUrl(ObjectNode target, String field, JsonNode value) {
        String url = url(field, value);
        if (url == null) {
            target.remove(field);
        } else {
            target.put(field, url);
        }
    }

    /**
     * @param current the style of the resource, may be missing
     * @param value   the changes of the style: an object with some of {@link #STYLE_FIELDS}, {@code null} to remove all
     * @return the new style, {@code null} if it has no pictures any more
     */
    private static JsonNode style(JsonNode current, JsonNode value) {
        ObjectNode style = current instanceof ObjectNode object ? object.deepCopy() : Json.object();
        if (value == null || value.isNull()) {
            return Json.mapper().nullNode();
        }
        if (!(value instanceof ObjectNode changes)) {
            throw new IllegalArgumentException("style must be an object");
        }
        for (Map.Entry<String, JsonNode> entry : changes.properties()) {
            if (!STYLE_FIELDS.contains(entry.getKey())) {
                throw new IllegalArgumentException("Unknown style field " + entry.getKey());
            }
            setUrl(style, entry.getKey(), entry.getValue());
        }
        for (String field : STYLE_FIELDS) {
            if (style.get(field) != null && style.get(field).isNull()) {
                style.remove(field);
            }
        }
        return style.isEmpty() ? Json.mapper().nullNode() : style;
    }

    /**
     * Sets or removes the Java version the instance needs at least.
     *
     * @param version the version object
     * @param value   the major version, {@code null} to remove it
     */
    private static void setJavaVersion(ObjectNode version, JsonNode value) {
        if (value == null || value.isNull()) {
            version.remove("minimumJavaVersion");
            return;
        }
        if (!value.isIntegralNumber() || value.asInt() < 1 || value.asInt() > MAX_JAVA_VERSION) {
            throw new IllegalArgumentException("minimumJavaVersion must be a number from 1 to " + MAX_JAVA_VERSION);
        }
        version.put("minimumJavaVersion", value.asInt());
    }

    /**
     * Sets the mod loader, it becomes the only one of the instance.
     *
     * @param version the version object
     * @param value   the name of the loader, see {@link ModLoader}
     */
    private static void setLoader(ObjectNode version, JsonNode value) {
        if (value == null || !value.isString()) {
            throw new IllegalArgumentException("loader must be a text");
        }
        ModLoader loader;
        try {
            loader = ModLoader.valueOf(value.asString().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown loader " + value.asString());
        }
        version.putArray("modLoaders").add(loader.name().toLowerCase(Locale.ROOT));
    }

    /**
     * Sets or removes the version of the mod loader, under the first mod loader of the instance.
     *
     * @param version the version object
     * @param value   the loader version, {@code null} or blank for the recommended one
     */
    private static void setLoaderVersion(ObjectNode version, JsonNode value) {
        String loaderVersion = text("loaderVersion", value, MAX_TEXT_LENGTH);
        String loader = version.path("modLoaders").path(0).asString("vanilla");
        ObjectNode versions = version.putObject("modLoaderVersions");
        if (loaderVersion != null && !loader.equals("vanilla")) {
            versions.put(loader, loaderVersion);
        }
    }
}

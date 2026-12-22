package com.zyneonstudios.apex.nexapp.minecraft;

import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Null safe access to JSON trees and reading and writing JSON files.
 */
final class Nodes {

    /** Only static methods. */
    private Nodes() {
    }

    /**
     * @param node the parent, may be {@code null}
     * @param key  the property
     * @return the text value or {@code null} if it is missing, empty or no text
     */
    static String text(JsonNode node, String key) {
        JsonNode value = node == null ? null : node.get(key);
        if (value == null || !value.isString()) return null;
        String text = value.stringValue();
        return text == null || text.isEmpty() ? null : text;
    }

    /**
     * @param node     the parent, may be {@code null}
     * @param key      the property
     * @param fallback the value if the property is missing or no number
     * @return the number
     */
    static long number(JsonNode node, String key, long fallback) {
        JsonNode value = node == null ? null : node.get(key);
        return value != null && value.isNumber() ? value.asLong() : fallback;
    }

    /**
     * @param node the parent, may be {@code null}
     * @param key  the property
     * @return {@code true} only if the property is the boolean {@code true}
     */
    static boolean flag(JsonNode node, String key) {
        JsonNode value = node == null ? null : node.get(key);
        return value != null && value.isBoolean() && value.asBoolean();
    }

    /**
     * @param node the parent, may be {@code null}
     * @param key  the property
     * @return the elements of the array, empty if it is missing or no array
     */
    static List<JsonNode> array(JsonNode node, String key) {
        JsonNode value = node == null ? null : node.get(key);
        if (value == null || !value.isArray()) return List.of();
        List<JsonNode> list = new ArrayList<>(value.size());
        for (JsonNode element : value) list.add(element);
        return list;
    }

    /**
     * @param text JSON text
     * @param source where the text came from, for error messages
     * @return the parsed tree
     * @throws IOException if the text is no valid JSON
     */
    static JsonNode parse(String text, String source) throws IOException {
        try {
            return Json.mapper().readTree(text);
        } catch (JacksonException e) {
            throw new IOException("Invalid JSON from " + source + ": " + e.getMessage(), e);
        }
    }

    /**
     * @param in     a stream with JSON
     * @param source where the stream came from, for error messages
     * @return the parsed tree
     * @throws IOException if the stream can't be read or is no valid JSON
     */
    static JsonNode parse(InputStream in, String source) throws IOException {
        try (in) {
            return Json.mapper().readTree(in);
        } catch (JacksonException e) {
            throw new IOException("Invalid JSON in " + source + ": " + e.getMessage(), e);
        }
    }

    /**
     * @param file a JSON file
     * @return the parsed tree
     * @throws IOException if the file can't be read or is no valid JSON
     */
    static JsonNode read(Path file) throws IOException {
        return parse(Files.newInputStream(file), file.toString());
    }

    /**
     * Writes a JSON file and creates its directory.
     *
     * @param file the target file
     * @param node the content
     * @throws IOException if the file can't be written
     */
    static void write(Path file, JsonNode node) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, Json.mapper().writerWithDefaultPrettyPrinter().writeValueAsString(node));
    }
}

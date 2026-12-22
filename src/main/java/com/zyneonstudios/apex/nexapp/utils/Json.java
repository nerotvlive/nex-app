package com.zyneonstudios.apex.nexapp.utils;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;

/**
 * Central access to the Jackson {@link ObjectMapper} used by the whole application.
 * <p>
 * The same mapper instance is shared by the IPC commands, the storages, the webview bridges and the
 * integrations, so every part of NEX App serializes JSON the same way.
 */
public final class Json {

    /** The shared mapper. */
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Only static methods. */
    private Json() {
    }

    /**
     * @return the shared, thread-safe object mapper
     */
    public static ObjectMapper mapper() {
        return MAPPER;
    }

    /**
     * @return a new, empty JSON object
     */
    public static ObjectNode object() {
        return MAPPER.createObjectNode();
    }

    /**
     * @return a new, empty JSON array
     */
    public static ArrayNode array() {
        return MAPPER.createArrayNode();
    }

    /**
     * Reads the arguments of a webview binding, which arrive as a JSON array.
     *
     * @param args the JSON array
     * @return the arguments, an empty list if they couldn't be read
     */
    public static List<?> arguments(String args) {
        if (args == null || args.isBlank()) return List.of();
        try {
            List<?> list = MAPPER.readValue(args, List.class);
            return list != null ? list : List.of();
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    /**
     * @param arguments the arguments of a webview binding
     * @param index     the position
     * @return the argument as text, {@code null} if it is missing or {@code null}
     */
    public static String argument(List<?> arguments, int index) {
        if (arguments.size() <= index) return null;
        Object value = arguments.get(index);
        return value == null ? null : value.toString();
    }
}

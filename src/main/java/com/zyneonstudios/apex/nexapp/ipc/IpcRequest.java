package com.zyneonstudios.apex.nexapp.ipc;

import com.zyneonstudios.apex.nexapp.utils.Json;
import com.zyneonstudios.apex.nexapp.window.WebviewWindow;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.NullNode;

/**
 * One call of an {@link IpcHandler}: the command, its JSON payload and the window that sent it. The typed accessors
 * reject invalid input with an {@link IpcException} of status {@code 400}.
 *
 * @param command the command name, for example {@code downloads.control}
 * @param payload the payload, {@link NullNode} if the page sent none
 * @param window  the window that sent the command, {@code null} if the backend called it itself
 */
public record IpcRequest(String command, JsonNode payload, WebviewWindow window) {

    /**
     * Creates a request and replaces a missing payload with {@link NullNode}.
     *
     * @param command the command name
     * @param payload the payload, may be {@code null}
     * @param window  the window that sent the command, may be {@code null}
     */
    public IpcRequest {
        if (payload == null) {
            payload = NullNode.getInstance();
        }
    }

    /**
     * Reads the whole payload as an object of the given type.
     *
     * @param type the type, for example a record
     * @param <T>  the type
     * @return the payload as object
     * @throws IpcException if the payload doesn't match the type
     */
    public <T> T payload(Class<T> type) {
        try {
            T value = Json.mapper().treeToValue(payload, type);
            if (value == null) {
                throw IpcException.badRequest("Missing payload");
            }
            return value;
        } catch (JacksonException | IllegalArgumentException e) {
            throw IpcException.badRequest("Invalid payload");
        }
    }

    /**
     * @param name the name of a field of the payload object
     * @return the field, {@code null} if it is missing or JSON {@code null}
     */
    public JsonNode field(String name) {
        JsonNode value = payload.get(name);
        if (value == null || value.isNull()) {
            return null;
        }
        return value;
    }

    /**
     * @param name the name of a field of the payload object
     * @return the field as text, {@code null} if it is missing or JSON {@code null}
     * @throws IpcException if the field is no text
     */
    public String string(String name) {
        JsonNode value = field(name);
        if (value == null) {
            return null;
        }
        if (!value.isString()) {
            throw IpcException.badRequest("Field " + name + " has to be a string");
        }
        return value.asString();
    }

    /**
     * @param name     the name of a field of the payload object
     * @param fallback the value if the field is missing
     * @return the field as boolean
     * @throws IpcException if the field is no boolean
     */
    public boolean bool(String name, boolean fallback) {
        JsonNode value = field(name);
        if (value == null) {
            return fallback;
        }
        if (!value.isBoolean()) {
            throw IpcException.badRequest("Field " + name + " has to be a boolean");
        }
        return value.asBoolean();
    }

    /**
     * @param name     the name of a field of the payload object
     * @param fallback the value if the field is missing
     * @return the field as int
     * @throws IpcException if the field is no integer in the range of {@code int}
     */
    public int integer(String name, int fallback) {
        JsonNode value = field(name);
        if (value == null) {
            return fallback;
        }
        if (!value.isIntegralNumber() || !value.canConvertToInt()) {
            throw IpcException.badRequest("Field " + name + " has to be an integer");
        }
        return value.asInt();
    }

    /**
     * @param name the name of a field of the payload object
     * @return the field as int
     * @throws IpcException if the field is missing or no integer in the range of {@code int}
     */
    public int requireInteger(String name) {
        if (field(name) == null) {
            throw IpcException.badRequest("Missing field " + name);
        }
        return integer(name, 0);
    }
}

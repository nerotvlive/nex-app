package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.ipc.IpcException;
import com.zyneonstudios.apex.nexapp.ipc.IpcRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Http;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The CurseForge commands {@code curseforge.categories} and {@code curseforge.search}. The app calls the CurseForge
 * API itself, so the API key never reaches the page. The payload is a flat object of query parameters.
 */
public final class CurseforgeCommands {

    /** The logger of the CurseForge integration. */
    private static final Logger LOGGER = Logger.get("CurseForge");

    /** The base URL of the CurseForge API. */
    private static final String API_URL = "https://api.curseforge.com/v1";

    /** The game id of Minecraft at CurseForge. */
    private static final int MINECRAFT_GAME_ID = 432;

    /** The allowed names of query parameters. */
    private static final Pattern PARAMETER = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,63}");

    /** The API key of the build, empty without one. */
    private static volatile String apiKey = "";

    /** Not instantiable. */
    private CurseforgeCommands() {
    }

    /**
     * Sets the API key used for authorized requests.
     *
     * @param key the key, {@code null} for none
     */
    public static void setApiKey(String key) {
        if (key == null) {
            apiKey = "";
        } else {
            apiKey = key;
        }
    }

    /**
     * Registers the commands.
     *
     * @param router the router
     */
    static void register(IpcRouter router) {
        router.register("curseforge.categories", CurseforgeCommands::categories);
        router.register("curseforge.search", CurseforgeCommands::search);
    }

    /**
     * @param request the payload may contain extra query parameters
     * @return the {@code data} array of the categories
     */
    private static JsonNode categories(IpcRequest request) {
        JsonNode response = send("/categories?gameId=" + MINECRAFT_GAME_ID + query(request), false);
        JsonNode data = response.get("data");
        if (data == null || !data.isArray()) {
            throw IpcException.internal("Invalid CurseForge response");
        }
        return data;
    }

    /**
     * @param request the payload contains the search parameters of the CurseForge API
     * @return the response of the CurseForge API
     */
    private static JsonNode search(IpcRequest request) {
        return send("/mods/search?gameId=" + MINECRAFT_GAME_ID + query(request), true);
    }

    /**
     * Builds query parameters from the payload. Only scalar values with simple names are used.
     *
     * @param request the request
     * @return the parameters, each starting with {@code &}, an empty string without any
     */
    private static String query(IpcRequest request) {
        JsonNode payload = request.payload();
        if (payload.isNull() || payload.isMissingNode()) {
            return "";
        }
        if (!payload.isObject()) {
            throw IpcException.badRequest("Parameters have to be an object");
        }
        StringBuilder query = new StringBuilder();
        for (Map.Entry<String, JsonNode> entry : payload.properties()) {
            String name = entry.getKey();
            JsonNode value = entry.getValue();
            if (!PARAMETER.matcher(name).matches() || !value.isValueNode() || value.isNull()) {
                throw IpcException.badRequest("Invalid parameter " + name);
            }
            query.append('&').append(name).append('=').append(URLEncoder.encode(value.asString(), StandardCharsets.UTF_8));
        }
        return query.toString();
    }

    /**
     * Calls the CurseForge API.
     *
     * @param path      the path with query below {@link #API_URL}
     * @param authorize {@code true} to send the API key
     * @return the JSON response
     * @throws IpcException with status {@code 502} if the request failed
     */
    private static JsonNode send(String path, boolean authorize) {
        try {
            HttpRequest.Builder request = Http.request(API_URL + path)
                    .timeout(Duration.ofSeconds(15))
                    .header("Accept", "application/json")
                    .GET();
            if (authorize) {
                request.header("x-api-key", apiKey);
            }
            HttpResponse<String> response = Http.client().send(request.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IOException("API request failed with status code " + response.statusCode());
            }
            return Json.mapper().readTree(response.body());
        } catch (IOException | JacksonException e) {
            LOGGER.warn("Failed to execute CurseForge API request: " + e.getMessage());
            throw new IpcException(502, "CurseForge request failed");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IpcException(502, "CurseForge request interrupted");
        }
    }
}

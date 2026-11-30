package com.zyneonstudios.apex.nexapp.server.controller;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Http;
import com.zyneonstudios.apex.nexapp.utils.Json;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Proxies the CurseForge API, so the API key never reaches the frontend.
 */
@RestController
@RequestMapping("/api/curseforge")
public class CurseforgeController {

    private static final Logger LOGGER = Logger.get("CurseForge");

    private static final String API_URL = "https://api.curseforge.com/v1";
    private static final int MINECRAFT_GAME_ID = 432;

    private static volatile String apiKey = "";

    /**
     * Sets the CurseForge API key used for authorized requests.
     *
     * @param key the API key, {@code null} disables authorized requests
     */
    public static void setApiKey(String key) {
        apiKey = key == null ? "" : key;
    }

    /**
     * Forwards an arbitrary request. Not mapped yet.
     *
     * @param request the request
     * @return the CurseForge response
     */
    public ObjectNode redirect(HttpServletRequest request) {
        String path = request.getServletPath().replaceFirst("/api/curseforge", "");
        if (request.getQueryString() != null) path += "?" + request.getQueryString();
        return sendRequest(path, true);
    }

    /**
     * @param request the request, its query is forwarded
     * @return the Minecraft categories
     */
    @GetMapping({"/categories", "/categories/", "/category", "/category/"})
    public ArrayNode getCategories(HttpServletRequest request) {
        String query = "?gameId=" + MINECRAFT_GAME_ID;
        if (request.getQueryString() != null) query += "&" + request.getQueryString();
        ObjectNode response = sendRequest("/categories" + query, false);
        if (response.get("data") instanceof ArrayNode data) return data;
        ArrayNode error = Json.array();
        error.add(response);
        return error;
    }

    /**
     * @param request the request, its query is forwarded
     * @return the search results
     */
    @GetMapping("/search")
    public ObjectNode search(HttpServletRequest request) {
        String query = request.getQueryString() != null ? "&" + request.getQueryString() : "";
        return sendRequest("/mods/search?gameId=" + MINECRAFT_GAME_ID + query, true);
    }

    private static ObjectNode sendRequest(String path, boolean authorize) {
        String url;
        if (path.toLowerCase().startsWith("https://")) url = path;
        else if (path.toLowerCase().startsWith("http://")) url = path.replaceFirst("http://", "https://");
        else url = API_URL + path;
        String response = request(url, authorize);
        if (response == null) return ApiController.error("500", "Failed to send request");
        try {
            return Json.mapper().readValue(response, ObjectNode.class);
        } catch (Exception e) {
            return ApiController.error("500", "Invalid response: " + e.getMessage());
        }
    }

    private static String request(String url, boolean authorize) {
        try {
            HttpRequest.Builder request = Http.request(url).timeout(Duration.ofSeconds(15)).header("Accept", "application/json").GET();
            if (authorize) request.header("x-api-key", apiKey);
            HttpResponse<String> response = Http.client().send(request.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 200 && response.statusCode() < 300) return response.body();
            throw new IOException("API request failed with status code: " + response.statusCode() + " | response: " + response.body());
        } catch (Exception e) {
            LOGGER.warn("Failed to execute CurseForge API request: " + e.getMessage());
            return null;
        }
    }
}

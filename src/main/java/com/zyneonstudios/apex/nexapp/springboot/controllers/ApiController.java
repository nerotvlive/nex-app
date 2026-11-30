package com.zyneonstudios.apex.nexapp.springboot.controllers;

import com.zyneonstudios.apex.nexapp.Main;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class ApiController {

    private static final ObjectMapper objectMapper = new ObjectMapper();

    @GetMapping({"/status", "/state","/status/", "/state/", "/", ""})
    public Map<String, Object> getStatus() {
        return Map.of(
                "service", "NEX App API by Zyneon Apex, a Zyneon Studios Division",
                "status", "online",
                "dev", Main.isDev(),
                "system", Map.of(
                        "os", Map.of(
                                "name", System.getProperty("os.name"),
                                "version", System.getProperty("os.version"),
                                "arch", System.getProperty("os.arch")
                        )
                ),
                "version", Map.of(
                        "number", Main.getNEXApp().getVersion(),
                        "build", Main.getNEXApp().getVersionBuild(),
                        "latest", Main.getNEXApp().getVersionLatest(),
                        "name", Main.getNEXApp().getVersionName(),
                        "type", Main.getNEXApp().getVersionType(),
                        "update", Main.getNEXApp().isUpdateAvailable()
                ),
                "scheme", "2026.11"
        );
    }

    @GetMapping("**")
    public ObjectNode getNotFound(HttpServletRequest request) {
        return error("404", "Not found...",request);
    }

    public static ObjectNode error(String errorId, String errorMessage) {
        ObjectNode error = objectMapper.createObjectNode();
        error.put("status", "error");
        error.put("errorId", errorId);
        error.put("errorMessage", errorMessage);
        return error;
    }

    public static ObjectNode error(String errorId, String errorMessage, HttpServletRequest request) {
        ObjectNode error = error(errorId, errorMessage);
        error.put("queryString", request.getQueryString());
        error.put("absolutePath", request.getServletPath());
        return error;
    }

    public static ObjectMapper getObjectMapper() {
        return objectMapper;
    }

    public static ObjectNode fromUrl(String url) {
        ObjectNode cleanRoot = null;
        try {
            try (HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build()) {

                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(Duration.ofSeconds(10))
                        .header("Accept", "application/json")
                        .GET()
                        .build();

                HttpResponse<InputStream> response = client.send(
                        request,
                        HttpResponse.BodyHandlers.ofInputStream()
                );

                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    throw new IOException("HTTP " + response.statusCode() + " from " + url);
                }

                try (InputStream body = response.body()) {
                    JsonNode tree = ApiController.getObjectMapper().readTree(body);
                    if (!(tree instanceof ObjectNode objectNode)) {
                        throw new IOException("Expected ObjectNode root, got: " + tree.getNodeType());
                    }
                    cleanRoot = objectNode;
                }
            }
        } catch (Exception e) {
            System.err.println("Failed to get ObjectNode from URL \""+url+"\": " + e.getMessage());
        }
        return cleanRoot;
    }
}
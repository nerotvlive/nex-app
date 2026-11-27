package com.zyneonstudios.apex.nexapp.springboot.controllers;

import com.zyneonstudios.apex.nexapp.Main;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

@RestController
@RequestMapping({"/api/notifications","/api/notification"})
public class NotificationController {

    private static ObjectNode notificationsRoot = offlineNotificationRoot("No connection attempt tried");

    @GetMapping({"","/"})
    public ObjectNode getNotifications() {
        return getNotificationsRoot();
    }

    @GetMapping({"/fetch","/fetch/"})
    public ObjectNode fetchNotifications() {
        return fetchNotificationsRoot();
    }

    public static ObjectNode fetchNotificationsRoot() {
        String url = "https://zyneonapex.github.io/nex-repository/data/notifications/";

        ObjectNode cleanRoot = null;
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
        } catch (Exception e) {
            System.err.println("Failed to fetch notifications: " + e.getMessage());
            cleanRoot = offlineNotificationRoot(e.getMessage());
        }

        if(Main.isDev()) {
            cleanRoot.get("warnings").asArray().add(devModeWarning());
        }

        notificationsRoot = cleanRoot;
        return notificationsRoot;
    }

    public static ObjectNode getNotificationsRoot() {
        return notificationsRoot;
    }

    private static ObjectNode offlineNotificationRoot(String errorMessage) {
        ObjectNode root = ApiController.getObjectMapper().createObjectNode();
        root.putPOJO("announcements", ApiController.getObjectMapper().createArrayNode());
        root.putPOJO("news", ApiController.getObjectMapper().createArrayNode());
        root.putPOJO("warnings", ApiController.getObjectMapper().createArrayNode());

        ArrayNode errors = ApiController.getObjectMapper().createArrayNode();
        ObjectNode error = ApiController.getObjectMapper().createObjectNode();
        long timestamp = System.currentTimeMillis();
        error.put("header", "Failed to fetch notifications");
        error.put("text", errorMessage);
        error.put("footer", "Please try again later or restart the application");
        error.put("timestamp", timestamp);
        error.put("type", "offline");
        error.put("dismissable", false);
        error.put("id", "offline-"+timestamp+"-"+UUID.randomUUID());
        errors.add(error);

        root.putPOJO("errors", errors);
        root.put("scheme", "26.11.27");
        return root;
    }

    private static ObjectNode devModeWarning() {
        ObjectNode warning = ApiController.getObjectMapper().createObjectNode();
        long timestamp = System.currentTimeMillis();
        warning.put("header", "Dev mode active");
        warning.put("text", "The NEX App development mode is active, this enabled some extended and experimental features. Also expect some bugs and issues.");
        warning.put("footer", "Restart the app without the debug flag to disable");
        warning.put("timestamp", timestamp);
        warning.put("type", "offline");
        warning.put("dismissable", true);
        warning.put("id", "dev-mode-enabled-"+timestamp+"-"+UUID.randomUUID());
        return warning;
    }

    private static ObjectNode dummyNotification() {
        ObjectNode warning = ApiController.getObjectMapper().createObjectNode();
        long timestamp = System.currentTimeMillis();
        warning.put("header", "Dummy notification");
        warning.put("text", UUID.randomUUID().toString());
        warning.put("footer", timestamp);
        warning.put("timestamp", timestamp);
        warning.put("type", "offline");
        warning.put("dismissable", true);
        warning.put("id", timestamp+"-"+UUID.randomUUID());
        return warning;
    }
}
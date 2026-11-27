package com.zyneonstudios.apex.nexapp.springboot.controllers;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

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

        ObjectNode cleanRoot = ApiController.fromUrl(url);
        if(cleanRoot==null) {
            cleanRoot = offlineNotificationRoot("An error occurred");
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
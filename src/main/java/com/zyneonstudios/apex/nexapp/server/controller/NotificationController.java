package com.zyneonstudios.apex.nexapp.server.controller;

import com.zyneonstudios.apex.nexapp.utils.Http;
import com.zyneonstudios.apex.nexapp.utils.Json;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.UUID;

/**
 * Serves the notifications (announcements, news, warnings and errors) shown in the notification panel.
 * <p>
 * The notifications are loaded from the NEX repository. If that fails, a single offline error is served instead.
 */
@RestController
@RequestMapping({"/api/notifications", "/api/notification"})
public class NotificationController {

    /** Location of the notifications. */
    public static final String NOTIFICATIONS_URL = "https://zyneonapex.github.io/nex-repository/data/notifications/";

    private static volatile ObjectNode notificationsRoot = offlineNotificationRoot("No connection attempt tried");

    /**
     * @return the last loaded notifications
     */
    @GetMapping({"", "/"})
    public ObjectNode getNotifications() {
        return getNotificationsRoot();
    }

    /**
     * Loads the notifications again.
     *
     * @return the loaded notifications or an offline error
     */
    @GetMapping({"/fetch", "/fetch/"})
    public ObjectNode fetchNotifications() {
        return fetchNotificationsRoot();
    }

    /**
     * Loads the notifications from the NEX repository.
     *
     * @return the loaded notifications or an offline error if they couldn't be loaded
     */
    public static ObjectNode fetchNotificationsRoot() {
        ObjectNode root = Http.getJson(NOTIFICATIONS_URL);
        notificationsRoot = root != null ? root : offlineNotificationRoot("An error occurred");
        return notificationsRoot;
    }

    /**
     * @return the last loaded notifications
     */
    public static ObjectNode getNotificationsRoot() {
        return notificationsRoot;
    }

    private static ObjectNode offlineNotificationRoot(String errorMessage) {
        ObjectNode root = Json.object();
        root.set("announcements", Json.array());
        root.set("news", Json.array());
        root.set("warnings", Json.array());

        long timestamp = System.currentTimeMillis();
        ArrayNode errors = Json.array();
        errors.addObject()
                .put("header", "Failed to fetch notifications")
                .put("text", errorMessage)
                .put("footer", "Please try again later or restart the application")
                .put("timestamp", timestamp)
                .put("type", "offline")
                .put("dismissable", false)
                .put("id", "offline-" + timestamp + "-" + UUID.randomUUID());
        root.set("errors", errors);
        root.put("scheme", "26.11.27");
        return root;
    }
}

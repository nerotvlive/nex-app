package com.zyneonstudios.apex.nexapp.server.controller;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.notifications.NotificationService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.node.ObjectNode;

/**
 * Serves the notifications (announcements, news, warnings and errors) shown in the notification panel, see
 * {@link NotificationService}. Every notification has an {@code expires} stamp, errors of the running session have
 * the type {@code log}.
 */
@RestController
@RequestMapping({"/api/notifications", "/api/notification"})
public class NotificationController {

    /**
     * @return the current notifications without contacting the server
     */
    @GetMapping({"", "/"})
    public ObjectNode getNotifications() {
        return service().snapshot();
    }

    /**
     * Loads the notifications from the server again.
     *
     * @return the current notifications
     */
    @PostMapping({"/fetch", "/fetch/"})
    public ObjectNode fetchNotifications() {
        return service().refresh();
    }

    private static NotificationService service() {
        NotificationService service = Main.getNEXApp() == null ? null : Main.getNEXApp().getNotifications();
        if (service == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Notifications are not ready");
        return service;
    }
}

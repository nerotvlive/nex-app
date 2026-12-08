package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.ipc.IpcException;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.notifications.NotificationService;

/**
 * The commands {@code notifications.get} (cached notifications) and {@code notifications.fetch} (loads them again from
 * the metadata server).
 */
public final class NotificationCommands {

    /** Not instantiable. */
    private NotificationCommands() {
    }

    /**
     * Registers the commands.
     *
     * @param router the router
     */
    static void register(IpcRouter router) {
        router.register("notifications.get", _ -> service().snapshot());
        router.register("notifications.fetch", _ -> service().refresh());
    }

    /**
     * @return the notification service
     * @throws IpcException with status {@code 503} if it isn't ready
     */
    private static NotificationService service() {
        NotificationService service = Main.getNEXApp() == null ? null : Main.getNEXApp().getNotifications();
        if (service == null) {
            throw IpcException.unavailable("Notifications are not ready");
        }
        return service;
    }
}

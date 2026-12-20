package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.ipc.IpcException;
import com.zyneonstudios.apex.nexapp.ipc.IpcRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.shortcuts.DesktopShortcuts;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;

import java.io.IOException;
import java.util.Locale;

/**
 * The commands of the skin editor shortcuts: {@code shortcuts.status}, {@code shortcuts.create} and
 * {@code shortcuts.remove}. The payload of the last two contains {@code place}: {@code startMenu} or {@code desktop}.
 */
public final class ShortcutCommands {

    /** The logger of the shortcut commands. */
    private static final Logger LOGGER = Logger.get("Shortcuts");

    /** Not instantiable. */
    private ShortcutCommands() {
    }

    /**
     * Which shortcuts of the skin editor exist.
     *
     * @param supported {@code true} if this installation can have shortcuts (not in development builds and Flatpak)
     * @param system    the operating system: {@code windows}, {@code macos}, {@code linux} or {@code other}
     * @param startMenu {@code true} if the start menu entry exists
     * @param desktop   {@code true} if the desktop shortcut exists
     */
    public record ShortcutStatus(boolean supported, String system, boolean startMenu, boolean desktop) {
    }

    /**
     * Registers the commands.
     *
     * @param router the router
     */
    static void register(IpcRouter router) {
        router.register("shortcuts.status", _ -> status());
        router.register("shortcuts.create", request -> change(request, true));
        router.register("shortcuts.remove", request -> change(request, false));
    }

    /**
     * @return which shortcuts exist
     */
    private static ShortcutStatus status() {
        DesktopShortcuts shortcuts = DesktopShortcuts.forRunningApp();
        return new ShortcutStatus(shortcuts.supported(), OperatingSystem.current().name().toLowerCase(Locale.ROOT),
                shortcuts.exists(DesktopShortcuts.Place.START_MENU), shortcuts.exists(DesktopShortcuts.Place.DESKTOP));
    }

    /**
     * Creates or removes a shortcut.
     *
     * @param request the payload contains {@code place}
     * @param create  {@code true} to create it, {@code false} to remove it
     * @return which shortcuts exist afterwards
     * @throws IpcException with status {@code 400} for an unknown place, {@code 422} if this installation can't have
     *                      shortcuts and {@code 500} if the shortcut can't be written or deleted
     */
    private static ShortcutStatus change(IpcRequest request, boolean create) {
        DesktopShortcuts.Place place = switch (String.valueOf(request.string("place"))) {
            case "startMenu" -> DesktopShortcuts.Place.START_MENU;
            case "desktop" -> DesktopShortcuts.Place.DESKTOP;
            default -> throw IpcException.badRequest("Unknown place");
        };
        DesktopShortcuts shortcuts = DesktopShortcuts.forRunningApp();
        if (create && !shortcuts.supported()) {
            throw IpcException.unprocessable("This installation can't have shortcuts");
        }
        try {
            if (create) {
                shortcuts.create(place);
            } else {
                shortcuts.remove(place);
            }
        } catch (IOException e) {
            LOGGER.warn("Could not change the shortcut: " + e.getMessage());
            throw IpcException.internal("Couldn't change the shortcut");
        }
        return status();
    }
}

package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.app.NEXApp;
import com.zyneonstudios.apex.nexapp.integrations.discord.DiscordPresence;
import com.zyneonstudios.apex.nexapp.ipc.IpcRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;

/**
 * The commands of the Discord Rich Presence: {@code discord.status} tells whether it is available and what it shares,
 * {@code discord.setEnabled} and {@code discord.setOptions} change that, {@code discord.page} and
 * {@code discord.clearPage} report the page of the calling window and {@code discord.texts} sends the texts in the
 * language of the app. Without a Discord application id the reports are ignored.
 */
final class DiscordCommands {

    /** The longest text a page may report, Discord cuts lines at 128 characters anyway. */
    private static final int MAX_TEXT = 256;

    /**
     * Only static methods.
     */
    private DiscordCommands() {
    }

    /**
     * What the settings show.
     *
     * @param available {@code true} if this build has a Discord application id
     * @param enabled   {@code true} if the presence is switched on
     * @param options   what may be shared, {@code null} if it isn't available
     */
    record Status(boolean available, boolean enabled, DiscordPresence.Options options) {
    }

    /**
     * Registers the commands.
     *
     * @param router the router
     */
    static void register(IpcRouter router) {
        router.register("discord.status", _ -> status());
        router.register("discord.setEnabled", DiscordCommands::setEnabled);
        router.register("discord.setOptions", DiscordCommands::setOptions);
        router.register("discord.page", DiscordCommands::page);
        router.register("discord.clearPage", DiscordCommands::clearPage);
        router.register("discord.texts", DiscordCommands::texts);
    }

    /**
     * @return whether the presence is available and what it shares
     */
    private static Status status() {
        NEXApp app = Main.getNEXApp();
        DiscordPresence presence = app.getDiscordPresence();
        return new Status(presence != null, app.isDiscordRichPresenceEnabled(), presence == null ? null : presence.options());
    }

    /**
     * @param request the payload contains {@code enabled}
     * @return the new status
     */
    private static Status setEnabled(IpcRequest request) {
        Main.getNEXApp().setDiscordRichPresenceEnabled(request.bool("enabled", false));
        return status();
    }

    /**
     * @param request the payload contains {@code showPage}, {@code showGame} and {@code showTime}
     * @return the new status
     */
    private static Status setOptions(IpcRequest request) {
        DiscordPresence presence = Main.getNEXApp().getDiscordPresence();
        if (presence != null) {
            DiscordPresence.Options current = presence.options();
            presence.setOptions(new DiscordPresence.Options(request.bool("showPage", current.showPage()),
                    request.bool("showGame", current.showGame()), request.bool("showTime", current.showTime())));
        }
        return status();
    }

    /**
     * @param request the payload contains the {@code details} and optionally the {@code state} of the page
     * @return {@code null}
     */
    private static Object page(IpcRequest request) {
        DiscordPresence presence = Main.getNEXApp().getDiscordPresence();
        if (presence != null && request.window() != null) {
            presence.setPage(request.window().getId(), text(request, "details"), text(request, "state"));
        }
        return null;
    }

    /**
     * @param request the calling window
     * @return {@code null}
     */
    private static Object clearPage(IpcRequest request) {
        DiscordPresence presence = Main.getNEXApp().getDiscordPresence();
        if (presence != null && request.window() != null) presence.clearPage(request.window().getId());
        return null;
    }

    /**
     * @param request the payload contains {@code idle}, {@code playing}, {@code playingHidden} and {@code gameState}
     * @return {@code null}
     */
    private static Object texts(IpcRequest request) {
        DiscordPresence presence = Main.getNEXApp().getDiscordPresence();
        if (presence != null) {
            presence.setTexts(new DiscordPresence.Texts(text(request, "idle"), text(request, "playing"),
                    text(request, "playingHidden"), text(request, "gameState")));
        }
        return null;
    }

    /**
     * @param request a request
     * @param name    the name of a text field
     * @return the text, cut to {@link #MAX_TEXT} characters, {@code null} if it is missing
     */
    private static String text(IpcRequest request, String name) {
        String value = request.string(name);
        if (value == null) return null;
        return value.length() > MAX_TEXT ? value.substring(0, MAX_TEXT) : value;
    }
}

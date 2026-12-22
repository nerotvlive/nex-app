package com.zyneonstudios.apex.nexapp.integrations.discord;

import com.zyneonstudios.apex.nexapp.data.JsonStorage;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What NEX App shows in Discord: the game the user plays or, without a game, the page of the window the user used
 * last.
 * <p>
 * The pages report themselves with {@link #setPage}, the windows forget theirs with {@link #clearPage} when they close.
 * The instance runner reports games with {@link #gameStarted} and {@link #gameEnded}; the newest game wins. The texts
 * come from the frontend in the language of the app ({@link #setTexts}). What is shared can be chosen in the settings
 * ({@link Options}). Every change builds the activity again and hands it to {@link DiscordRichPresence}, which sends it
 * at most every few seconds.
 */
public final class DiscordPresence {

    /** The settings path of the option that shows the page of the app. */
    public static final String SHOW_PAGE_SETTING = "settings.discord.showPage";

    /** The settings path of the option that shows the name of the played instance. */
    public static final String SHOW_GAME_SETTING = "settings.discord.showGame";

    /** The settings path of the option that shows the elapsed time. */
    public static final String SHOW_TIME_SETTING = "settings.discord.showTime";

    /** The image key of the app icon in the Discord application. */
    private static final String APP_ICON = "icon";

    /** The longest text Discord accepts in a line. */
    private static final int MAX_TEXT = 128;

    /**
     * What may be shown in Discord.
     *
     * @param showPage {@code true} to show the page of the app, otherwise only that NEX App is open
     * @param showGame {@code true} to show the name and version of the played instance, otherwise only "Minecraft"
     * @param showTime {@code true} to show how long the app is open or the game runs
     */
    public record Options(boolean showPage, boolean showGame, boolean showTime) {
    }

    /**
     * The texts of the presence in the language of the app. {@code {name}}, {@code {version}} and {@code {loader}} are
     * filled in.
     *
     * @param idle          the first line without game and without page, for example "In NEX App"
     * @param playing       the first line while a game runs, for example "Plays {name}"
     * @param playingHidden the first line while a game runs and its name isn't shown, for example "Plays Minecraft"
     * @param gameState     the second line while a game runs, for example "{version} · {loader}"
     */
    public record Texts(String idle, String playing, String playingHidden, String gameState) {

        /** The texts until the frontend sends its own. */
        public static final Texts ENGLISH = new Texts("In NEX App", "Playing {name}", "Playing Minecraft", "Minecraft {version} · {loader}");
    }

    /**
     * What a window shows.
     *
     * @param details the first line, for example the name of the page
     * @param state   the second line, for example the name of the instance, {@code null} for none
     */
    private record Page(String details, String state) {
    }

    /**
     * A running game.
     *
     * @param id       the id of the instance
     * @param name     the name of the instance or of its modpack
     * @param version  the Minecraft version
     * @param loader   the mod loader as people read it
     * @param imageUrl the https address of the icon of the modpack, {@code null} for the app icon
     * @param started  when the game started
     */
    public record Game(String id, String name, String version, String loader, String imageUrl, Instant started) {
    }

    /** Sends the activity to Discord. */
    private final DiscordRichPresence presence;

    /** Keeps the options. */
    private final JsonStorage settings;

    /** The name and version of the app, the tooltip of the app icon. */
    private final String appLabel;

    /** When the app started, the elapsed time without a game. */
    private final Instant appStarted = Instant.now();

    /** The pages of the windows, the window used last at the end. */
    private final LinkedHashMap<String, Page> pages = new LinkedHashMap<>();

    /** The running games, the newest at the end. */
    private final LinkedHashMap<String, Game> games = new LinkedHashMap<>();

    /** The texts in the language of the app. */
    private Texts texts = Texts.ENGLISH;

    /**
     * @param presence sends the activity to Discord
     * @param settings keeps the options, missing ones are switched on
     * @param appLabel the name and version of the app
     */
    public DiscordPresence(DiscordRichPresence presence, JsonStorage settings, String appLabel) {
        this.presence = presence;
        this.settings = settings;
        this.appLabel = appLabel;
        settings.ensure(SHOW_PAGE_SETTING, true);
        settings.ensure(SHOW_GAME_SETTING, true);
        settings.ensure(SHOW_TIME_SETTING, true);
        update();
    }

    /**
     * @return what may be shown in Discord
     */
    public Options options() {
        return new Options(settings.getBool(SHOW_PAGE_SETTING), settings.getBool(SHOW_GAME_SETTING), settings.getBool(SHOW_TIME_SETTING));
    }

    /**
     * Stores what may be shown and shows the activity with it.
     *
     * @param options what may be shown in Discord
     */
    public void setOptions(Options options) {
        settings.set(SHOW_PAGE_SETTING, options.showPage());
        settings.set(SHOW_GAME_SETTING, options.showGame());
        settings.set(SHOW_TIME_SETTING, options.showTime());
        update();
    }

    /**
     * @param texts the texts in the language of the app, blank ones keep the English text
     */
    public synchronized void setTexts(Texts texts) {
        this.texts = new Texts(or(texts.idle(), Texts.ENGLISH.idle()), or(texts.playing(), Texts.ENGLISH.playing()),
                or(texts.playingHidden(), Texts.ENGLISH.playingHidden()), or(texts.gameState(), Texts.ENGLISH.gameState()));
        update();
    }

    /**
     * Shows the page of a window; the window becomes the one used last.
     *
     * @param window  the id of the window
     * @param details the first line, for example the name of the page
     * @param state   the second line, for example the name of the instance, {@code null} for none
     */
    public synchronized void setPage(String window, String details, String state) {
        pages.remove(window);
        pages.put(window, new Page(limit(details), limit(state)));
        update();
    }

    /**
     * Forgets the page of a window that closes, the window used before is shown again.
     *
     * @param window the id of the window
     */
    public synchronized void clearPage(String window) {
        if (pages.remove(window) != null) update();
    }

    /**
     * @param game a game that started
     */
    public synchronized void gameStarted(Game game) {
        games.remove(game.id());
        games.put(game.id(), game);
        update();
    }

    /**
     * @param id the id of an instance whose last game ended
     */
    public synchronized void gameEnded(String id) {
        if (games.remove(id) != null) update();
    }

    /**
     * Builds the activity from the newest game or the page used last and hands it on.
     */
    private synchronized void update() {
        Options options = options();
        DiscordActivity.Builder builder = DiscordActivity.builder();
        Game game = last(games);
        if (game != null) {
            if (options.showGame()) {
                builder.details(limit(fill(texts.playing(), game))).state(limit(fill(texts.gameState(), game)));
                if (game.imageUrl() != null) {
                    builder.largeImage(game.imageUrl(), limit(game.name())).smallImage(APP_ICON, appLabel);
                } else {
                    builder.largeImage(APP_ICON, appLabel);
                }
            } else {
                builder.details(limit(texts.playingHidden())).largeImage(APP_ICON, appLabel);
            }
            if (options.showTime()) builder.start(game.started());
        } else {
            Page page = options.showPage() ? last(pages) : null;
            if (page != null && page.details() != null) {
                builder.details(page.details()).state(page.state());
            } else {
                builder.details(limit(texts.idle()));
            }
            builder.largeImage(APP_ICON, appLabel);
            if (options.showTime()) builder.start(appStarted);
        }
        presence.setActivity(builder.build());
    }

    /**
     * @param template a text with {@code {name}}, {@code {version}} and {@code {loader}}
     * @param game     the game
     * @return the text with the values of the game
     */
    private static String fill(String template, Game game) {
        return template.replace("{name}", game.name()).replace("{version}", game.version()).replace("{loader}", game.loader());
    }

    /**
     * @param text  a text, may be {@code null}
     * @param other the text used if it is blank
     * @return the text, the other one if it is blank
     */
    private static String or(String text, String other) {
        return text == null || text.isBlank() ? other : text;
    }

    /**
     * @param text a text, may be {@code null}
     * @return the text, trimmed and cut to what Discord accepts, {@code null} if it is blank
     */
    private static String limit(String text) {
        if (text == null || text.isBlank()) return null;
        String trimmed = text.strip();
        if (trimmed.length() < 2) trimmed = trimmed + " ";
        return trimmed.length() <= MAX_TEXT ? trimmed : trimmed.substring(0, MAX_TEXT - 1) + "…";
    }

    /**
     * @param map a map in insertion order
     * @param <T> the type of the values
     * @return its last value, {@code null} if it is empty
     */
    private static <T> T last(Map<String, T> map) {
        List<T> values = new ArrayList<>(map.values());
        return values.isEmpty() ? null : values.getLast();
    }

    /**
     * @param loader the name of a mod loader, for example {@code FABRIC}
     * @return the name as people read it, for example {@code Fabric}
     */
    public static String loaderName(String loader) {
        return switch (loader.toUpperCase(Locale.ROOT)) {
            case "VANILLA" -> "Vanilla";
            case "FABRIC" -> "Fabric";
            case "QUILT" -> "Quilt";
            case "FORGE" -> "Forge";
            case "NEOFORGE" -> "NeoForge";
            default -> loader;
        };
    }
}

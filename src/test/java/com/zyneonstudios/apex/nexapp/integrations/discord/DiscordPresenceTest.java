package com.zyneonstudios.apex.nexapp.integrations.discord;

import com.zyneonstudios.apex.nexapp.data.JsonStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Checks what the Discord presence shows for pages, windows, games and options. */
class DiscordPresenceTest {

    /** A temporary folder for the settings. */
    @TempDir
    Path folder;

    /**
     * The window used last is shown, a closed window gives way to the one before; a game wins over every page.
     */
    @Test
    void showsTheGameOrTheLastPage() {
        DiscordRichPresence rich = new DiscordRichPresence("1");
        DiscordPresence presence = new DiscordPresence(rich, new JsonStorage(folder.resolve("settings.json").toFile()), "NEX App");
        assertEquals("In NEX App", rich.activity().details());

        presence.setPage("main", "In the library", "Fabulously Optimized");
        presence.setPage("skineditor", "Editing a skin", null);
        assertEquals("Editing a skin", rich.activity().details());
        presence.clearPage("skineditor");
        assertEquals("In the library", rich.activity().details());
        assertEquals("Fabulously Optimized", rich.activity().state());

        presence.gameStarted(new DiscordPresence.Game("fo", "Fabulously Optimized", "1.21.4", "Fabric", "https://example.com/i.png", Instant.now()));
        assertEquals("Playing Fabulously Optimized", rich.activity().details());
        assertEquals("Minecraft 1.21.4 · Fabric", rich.activity().state());
        assertEquals("https://example.com/i.png", rich.activity().largeImage());
        presence.gameEnded("fo");
        assertEquals("In the library", rich.activity().details());
    }

    /**
     * The options hide the page, the game and the time.
     */
    @Test
    void followsTheOptions() {
        DiscordRichPresence rich = new DiscordRichPresence("1");
        DiscordPresence presence = new DiscordPresence(rich, new JsonStorage(folder.resolve("settings.json").toFile()), "NEX App");
        presence.setTexts(new DiscordPresence.Texts("In der NEX App", "Spielt {name}", "Spielt Minecraft", null));
        presence.setPage("main", "In der Bibliothek", "Geheim");
        assertNotNull(rich.activity().start());

        presence.setOptions(new DiscordPresence.Options(false, false, false));
        assertEquals("In der NEX App", rich.activity().details());
        assertNull(rich.activity().state());
        assertNull(rich.activity().start());

        presence.gameStarted(new DiscordPresence.Game("x", "Geheim", "1.21.4", "Vanilla", null, Instant.now()));
        assertEquals("Spielt Minecraft", rich.activity().details());
        assertNull(rich.activity().state());
    }
}

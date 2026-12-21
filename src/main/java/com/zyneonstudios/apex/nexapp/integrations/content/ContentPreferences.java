package com.zyneonstudios.apex.nexapp.integrations.content;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.core.JacksonException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The platform each content file of an instance is followed on (updates, versions, the badge), kept in
 * {@code .nex/content.json} in the game directory. Files without an entry follow Modrinth if it knows them, else
 * CurseForge.
 */
public final class ContentPreferences {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("ContentPreferences");

    /**
     * The stored file.
     *
     * @param sources the platform by SHA-1
     */
    private record Stored(Map<String, String> sources) {
    }

    /** The file. */
    private final Path file;

    /** The platform by SHA-1. */
    private final Map<String, String> sources = new LinkedHashMap<>();

    /**
     * Loads the preferences of a game directory; a missing or broken file gives none.
     *
     * @param directory the game directory
     */
    public ContentPreferences(Path directory) {
        this.file = directory.resolve(".nex").resolve("content.json");
        if (!Files.isRegularFile(file)) return;
        try {
            Stored stored = Json.mapper().readValue(file.toFile(), Stored.class);
            if (stored.sources() != null) sources.putAll(stored.sources());
        } catch (JacksonException | IllegalArgumentException e) {
            LOGGER.warn("The content preferences are broken and start empty: " + e.getMessage());
        }
    }

    /**
     * @param sha1 a hash
     * @return the platform chosen for it, {@code null} if none was chosen
     */
    public synchronized String source(String sha1) {
        return sources.get(sha1);
    }

    /**
     * @param sha1   a hash
     * @param source the platform to follow it on
     */
    public synchronized void source(String sha1, String source) {
        sources.put(sha1, source);
    }

    /**
     * Writes the preferences.
     *
     * @throws IOException if the file can't be written
     */
    public void save() throws IOException {
        Stored copy;
        synchronized (this) {
            copy = new Stored(new LinkedHashMap<>(sources));
        }
        Files.createDirectories(file.getParent());
        Path temporary = file.resolveSibling("content.json.tmp");
        try {
            Json.mapper().writeValue(temporary.toFile(), copy);
        } catch (JacksonException e) {
            throw new IOException("Couldn't write the content preferences", e);
        }
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
    }
}

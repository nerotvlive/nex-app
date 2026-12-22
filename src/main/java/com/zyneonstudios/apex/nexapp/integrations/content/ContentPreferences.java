package com.zyneonstudios.apex.nexapp.integrations.content;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.core.JacksonException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The platform each content file of an instance is followed on (updates, versions, the badge), kept in
 * {@code .nex/content.json} in the game directory. Files without an entry follow the default platform of the instance
 * (the platform of the modpack it was installed from) if it knows them, else Modrinth, else CurseForge.
 */
public final class ContentPreferences {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("ContentPreferences");

    /**
     * The stored file.
     *
     * @param sources       the platform by SHA-1
     * @param defaultSource the platform for files without an entry, {@code null} for none
     */
    private record Stored(Map<String, String> sources, String defaultSource) {
    }

    /** The file. */
    private final Path file;

    /** The platform by SHA-1. */
    private final Map<String, String> sources = new LinkedHashMap<>();

    /** The platform for files without an entry, {@code null} for none. */
    private String defaultSource;

    /**
     * Loads the preferences of a game directory; a missing or broken file gives none.
     *
     * @param directory the game directory
     */
    public ContentPreferences(Path directory) {
        this.file = directory.resolve(LocalInstances.DATA_FOLDER).resolve("content.json");
        if (!Files.isRegularFile(file)) return;
        try {
            Stored stored = Json.mapper().readValue(file.toFile(), Stored.class);
            if (stored.sources() != null) stored.sources().forEach((sha1, source) -> sources.put(sha1.toLowerCase(Locale.ROOT), source));
            defaultSource = stored.defaultSource();
        } catch (JacksonException | IllegalArgumentException e) {
            LOGGER.warn("The content preferences are broken and start empty: " + e.getMessage());
        }
    }

    /**
     * @param sha1 a hash
     * @return the platform chosen for it, else the default platform, {@code null} if there is neither
     */
    public synchronized String source(String sha1) {
        String chosen = sources.get(sha1.toLowerCase(Locale.ROOT));
        return chosen != null ? chosen : defaultSource;
    }

    /**
     * @param source the platform for files without an entry, {@code null} for none
     */
    public synchronized void defaultSource(String source) {
        defaultSource = source;
    }

    /**
     * @param sha1   a hash
     * @param source the platform to follow it on
     */
    public synchronized void source(String sha1, String source) {
        sources.put(sha1.toLowerCase(Locale.ROOT), source);
    }

    /**
     * Writes the preferences.
     *
     * @throws IOException if the file can't be written
     */
    public void save() throws IOException {
        Stored copy;
        synchronized (this) {
            copy = new Stored(new LinkedHashMap<>(sources), defaultSource);
        }
        LocalInstances.dataFolder(file.getParent().getParent());
        Path temporary = file.resolveSibling("content.json.tmp");
        try {
            Json.mapper().writeValue(temporary.toFile(), copy);
        } catch (JacksonException e) {
            throw new IOException("Couldn't write the content preferences", e);
        }
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
    }
}

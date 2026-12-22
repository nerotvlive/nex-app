package com.zyneonstudios.apex.nexapp.integrations.nex;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.regex.Pattern;

/**
 * The Zyndex 2 indexes the user added as search sources, kept in a JSON file. NEX itself is built in and not part of
 * the list.
 */
public final class ZyndexSources {

    /** The prefix of the ids of added sources; their packs are linked with this id as source. */
    public static final String PREFIX = "zyndex-";

    /** The most sources that can be added. */
    static final int MAX_SOURCES = 32;

    /** The longest name of a source. */
    static final int MAX_NAME = 32;

    /** A color as {@code #rrggbb}. */
    private static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{6}");

    /** The logger. */
    private static final Logger LOGGER = Logger.get("ZyndexSources");

    /**
     * An added index.
     *
     * @param id    the id, {@value #PREFIX} and eight hex digits
     * @param name  the name the search shows
     * @param color the color of the badge as {@code #rrggbb}
     * @param url   the address of its {@code index.json}
     */
    public record Source(String id, String name, String color, String url) {
    }

    /** The file the list is kept in. */
    private final Path file;

    /** The folder the readers keep their files in, {@code null} for memory only. */
    private final Path cache;

    /** Creates the reader of an address; the second value is the cache folder. */
    private final BiFunction<String, Path, RemoteZyndex> readers;

    /** The added sources, in the order they were added. */
    private final List<Source> sources = new ArrayList<>();

    /** The readers by source id. */
    private final Map<String, RemoteZyndex> opened = new ConcurrentHashMap<>();

    /**
     * @param file  the file the list is kept in
     * @param cache the folder the readers keep their files in, {@code null} for memory only
     */
    public ZyndexSources(Path file, Path cache) {
        this(file, cache, RemoteZyndex::new);
    }

    /**
     * @param file    the file the list is kept in
     * @param cache   the folder the readers keep their files in, {@code null} for memory only
     * @param readers creates the reader of an address
     */
    ZyndexSources(Path file, Path cache, BiFunction<String, Path, RemoteZyndex> readers) {
        this.file = file;
        this.cache = cache;
        this.readers = readers;
        load();
    }

    /**
     * @param id a source id
     * @return {@code true} if it is the id of an added index
     */
    public static boolean isAdded(String id) {
        return id != null && id.startsWith(PREFIX);
    }

    /**
     * @return the added sources
     */
    public synchronized List<Source> list() {
        return List.copyOf(sources);
    }

    /**
     * @param id a source id
     * @return the source, {@code null} if there is none with this id
     */
    public synchronized Source get(String id) {
        return sources.stream().filter(source -> source.id().equals(id)).findFirst().orElse(null);
    }

    /**
     * @param id a source id
     * @return the reader of the source, {@code null} if there is none with this id
     */
    public RemoteZyndex reader(String id) {
        Source source = get(id);
        if (source == null) return null;
        return opened.computeIfAbsent(id, _ -> readers.apply(source.url(), cache));
    }

    /**
     * Adds an index after loading it once.
     *
     * @param name      the name, {@code null} or blank for the title of the index
     * @param color     the color as {@code #rrggbb}
     * @param url       the address of {@code index.json}
     * @param forbidden addresses that can't be added, for example the one of NEX
     * @return the new source
     * @throws IllegalArgumentException if a value is invalid, the address is known or the list is full
     * @throws IOException if the index can't be loaded or isn't in the Zyndex 2 format
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public Source add(String name, String color, String url, List<String> forbidden) throws IOException, InterruptedException {
        if (color == null || !COLOR.matcher(color).matches()) throw new IllegalArgumentException("Invalid color");
        String address = RemoteZyndex.secure(url == null ? "" : url.strip());
        synchronized (this) {
            if (sources.size() >= MAX_SOURCES) throw new IllegalArgumentException("Too many sources");
            if (forbidden.contains(address) || sources.stream().anyMatch(source -> source.url().equals(address))) {
                throw new IllegalArgumentException("The index was added already");
            }
        }
        RemoteZyndex reader = readers.apply(address, cache);
        String title = reader.index(true).path("title").asString("");
        String chosen = name == null || name.isBlank() ? title : name.strip();
        if (chosen.isBlank()) chosen = "Zyndex";
        if (chosen.length() > MAX_NAME) chosen = chosen.substring(0, MAX_NAME);
        Source source;
        synchronized (this) {
            source = new Source(PREFIX + newId(), chosen, color.toLowerCase(java.util.Locale.ROOT), address);
            sources.add(source);
            save();
        }
        opened.put(source.id(), reader);
        return source;
    }

    /**
     * Changes the name and color of a source.
     *
     * @param id    the source
     * @param name  the new name
     * @param color the new color as {@code #rrggbb}
     * @return the changed source, {@code null} if there is none with this id
     * @throws IllegalArgumentException if a value is invalid
     */
    public synchronized Source change(String id, String name, String color) {
        if (name == null || name.isBlank() || name.strip().length() > MAX_NAME) throw new IllegalArgumentException("Invalid name");
        if (color == null || !COLOR.matcher(color).matches()) throw new IllegalArgumentException("Invalid color");
        for (int i = 0; i < sources.size(); i++) {
            Source source = sources.get(i);
            if (source.id().equals(id)) {
                Source changed = new Source(id, name.strip(), color.toLowerCase(java.util.Locale.ROOT), source.url());
                sources.set(i, changed);
                save();
                return changed;
            }
        }
        return null;
    }

    /**
     * @param id a source
     * @return {@code true} if it was removed
     */
    public synchronized boolean remove(String id) {
        boolean removed = sources.removeIf(source -> source.id().equals(id));
        if (removed) {
            opened.remove(id);
            save();
        }
        return removed;
    }

    /**
     * @return eight random hex digits that no source uses yet
     */
    private String newId() {
        SecureRandom random = new SecureRandom();
        while (true) {
            byte[] bytes = new byte[4];
            random.nextBytes(bytes);
            String id = HexFormat.of().formatHex(bytes);
            if (get(PREFIX + id) == null) return id;
        }
    }

    /**
     * Reads the list; a broken file is logged and ignored.
     */
    private void load() {
        if (!Files.isRegularFile(file)) return;
        try {
            List<Source> stored = Json.mapper().readValue(file.toFile(), new TypeReference<List<Source>>() {
            });
            for (Source source : stored) {
                if (source == null || !isAdded(source.id()) || source.url() == null) continue;
                try {
                    RemoteZyndex.secure(source.url());
                    sources.add(source);
                } catch (IllegalArgumentException e) {
                    LOGGER.warn("Skipped the search source " + source.id() + ": " + e.getMessage());
                }
            }
        } catch (JacksonException e) {
            LOGGER.warn("The search sources couldn't be read: " + e.getMessage());
        }
    }

    /**
     * Writes the list; failures are logged.
     */
    private void save() {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Json.mapper().writeValue(temporary.toFile(), sources);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | JacksonException e) {
            LOGGER.warn("The search sources couldn't be saved: " + e.getMessage());
        }
    }
}

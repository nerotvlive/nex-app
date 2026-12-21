package com.zyneonstudios.apex.nexapp.integrations.content;

import com.zyneonstudios.apex.nexapp.integrations.curseforge.CurseforgeFingerprint;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.core.JacksonException;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What is known about content files, kept in {@code <app>/cache/content/}: the hashes of files (so a file is only read
 * again when its size or modification time changes), what Modrinth or CurseForge know about a hash, what a file says
 * about itself ({@link LocalMetadata}, icons as {@code icons/<sha1>.png}) and the last update checks. Shared by all
 * instances, so the same mod in two instances is only looked up once.
 */
public final class ContentCache {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("ContentCache");

    /** How long a hash nobody knows is not asked for again, in milliseconds. */
    public static final long UNKNOWN_TTL = 24L * 60 * 60 * 1000;

    /** How long a known hash is not asked for again, in milliseconds. */
    public static final long KNOWN_TTL = 7L * 24 * 60 * 60 * 1000;

    /** How long the result of an update check is used, in milliseconds. */
    public static final long UPDATE_TTL = 6L * 60 * 60 * 1000;

    /**
     * The hashes of a file at a point of time.
     *
     * @param size     the size in bytes
     * @param modified the modification time in milliseconds
     * @param sha1     the SHA-1 as lower case hex
     * @param murmur   the CurseForge fingerprint, {@code null} until it is needed
     */
    public record Hashes(long size, long modified, String sha1, Long murmur) {
    }

    /**
     * What a platform knows about a hash. Without {@code source} nobody knows it.
     *
     * @param source        {@code modrinth}, {@code curseforge} or {@code null}
     * @param projectId     the project
     * @param versionId     the version (Modrinth) or file (CurseForge)
     * @param title         the name of the project
     * @param slug          the slug of the project
     * @param versionNumber the version as people read it
     * @param authors       the authors, the owner first
     * @param iconUrl       the icon, {@code null} without one
     * @param url           the page of the project
     * @param published     when the version was published, ISO text, {@code null} if unknown
     * @param checked       when this was looked up, in milliseconds
     */
    public record Identity(String source, String projectId, String versionId, String title, String slug,
                           String versionNumber, List<String> authors, String iconUrl, String url, String published,
                           long checked) {
    }

    /**
     * What a file says about itself, without the icon bytes.
     *
     * @param name        the name
     * @param version     the version
     * @param authors     the authors
     * @param description the description
     * @param icon        {@code true} if {@code icons/<sha1>.png} exists
     */
    public record Meta(String name, String version, List<String> authors, String description, boolean icon) {
    }

    /**
     * A newer version found by an update check, or none.
     *
     * @param versionId     the newer version, {@code null} if the file is up to date
     * @param versionNumber the newer version as people read it
     * @param checked       when it was checked, in milliseconds
     */
    public record Update(String versionId, String versionNumber, long checked) {
    }

    /**
     * The stored file.
     *
     * @param hashes     hashes by absolute path
     * @param identities what Modrinth knows, by SHA-1
     * @param curseforge what CurseForge knows, by SHA-1
     * @param metadata   local metadata by SHA-1
     * @param updates    update checks by {@link #updateKey}
     */
    private record Stored(Map<String, Hashes> hashes, Map<String, Identity> identities, Map<String, Identity> curseforge,
                          Map<String, Meta> metadata, Map<String, Update> updates) {
    }

    /** The folder of the cache. */
    private final Path directory;

    /** Hashes by absolute path. */
    private final Map<String, Hashes> hashes = new LinkedHashMap<>();

    /** What Modrinth knows, by SHA-1. */
    private final Map<String, Identity> identities = new LinkedHashMap<>();

    /** What CurseForge knows, by SHA-1. */
    private final Map<String, Identity> curseforge = new LinkedHashMap<>();

    /** Local metadata by SHA-1. */
    private final Map<String, Meta> metadata = new LinkedHashMap<>();

    /** Update checks by key. */
    private final Map<String, Update> updates = new LinkedHashMap<>();

    /** {@code true} if something changed since the last {@link #save()}. */
    private boolean dirty = false;

    /**
     * Loads the cache. A missing or broken file gives an empty cache; hashes of files that no longer exist are dropped.
     *
     * @param directory the folder of the cache, for example {@code <app>/cache/content}
     */
    public ContentCache(Path directory) {
        this.directory = directory;
        Path file = directory.resolve("index.json");
        if (!Files.isRegularFile(file)) return;
        try {
            Stored stored = Json.mapper().readValue(file.toFile(), Stored.class);
            if (stored.hashes() != null) {
                stored.hashes().forEach((path, value) -> {
                    if (Files.exists(Path.of(path))) hashes.put(path, value);
                });
            }
            if (stored.identities() != null) {
                stored.identities().forEach((sha1, identity) -> {
                    if (ContentPlatforms.CURSEFORGE.equals(identity.source())) {
                        curseforge.put(sha1, identity);
                    } else {
                        identities.put(sha1, identity);
                    }
                });
            }
            if (stored.curseforge() != null) curseforge.putAll(stored.curseforge());
            if (stored.metadata() != null) metadata.putAll(stored.metadata());
            if (stored.updates() != null) updates.putAll(stored.updates());
        } catch (JacksonException | IllegalArgumentException e) {
            LOGGER.warn("The content cache is broken and starts empty: " + e.getMessage());
        }
    }

    /**
     * @param file a content file
     * @return its hashes, read again only if size or modification time changed
     * @throws IOException if the file can't be read
     */
    public Hashes hashes(Path file) throws IOException {
        String key = file.toAbsolutePath().normalize().toString();
        long size = Files.size(file);
        long modified = Files.getLastModifiedTime(file).toMillis();
        synchronized (this) {
            Hashes known = hashes.get(key);
            if (known != null && known.size() == size && known.modified() == modified) {
                return known;
            }
        }
        Hashes fresh = new Hashes(size, modified, sha1(file), null);
        synchronized (this) {
            hashes.put(key, fresh);
            dirty = true;
        }
        return fresh;
    }

    /**
     * @param file a content file whose {@link #hashes(Path)} are known
     * @return its CurseForge fingerprint, computed once
     * @throws IOException if the file can't be read
     */
    public long murmur(Path file) throws IOException {
        Hashes known = hashes(file);
        if (known.murmur() != null) return known.murmur();
        long murmur = CurseforgeFingerprint.of(file);
        synchronized (this) {
            hashes.put(file.toAbsolutePath().normalize().toString(), new Hashes(known.size(), known.modified(), known.sha1(), murmur));
            dirty = true;
        }
        return murmur;
    }

    /**
     * Moves the hashes of a renamed file to its new path, so it isn't read again.
     *
     * @param from the old path
     * @param to   the new path
     */
    public synchronized void renamed(Path from, Path to) {
        Hashes known = hashes.remove(from.toAbsolutePath().normalize().toString());
        if (known != null) {
            hashes.put(to.toAbsolutePath().normalize().toString(), known);
            dirty = true;
        }
    }

    /**
     * Forgets the hashes of a file, for example after it was renamed.
     *
     * @param file a file
     */
    public synchronized void forget(Path file) {
        if (hashes.remove(file.toAbsolutePath().normalize().toString()) != null) {
            dirty = true;
        }
    }

    /**
     * @param sha1   a hash
     * @param source {@link ContentPlatforms#MODRINTH} or {@link ContentPlatforms#CURSEFORGE}
     * @return what the platform knows about it, {@code null} if it was never looked up there; an entry without
     * {@code source} means the platform doesn't know it
     */
    public synchronized Identity identity(String sha1, String source) {
        return map(source).get(sha1);
    }

    /**
     * @param sha1     a hash
     * @param source   the platform that was asked
     * @param identity what it knows, an entry without {@code source} if nothing
     */
    public synchronized void remember(String sha1, String source, Identity identity) {
        map(source).put(sha1, identity);
        dirty = true;
    }

    /**
     * @param sha1   a hash
     * @param source a platform
     * @param now    the current time in milliseconds
     * @return {@code true} if the platform should be asked (again)
     */
    public synchronized boolean needsLookup(String sha1, String source, long now) {
        Identity known = map(source).get(sha1);
        if (known == null) return true;
        long ttl = known.source() == null ? UNKNOWN_TTL : KNOWN_TTL;
        return now - known.checked() > ttl;
    }

    /**
     * @param source a platform
     * @return the identities of that platform
     */
    private Map<String, Identity> map(String source) {
        if (ContentPlatforms.CURSEFORGE.equals(source)) return curseforge;
        return identities;
    }

    /**
     * Reads what a file says about itself, once per hash, and keeps its icon.
     *
     * @param file a content file
     * @param sha1 its hash
     * @return its metadata
     */
    public Meta metadata(Path file, String sha1) {
        synchronized (this) {
            Meta known = metadata.get(sha1);
            if (known != null) return known;
        }
        LocalMetadata read = LocalMetadata.read(file);
        boolean icon = false;
        if (read.icon() != null) {
            try {
                Path target = iconFile(sha1);
                Files.createDirectories(target.getParent());
                Files.write(target, read.icon());
                icon = true;
            } catch (IOException e) {
                LOGGER.warn("Couldn't keep the icon of " + file.getFileName() + ": " + e.getMessage());
            }
        }
        Meta meta = new Meta(read.name(), read.version(), read.authors(), read.description(), icon);
        synchronized (this) {
            metadata.put(sha1, meta);
            dirty = true;
        }
        return meta;
    }

    /**
     * @param sha1 a hash
     * @return the file of the icon a file with that hash brought, whether it exists or not
     */
    public Path iconFile(String sha1) {
        return directory.resolve("icons").resolve(sha1 + ".png");
    }

    /**
     * @param sha1        a hash
     * @param source      the platform the file is followed on
     * @param loader      the mod loader of the instance, empty if it doesn't matter
     * @param gameVersion the Minecraft version of the instance
     * @return the key of an update check
     */
    public static String updateKey(String sha1, String source, String loader, String gameVersion) {
        return sha1 + "|" + source + "|" + loader + "|" + gameVersion;
    }

    /**
     * @param key a key from {@link #updateKey}
     * @param now the current time in milliseconds
     * @return the last check if it is younger than {@link #UPDATE_TTL}, else {@code null}
     */
    public synchronized Update update(String key, long now) {
        Update known = updates.get(key);
        if (known == null || now - known.checked() > UPDATE_TTL) return null;
        return known;
    }

    /**
     * @param key    a key from {@link #updateKey}
     * @param update the result of a check
     */
    public synchronized void update(String key, Update update) {
        updates.put(key, update);
        dirty = true;
    }

    /**
     * Writes the cache if something changed. Failures are logged; the cache keeps working in memory.
     */
    public void save() {
        Stored copy;
        synchronized (this) {
            if (!dirty) return;
            copy = new Stored(new LinkedHashMap<>(hashes), new LinkedHashMap<>(identities), new LinkedHashMap<>(curseforge),
                    new LinkedHashMap<>(metadata), new LinkedHashMap<>(updates));
            dirty = false;
        }
        try {
            Files.createDirectories(directory);
            Path temporary = directory.resolve("index.json.tmp");
            Json.mapper().writeValue(temporary.toFile(), copy);
            Files.move(temporary, directory.resolve("index.json"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | JacksonException e) {
            LOGGER.warn("Couldn't save the content cache: " + e.getMessage());
        }
    }

    /**
     * @param file a file
     * @return its SHA-1 as lower case hex
     * @throws IOException if the file can't be read
     */
    public static String sha1(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            try (InputStream input = new DigestInputStream(Files.newInputStream(file), digest)) {
                input.transferTo(OutputStream.nullOutputStream());
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-1 is not available", e);
        }
    }
}

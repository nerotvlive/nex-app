package com.zyneonstudios.apex.nexapp.integrations.zyndex.instance;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceStyle;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Http;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Keeps the pictures that the metadata of instances links to (the {@code style} URLs) on disk, so the design of an
 * instance stays when the server is offline, the picture was moved or the device has no connection.
 * <p>
 * An entry is named after the hash of its URL, so instances that use the same URL share it and a renamed instance
 * keeps its pictures. {@link #cached(String)} only reads the disk; {@link #refresh(String)} downloads the picture and
 * replaces the entry if the server has a different one. The server is asked with {@code If-None-Match} and
 * {@code If-Modified-Since}, so an unchanged picture isn't transferred again. A failed download never removes an entry.
 * <p>
 * Every read and every refresh marks an entry as used (the modification time of its picture). Once per run,
 * {@link #cleanUp(Set, Instant)} removes the entries that weren't used for {@link #UNUSED} and that no instance links
 * to anymore, so pictures of deleted instances or changed addresses don't stay forever.
 * <p>
 * Pictures the user chose in the app are not handled here: they are copied into the instance, see
 * {@link LocalInstances#setStyleImage}.
 */
public final class StyleImageCache {

    /** The logger of the cache. */
    private static final Logger LOGGER = Logger.get("Images");

    /** How long a download may take, the pictures can be large. */
    private static final Duration DOWNLOAD_TIMEOUT = Duration.ofSeconds(30);

    /** The suffix of the file with the data of an entry about its download. */
    private static final String META_SUFFIX = ".json";

    /** The suffix of a download that isn't complete. */
    private static final String TEMP_SUFFIX = ".tmp";

    /** How long an entry no instance links to stays without being used. */
    static final Duration UNUSED = Duration.ofDays(30);

    /** The cache of the running app, created on first use. */
    private static StyleImageCache shared;

    /** The folder with the entries. */
    private final Path directory;

    /**
     * What a refresh found.
     *
     * @param changed {@code true} if the cache has a picture now that differs from the one before, or none before
     * @param image   the picture as a {@code data:} address, {@code null} if the cache has none
     */
    public record Refresh(boolean changed, String image) {
    }

    /**
     * @param directory the folder for the entries, it is created when the first picture is stored
     */
    public StyleImageCache(Path directory) {
        this.directory = directory;
    }

    /**
     * @return the cache in the {@code cache/instance-images} folder of the app directory
     */
    public static synchronized StyleImageCache shared() {
        if (shared == null) {
            shared = new StyleImageCache(Main.getAppDirectory().resolve("cache").resolve("instance-images"));
            StyleImageCache cache = shared;
            Thread.ofVirtual().name("nex-image-cleanup").start(() -> cache.cleanUp(linkedUrls(), Instant.now()));
        }
        return shared;
    }

    /**
     * @return the picture addresses the instances of the app link to
     */
    private static Set<String> linkedUrls() {
        Set<String> urls = new HashSet<>();
        try {
            for (LocalInstance instance : Main.getNEXApp().getInstances().list()) {
                ZyndexResourceStyle style = instance.resource().style();
                if (style == null) {
                    continue;
                }
                for (URL url : new URL[]{style.iconUrl(), style.logoUrl(), style.thumbnailUrl(), style.backgroundUrl()}) {
                    if (url != null) {
                        urls.add(url.toString());
                    }
                }
            }
        } catch (RuntimeException e) {
            LOGGER.warn("Couldn't read the pictures of the instances: " + e.getMessage());
        }
        return urls;
    }

    /**
     * Removes the entries that weren't used for {@link #UNUSED} and that none of the given addresses belongs to,
     * together with their download data and broken downloads.
     *
     * @param linked the addresses that stay, because instances link to them
     * @param now    the current time
     * @return how many entries were removed
     */
    synchronized int cleanUp(Set<String> linked, Instant now) {
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            return 0;
        }
        Set<String> keep = new HashSet<>();
        for (String url : linked) {
            keep.add(key(url));
        }
        Map<String, List<Path>> entries = new HashMap<>();
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.toList()) {
                String name = file.getFileName().toString();
                int dot = name.indexOf('.');
                if (dot > 0 && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    entries.computeIfAbsent(name.substring(0, dot), _ -> new ArrayList<>()).add(file);
                }
            }
        } catch (IOException e) {
            LOGGER.warn("Couldn't clean up the picture cache: " + e.getMessage());
            return 0;
        }
        Instant limit = now.minus(UNUSED);
        int removed = 0;
        for (Map.Entry<String, List<Path>> entry : entries.entrySet()) {
            if (keep.contains(entry.getKey()) || lastUse(entry.getValue()).isAfter(limit)) {
                continue;
            }
            for (Path file : entry.getValue()) {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException e) {
                    LOGGER.warn("Couldn't remove an old cached picture: " + e.getMessage());
                }
            }
            removed++;
        }
        if (removed > 0) {
            LOGGER.info("Removed " + removed + " unused cached pictures");
        }
        return removed;
    }

    /**
     * @param files the files of an entry
     * @return when the entry was used last: the modification time of its picture, else of its newest file
     */
    private static Instant lastUse(List<Path> files) {
        Instant last = Instant.EPOCH;
        for (Path file : files) {
            String name = file.getFileName().toString();
            boolean picture = !name.endsWith(META_SUFFIX) && !name.endsWith(TEMP_SUFFIX);
            try {
                Instant modified = Files.getLastModifiedTime(file, LinkOption.NOFOLLOW_LINKS).toInstant();
                if (picture) {
                    return modified;
                }
                if (modified.isAfter(last)) {
                    last = modified;
                }
            } catch (IOException e) {
                LOGGER.warn("Couldn't read the age of a cached picture: " + e.getMessage());
            }
        }
        return last;
    }

    /**
     * Marks an entry as used now.
     *
     * @param file the picture of the entry
     */
    private static void touch(Path file) {
        try {
            Files.setLastModifiedTime(file, FileTime.from(Instant.now()));
        } catch (IOException e) {
            LOGGER.warn("Couldn't mark a cached picture as used: " + e.getMessage());
        }
    }

    /**
     * @param url the address of a picture
     * @return {@code true} if the address can be cached: {@code http} or {@code https}
     */
    public static boolean cacheable(String url) {
        if (url == null || url.length() > 2048) {
            return false;
        }
        try {
            String scheme = URI.create(url).getScheme();
            return "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * @param url the address of a picture
     * @return the cached picture as a {@code data:} address, {@code null} if there is none
     */
    public synchronized String cached(String url) {
        if (!cacheable(url)) {
            return null;
        }
        Path file = file(url);
        if (file == null) {
            return null;
        }
        try {
            String image = dataUrl(file, Files.readAllBytes(file));
            touch(file);
            return image;
        } catch (IOException e) {
            LOGGER.warn("Couldn't read a cached picture: " + e.getMessage());
            return null;
        }
    }

    /**
     * Loads a picture from its address and keeps it. If the server says the picture is unchanged or the bytes are the
     * same as before, nothing is written.
     *
     * @param url the address of a picture
     * @return what changed, the cached picture is {@code image}; a refresh that fails throws, the cache keeps what it had
     * @throws IOException          if the server can't be reached, answers with an error or the answer isn't a
     *                              supported picture or is too large
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public Refresh refresh(String url) throws IOException, InterruptedException {
        if (!cacheable(url)) {
            throw new IOException("Not a web address");
        }
        ObjectNode meta;
        synchronized (this) {
            meta = file(url) == null ? null : readMeta(url);
        }
        HttpRequest.Builder request = Http.request(url).timeout(DOWNLOAD_TIMEOUT).header("Accept", "image/*");
        if (meta != null) {
            String etag = meta.path("etag").asString("");
            String modified = meta.path("lastModified").asString("");
            if (!etag.isEmpty()) {
                request.header("If-None-Match", etag);
            }
            if (!modified.isEmpty()) {
                request.header("If-Modified-Since", modified);
            }
        }
        HttpResponse<InputStream> response = Http.client().send(request.GET().build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            if (response.statusCode() == 304) {
                return new Refresh(false, cached(url));
            }
            if (response.statusCode() != 200) {
                throw new IOException("The server answered " + response.statusCode());
            }
            long length = response.headers().firstValueAsLong("Content-Length").orElse(-1);
            if (length > LocalInstances.MAX_IMAGE_SIZE) {
                throw new IOException("The picture is larger than " + (LocalInstances.MAX_IMAGE_SIZE / 1024 / 1024) + " MB");
            }
            byte[] data = read(body);
            String extension = detect(data);
            if (extension == null) {
                throw new IOException("The address doesn't lead to a PNG, JPG, GIF or WebP picture");
            }
            String etag = response.headers().firstValue("ETag").orElse("");
            String modified = response.headers().firstValue("Last-Modified").orElse("");
            return store(url, data, extension, etag, modified);
        }
    }

    /**
     * Writes a downloaded picture, unless the cache has the same one.
     *
     * @param url       the address of the picture
     * @param data      the picture
     * @param extension the file type of the picture
     * @param etag      the {@code ETag} the server sent, empty if none
     * @param modified  the {@code Last-Modified} the server sent, empty if none
     * @return what changed
     * @throws IOException if the files can't be written
     */
    private synchronized Refresh store(String url, byte[] data, String extension, String etag, String modified) throws IOException {
        Files.createDirectories(directory);
        Path before = file(url);
        boolean same = false;
        if (before != null) {
            same = Arrays.equals(Files.readAllBytes(before), data);
        }
        Path target = directory.resolve(key(url) + "." + extension);
        if (!same) {
            Path temp = directory.resolve(key(url) + "." + extension + TEMP_SUFFIX);
            try (OutputStream out = Files.newOutputStream(temp, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                out.write(data);
            }
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        } else {
            touch(target);
            for (String other : LocalInstances.IMAGE_TYPES.keySet()) {
                if (!other.equals(extension)) {
                    Files.deleteIfExists(directory.resolve(key(url) + "." + other));
                }
            }
        }
        ObjectNode meta = Json.object();
        meta.put("url", url);
        meta.put("etag", etag);
        meta.put("lastModified", modified);
        Files.writeString(directory.resolve(key(url) + META_SUFFIX), Json.mapper().writeValueAsString(meta), StandardCharsets.UTF_8);
        if (!same) {
            LOGGER.info("Cached the picture " + key(url).substring(0, 8) + " (" + data.length / 1024 + " KB)");
        }
        return new Refresh(!same, dataUrl(target, data));
    }

    /**
     * Reads an answer up to the size limit.
     *
     * @param body the answer
     * @return the bytes
     * @throws IOException if the answer is larger than {@link LocalInstances#MAX_IMAGE_SIZE} or can't be read
     */
    private static byte[] read(InputStream body) throws IOException {
        byte[] data = body.readNBytes((int) LocalInstances.MAX_IMAGE_SIZE + 1);
        if (data.length > LocalInstances.MAX_IMAGE_SIZE) {
            throw new IOException("The picture is larger than " + (LocalInstances.MAX_IMAGE_SIZE / 1024 / 1024) + " MB");
        }
        return data;
    }

    /**
     * @param data the start of a file
     * @return the file type the bytes say they are ({@code png}, {@code jpg}, {@code gif} or {@code webp}), {@code null}
     * for anything else; servers often send a wrong media type, so the bytes decide
     */
    public static String detect(byte[] data) {
        if (data.length >= 8 && (data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G') {
            return "png";
        }
        if (data.length >= 3 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        if (data.length >= 6 && data[0] == 'G' && data[1] == 'I' && data[2] == 'F' && data[3] == '8') {
            return "gif";
        }
        if (data.length >= 12 && data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
                && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P') {
            return "webp";
        }
        return null;
    }

    /**
     * @param url the address of a picture
     * @return the file of the cached picture, {@code null} if there is none
     */
    private Path file(String url) {
        for (String extension : LocalInstances.IMAGE_TYPES.keySet()) {
            Path file = directory.resolve(key(url) + "." + extension);
            if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                return file;
            }
        }
        return null;
    }

    /**
     * @param url the address of a picture
     * @return what is known about the cached picture from its download, {@code null} if it can't be read
     */
    private ObjectNode readMeta(String url) {
        Path file = directory.resolve(key(url) + META_SUFFIX);
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            JsonNode node = Json.mapper().readTree(Files.readString(file, StandardCharsets.UTF_8));
            return node instanceof ObjectNode object ? object : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /**
     * @param url the address of a picture
     * @return the name of its entry: the SHA-256 hash of the address as hexadecimal text
     */
    private static String key(String url) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(url.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * @param file the picture
     * @param data its bytes
     * @return the picture as a {@code data:} address
     */
    private static String dataUrl(Path file, byte[] data) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        String type = LocalInstances.IMAGE_TYPES.get(name.substring(name.lastIndexOf('.') + 1));
        return "data:" + type + ";base64," + Base64.getEncoder().encodeToString(data);
    }
}

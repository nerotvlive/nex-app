package com.zyneonstudios.apex.nexapp.integrations.zyndex.instance;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Set;
import java.util.stream.Stream;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks the cache of the pictures that instances link to. */
class StyleImageCacheTest {

    /** The folder of the cache. */
    @TempDir
    Path directory;

    /** The bytes of a PNG file, only the signature counts. */
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3};

    /** The bytes of another PNG file. */
    private static final byte[] OTHER_PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 9, 9, 9};

    /** The picture of the cache is found by the file types of the bytes, whatever the server says. */
    @Test
    void detectsPictureTypes() {
        assertEquals("png", StyleImageCache.detect(PNG));
        assertEquals("jpg", StyleImageCache.detect(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0}));
        assertEquals("gif", StyleImageCache.detect("GIF89a".getBytes()));
        assertEquals("webp", StyleImageCache.detect("RIFF....WEBPVP8 ".getBytes()));
        assertNull(StyleImageCache.detect("<html>".getBytes()));
        assertNull(StyleImageCache.detect(new byte[0]));
    }

    /** Only web addresses are cached. */
    @Test
    void acceptsWebAddresses() {
        assertTrue(StyleImageCache.cacheable("https://example.com/a.png"));
        assertTrue(StyleImageCache.cacheable("http://example.com/a.png"));
        assertFalse(StyleImageCache.cacheable("file:///etc/passwd"));
        assertFalse(StyleImageCache.cacheable("data:image/png;base64,AAAA"));
        assertFalse(StyleImageCache.cacheable("not a url"));
        assertFalse(StyleImageCache.cacheable(null));
    }

    /**
     * A downloaded picture stays when the server is gone, is asked again with the validators and is replaced when the
     * server has a different one.
     *
     * @throws Exception if the test server or the cache fails
     */
    @Test
    void keepsPicturesOffline() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        AtomicInteger notModified = new AtomicInteger();
        byte[][] current = {PNG};
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/a.png", exchange -> {
            requests.incrementAndGet();
            String tag = "\"" + current[0][8] + "\"";
            if (tag.equals(exchange.getRequestHeaders().getFirst("If-None-Match"))) {
                notModified.incrementAndGet();
                exchange.sendResponseHeaders(304, -1);
            } else {
                exchange.getResponseHeaders().add("ETag", tag);
                exchange.getResponseHeaders().add("Content-Type", "application/octet-stream");
                exchange.sendResponseHeaders(200, current[0].length);
                exchange.getResponseBody().write(current[0]);
            }
            exchange.close();
        });
        server.start();
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/a.png";
        StyleImageCache cache = new StyleImageCache(directory);
        try {
            assertNull(cache.cached(url));
            StyleImageCache.Refresh first = cache.refresh(url);
            assertTrue(first.changed());
            assertEquals("data:image/png;base64," + Base64.getEncoder().encodeToString(PNG), first.image());
            assertEquals(first.image(), cache.cached(url));

            StyleImageCache.Refresh again = cache.refresh(url);
            assertFalse(again.changed());
            assertEquals(1, notModified.get());
            assertEquals(first.image(), again.image());

            current[0] = OTHER_PNG;
            StyleImageCache.Refresh changed = cache.refresh(url);
            assertTrue(changed.changed());
            assertEquals("data:image/png;base64," + Base64.getEncoder().encodeToString(OTHER_PNG), cache.cached(url));
        } finally {
            server.stop(0);
        }
        assertThrows(IOException.class, () -> cache.refresh(url));
        assertNotNull(cache.cached(url));
        assertEquals(new StyleImageCache(directory).cached(url), cache.cached(url));
    }

    /**
     * Answers that aren't pictures don't replace anything.
     *
     * @throws Exception if the test server or the cache fails
     */
    @Test
    void ignoresOtherAnswers() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/page", exchange -> {
            byte[] body = "<html></html>".getBytes();
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/missing", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        StyleImageCache cache = new StyleImageCache(directory);
        try {
            assertThrows(IOException.class, () -> cache.refresh(base + "/page"));
            assertThrows(IOException.class, () -> cache.refresh(base + "/missing"));
            assertThrows(IOException.class, () -> cache.refresh("file:///etc/passwd"));
            assertNull(cache.cached(base + "/page"));
        } finally {
            server.stop(0);
        }
    }

    /**
     * Entries no instance links to go after 30 days without use; reading or refreshing an entry counts as use.
     *
     * @throws Exception if the test server or the cache fails
     */
    @Test
    void removesUnusedPictures() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(200, PNG.length);
            exchange.getResponseBody().write(PNG);
            exchange.close();
        });
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        String unused = base + "/unused.png";
        String linked = base + "/linked.png";
        String read = base + "/read.png";
        StyleImageCache cache = new StyleImageCache(directory);
        try {
            cache.refresh(unused);
            cache.refresh(linked);
            cache.refresh(read);
        } finally {
            server.stop(0);
        }
        FileTime old = FileTime.from(Instant.now().minus(Duration.ofDays(40)));
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.toList()) {
                Files.setLastModifiedTime(file, old);
            }
        }
        assertNotNull(cache.cached(read));

        assertEquals(0, cache.cleanUp(Set.of(linked), Instant.now().minus(Duration.ofDays(20))));
        assertEquals(1, cache.cleanUp(Set.of(linked), Instant.now()));
        assertNull(cache.cached(unused));
        assertNotNull(cache.cached(linked));
        assertNotNull(cache.cached(read));
        try (Stream<Path> files = Files.list(directory)) {
            assertEquals(4, files.count());
        }
    }
}

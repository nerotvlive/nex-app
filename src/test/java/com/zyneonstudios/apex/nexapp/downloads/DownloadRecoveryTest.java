package com.zyneonstudios.apex.nexapp.downloads;

import com.sun.net.httpserver.HttpServer;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises retries and restart behavior against an isolated queue and loopback HTTP origin. */
@Timeout(15)
class DownloadRecoveryTest {
    /** Writable queue and payload files unique to each test. */
    @TempDir
    Path directory;

    /** A rate-limited catalog retries after the server's delay and returns its complete response. */
    @Test
    void retriesRateLimitedMetadata() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", request -> {
            try (request) {
                if (attempts.incrementAndGet() == 1) {
                    request.getResponseHeaders().set("Retry-After", "2");
                    request.sendResponseHeaders(429, -1);
                } else {
                    request.sendResponseHeaders(200, 2);
                    request.getResponseBody().write("ok".getBytes(StandardCharsets.UTF_8));
                }
            }
        });
        server.start();
        try {
            DownloadManager.Job job = new DownloadManager().enqueue("java", "21");
            long start = System.nanoTime();
            assertEquals("ok", ResumableDownload.text("http://127.0.0.1:" + server.getAddress().getPort(), job));
            assertEquals(2, attempts.get());
            assertTrue(System.nanoTime() - start >= TimeUnit.SECONDS.toNanos(2));
        } finally {
            server.stop(0);
        }
    }

    /** New installations create a hidden cache and reapply the Windows attribute on the next launch. */
    @Test
    void hidesDownloadDirectoryOnStartup() throws IOException {
        DownloadManager manager = new DownloadManager();
        manager.openForApp(directory);
        Path cache = directory.resolve(".downloads");
        assertEquals(cache, manager.enqueue("java", "21").partial().getParent());
        if (OperatingSystem.isWindows()) {
            assertEquals(true, Files.getAttribute(cache, "dos:hidden"));
            Files.setAttribute(cache, "dos:hidden", false);
            new DownloadManager().openForApp(directory);
            assertEquals(true, Files.getAttribute(cache, "dos:hidden"));
        } else {
            assertTrue(Files.isHidden(cache));
        }
    }

    /** A paused group resumes from its saved partial file and validator after restart. */
    @Test
    void restoresPausedPartialFile() throws Exception {
        DownloadManager manager = new DownloadManager();
        manager.openForApp(directory);
        DownloadManager.Job original = manager.enqueue("java", "21");
        byte[] content = "original archive".getBytes(StandardCharsets.UTF_8);
        Path reference = Files.write(directory.resolve("reference"), content);
        String checksum = ResumableDownload.sha256(reference);
        Files.write(original.partial(), java.util.Arrays.copyOf(content, 5));
        Files.writeString(original.partial().resolveSibling(original.saved().id() + ".part.meta"), checksum + "\n-\n");
        assertTrue(manager.change(original.saved().id(), DownloadManager.Action.PAUSE, null));

        DownloadManager reopened = new DownloadManager();
        DownloadManager.Job restored = reopened.openForApp(directory).getFirst();
        assertEquals(directory.resolve(".downloads"), restored.partial().getParent());
        assertTrue(restored.saved().paused());
        assertEquals(5, reopened.snapshot().jobs().getFirst().downloaded());

        AtomicReference<String> range = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", request -> {
            try (request) {
                range.set(request.getRequestHeaders().getFirst("Range"));
                request.getResponseHeaders().set("Content-Range", "bytes 5-" + (content.length - 1) + "/" + content.length);
                request.sendResponseHeaders(206, content.length - 5);
                request.getResponseBody().write(content, 5, content.length - 5);
            }
        });
        server.start();
        try {
            assertTrue(reopened.change(restored.saved().id(), DownloadManager.Action.RESUME, null));
            String url = "http://127.0.0.1:" + server.getAddress().getPort();
            Path file = ResumableDownload.download(url, directory.resolve("result"), checksum, content.length, restored);
            assertEquals("bytes=5-", range.get());
            assertArrayEquals(content, Files.readAllBytes(file));
        } finally {
            server.stop(0);
        }
    }

    /** A permanent error releases the slot, persists, and retries the original group once requested. */
    @Test
    void failedGroupAllowsTheNextDownloadToFinish() throws Exception {
        DownloadManager manager = new DownloadManager();
        manager.open(directory);
        DownloadManager.Job failed = manager.enqueue("java", "17");
        DownloadManager.Job next = manager.enqueue("java", "21");
        CountDownLatch firstAttempt = new CountDownLatch(1);
        var result = new FutureTask<>(() -> failed.execute(() -> {
            if (firstAttempt.getCount() > 0) {
                firstAttempt.countDown();
                throw new IOException("Fixture failure");
            }
            return true;
        }));
        Thread.ofVirtual().start(result);
        try {
            assertTrue(firstAttempt.await(2, TimeUnit.SECONDS));
            assertTrue(next.execute(() -> true));
            assertEquals(failed.saved().id(), manager.snapshot().failed().getFirst().id());
            assertTrue(new DownloadManager().open(directory).getFirst().failed());
            assertTrue(manager.change(failed.saved().id(), DownloadManager.Action.RETRY, null));
            assertTrue(result.get(2, TimeUnit.SECONDS));
            assertEquals(failed.saved().id(), manager.snapshot().completed().getFirst().id());
            assertTrue(new DownloadManager().open(directory).isEmpty());
        } finally {
            manager.change(failed.saved().id(), DownloadManager.Action.CANCEL, null);
        }
    }
}

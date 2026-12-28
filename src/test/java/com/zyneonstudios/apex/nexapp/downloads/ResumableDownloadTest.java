package com.zyneonstudios.apex.nexapp.downloads;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Checks that a download that breaks off, a server that ignores or answers a range wrong, and a wrong checksum never
 * leave a broken or doubled file behind.
 */
@Timeout(30)
class ResumableDownloadTest {

    /** The handling of one request of the fake server. */
    @FunctionalInterface
    private interface Handler {
        /**
         * @param exchange the request
         * @param attempt  the number of the request, from 1
         * @throws IOException if the answer can't be sent
         */
        void handle(HttpExchange exchange, int attempt) throws IOException;
    }

    /** A folder of its own per test. */
    @TempDir
    Path directory;

    /** The content every server serves, long enough to break off in the middle. */
    private static final byte[] CONTENT = "0123456789".repeat(2_000).getBytes(StandardCharsets.UTF_8);

    /** The {@code Range} header of every request, {@code null} for none. */
    private final List<String> ranges = new CopyOnWriteArrayList<>();

    /** The fake server, {@code null} before it is started. */
    private HttpServer server;

    /** Stops the fake server. */
    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    /**
     * Starts the fake server.
     *
     * @param handler how it answers
     * @return its address
     * @throws IOException if it can't start
     */
    private String serve(Handler handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            ranges.add(exchange.getRequestHeaders().getFirst("Range"));
            try (exchange) {
                handler.handle(exchange, ranges.size());
            }
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/file";
    }

    /**
     * Answers with the whole content.
     *
     * @param exchange the request
     * @throws IOException if it can't be sent
     */
    private static void whole(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().set("ETag", "\"v1\"");
        exchange.sendResponseHeaders(200, CONTENT.length);
        exchange.getResponseBody().write(CONTENT);
    }

    /**
     * Answers with the rest of the content from the requested start, like a server that supports ranges.
     *
     * @param exchange the request
     * @throws IOException if it can't be sent
     */
    private static void rest(HttpExchange exchange) throws IOException {
        String range = exchange.getRequestHeaders().getFirst("Range");
        if (range == null) {
            whole(exchange);
            return;
        }
        int start = Integer.parseInt(range.substring("bytes=".length(), range.length() - 1));
        exchange.getResponseHeaders().set("ETag", "\"v1\"");
        exchange.getResponseHeaders().set("Content-Range", "bytes " + start + "-" + (CONTENT.length - 1) + "/" + CONTENT.length);
        exchange.sendResponseHeaders(206, CONTENT.length - start);
        exchange.getResponseBody().write(CONTENT, start, CONTENT.length - start);
    }

    /**
     * @return the SHA-256 of {@link #CONTENT}
     * @throws IOException if the reference file can't be written
     */
    private String checksum() throws IOException {
        return ResumableDownload.sha256(Files.write(directory.resolve("reference"), CONTENT));
    }

    /**
     * @return the names of the files left in the test folder, without the reference file
     * @throws IOException if it can't be listed
     */
    private List<String> leftovers() throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            return files.map(path -> path.getFileName().toString()).filter(name -> !name.equals("reference")).sorted().toList();
        }
    }

    /**
     * A download that breaks off continues with a range from where it stopped, and the file is complete.
     *
     * @throws Exception if the download fails
     */
    @Test
    void continuesAfterABreak() throws Exception {
        String checksum = checksum();
        String url = serve((exchange, attempt) -> {
            if (attempt == 1) {
                exchange.getResponseHeaders().set("ETag", "\"v1\"");
                exchange.sendResponseHeaders(200, CONTENT.length);
                exchange.getResponseBody().write(CONTENT, 0, CONTENT.length / 2);
                exchange.getResponseBody().flush();
                throw new IOException("Fixture break");
            }
            rest(exchange);
        });
        DownloadManager.Job job = new DownloadManager().enqueue("java", "21");
        Path file = ResumableDownload.download(url, directory.resolve("result.bin"), checksum, CONTENT.length, job);
        assertArrayEquals(CONTENT, Files.readAllBytes(file));
        assertNull(ranges.getFirst());
        assertEquals(List.of("bytes=" + CONTENT.length / 2 + "-"), ranges.subList(1, ranges.size()));
        assertEquals(List.of("result.bin"), leftovers());
    }

    /**
     * A server that ignores the range and sends the whole file again replaces the partial file instead of adding to
     * it, so the file isn't doubled.
     *
     * @throws Exception if the download fails
     */
    @Test
    void startsAgainWhenTheRangeIsIgnored() throws Exception {
        String checksum = checksum();
        DownloadManager manager = new DownloadManager();
        manager.openForApp(directory.resolve("app"));
        DownloadManager.Job job = manager.enqueue("java", "21");
        Files.write(job.partial(), Arrays.copyOf(CONTENT, 100));
        Files.writeString(job.partial().resolveSibling(job.partial().getFileName() + ".meta"), checksum + "\n-\n");
        String url = serve((exchange, attempt) -> whole(exchange));
        Path file = ResumableDownload.download(url, directory.resolve("result.bin"), checksum, CONTENT.length, job);
        assertEquals("bytes=100-", ranges.getFirst());
        assertArrayEquals(CONTENT, Files.readAllBytes(file));
    }

    /**
     * A partial answer that doesn't start where the file stopped is refused, the download starts again and the file
     * is complete.
     *
     * @throws Exception if the download fails
     */
    @Test
    void refusesAWrongRange() throws Exception {
        String checksum = checksum();
        DownloadManager manager = new DownloadManager();
        manager.openForApp(directory.resolve("app"));
        DownloadManager.Job job = manager.enqueue("java", "21");
        Files.write(job.partial(), Arrays.copyOf(CONTENT, 100));
        Files.writeString(job.partial().resolveSibling(job.partial().getFileName() + ".meta"), checksum + "\n-\n");
        String url = serve((exchange, attempt) -> {
            if (attempt == 1) {
                exchange.getResponseHeaders().set("Content-Range", "bytes 50-" + (CONTENT.length - 1) + "/" + CONTENT.length);
                exchange.sendResponseHeaders(206, CONTENT.length - 50);
                exchange.getResponseBody().write(CONTENT, 50, CONTENT.length - 50);
                return;
            }
            rest(exchange);
        });
        Path file = ResumableDownload.download(url, directory.resolve("result.bin"), checksum, CONTENT.length, job);
        assertNull(ranges.getLast());
        assertArrayEquals(CONTENT, Files.readAllBytes(file));
    }

    /**
     * Without a checksum and without a strong ETag the download doesn't trust its partial file and starts again after
     * a break.
     *
     * @throws Exception if the download fails
     */
    @Test
    void startsAgainWithoutAValidator() throws Exception {
        String url = serve((exchange, attempt) -> {
            if (attempt == 1) {
                exchange.getResponseHeaders().set("ETag", "W/\"weak\"");
                exchange.sendResponseHeaders(200, CONTENT.length);
                exchange.getResponseBody().write(CONTENT, 0, CONTENT.length / 2);
                exchange.getResponseBody().flush();
                throw new IOException("Fixture break");
            }
            exchange.sendResponseHeaders(200, CONTENT.length);
            exchange.getResponseBody().write(CONTENT);
        });
        DownloadManager.Job job = new DownloadManager().enqueue("java", "21");
        Path file = ResumableDownload.download(url, directory.resolve("result.bin"), null, -1, job);
        assertEquals(Arrays.asList(null, null), ranges);
        assertArrayEquals(CONTENT, Files.readAllBytes(file));
    }

    /**
     * A file that never matches its checksum fails after the attempts and leaves neither the target nor a partial
     * file behind.
     *
     * @throws Exception if the setup fails
     */
    @Test
    void failsOnAWrongChecksum() throws Exception {
        String url = serve((exchange, attempt) -> whole(exchange));
        DownloadManager.Job job = new DownloadManager().enqueue("java", "21");
        IOException error = assertThrows(IOException.class, () -> ResumableDownload.download(url, directory.resolve("result.bin"), "0".repeat(64), CONTENT.length, job));
        assertEquals("Download checksum mismatch", error.getMessage());
        assertFalse(Files.exists(directory.resolve("result.bin")));
        assertEquals(List.of(), leftovers());
    }
}

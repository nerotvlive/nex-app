package com.zyneonstudios.apex.nexapp.downloads;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Checks where new groups go in the queue. */
class DownloadQueueTest {

    /** A group the user starts goes in front of background update groups, which keep their order. */
    @Test
    void userDownloadsGoBeforeBackgroundUpdates() {
        DownloadManager manager = new DownloadManager();
        manager.enqueue("java", "21");
        manager.enqueue(DownloadManager.BACKGROUND_KIND, "200");
        manager.enqueue("java", "25");
        manager.enqueue(DownloadManager.BACKGROUND_KIND, "201");
        manager.enqueue("java", "17");
        List<String> order = manager.snapshot().jobs().stream().map(entry -> entry.kind() + ":" + entry.version()).toList();
        assertEquals(List.of("java:21", "java:25", "java:17", "update:200", "update:201"), order);
    }

    /** A group the user starts takes the transfer slot from a background update that is first in the queue. */
    @Test
    void userDownloadTakesOverFromBackgroundUpdate() {
        DownloadManager manager = new DownloadManager();
        manager.enqueue(DownloadManager.BACKGROUND_KIND, "200");
        manager.enqueue("java", "21");
        assertEquals("java", manager.snapshot().jobs().getFirst().kind());
    }
}

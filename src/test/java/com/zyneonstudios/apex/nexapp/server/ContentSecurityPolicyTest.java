package com.zyneonstudios.apex.nexapp.server;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks what the Content Security Policy allows. */
class ContentSecurityPolicyTest {

    /** Pictures and videos from any {@code https} address and frames of video players load, scripts stay local. */
    @Test
    void allowsMediaButNoForeignScripts() {
        String policy = ContentSecurityPolicy.policy();
        assertTrue(policy.contains("img-src 'self' data: blob: https:"));
        assertTrue(policy.contains("media-src 'self' data: blob: https:"));
        assertTrue(policy.contains("frame-src https://www.youtube.com https://www.youtube-nocookie.com https://player.vimeo.com;"));
        assertTrue(policy.contains("script-src 'self';"));
        assertTrue(policy.contains("frame-ancestors 'none'"));
        assertFalse(policy.contains("frame-src 'none'"));
    }
}

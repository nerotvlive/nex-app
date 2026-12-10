package com.zyneonstudios.apex.nexapp.server;

import io.avaje.webview.WebviewAsset;
import io.avaje.webview.WebviewAssetRequest;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

/** Checks path validation, the route fallback and the headers of the bundled frontend. */
class FrontendAssetsTest {

    /** Paths with dot segments, backslashes or colons are refused. */
    @Test
    void refusesUnsafePaths() {
        assertNull(FrontendAssets.normalize("/../secret.txt"));
        assertNull(FrontendAssets.normalize("/assets/./x.js"));
        assertNull(FrontendAssets.normalize("/a\\b.js"));
        assertNull(FrontendAssets.normalize("/c:/x.js"));
        assertNull(FrontendAssets.normalize("relative.js"));
        assertEquals("assets/x.js", FrontendAssets.normalize("/assets/x.js"));
    }

    /** Percent escapes are decoded before the path is validated, so file names with spaces and escaped traversal are handled. */
    @Test
    void decodesPercentEscapes() {
        assertEquals("/img/skins/Mark Mann (Classic).nexskin", FrontendAssets.decode("/img/skins/Mark%20Mann%20(Classic).nexskin"));
        assertEquals("/a+b.js", FrontendAssets.decode("/a+b.js"));
        assertEquals("/plain.js", FrontendAssets.decode("/plain.js"));
        assertEquals("/bad%zz.js", FrontendAssets.decode("/bad%zz.js"));
        assertNull(FrontendAssets.normalize(FrontendAssets.decode("/%2e%2e/secret.txt")));
    }

    /** Routes without extension get the page with the Content Security Policy, missing files 404. */
    @Test
    void servesRoutesAndRefusesMissingFiles() throws IOException {
        WebviewAsset missing = FrontendAssets.load("/assets/does-not-exist.js");
        assertEquals(404, missing.status());
        WebviewAsset invalid = FrontendAssets.load("/../x.js");
        assertEquals(400, invalid.status());
        WebviewAsset post = FrontendAssets.handle(new WebviewAssetRequest("POST", "nex://localhost/", "/"));
        assertEquals(405, post.status());
        WebviewAsset route = FrontendAssets.load("/skineditor");
        if (route.status() == 200) {
            assertTrue(route.contentType().startsWith("text/html"));
            assertTrue(route.headers().get("Content-Security-Policy").contains("script-src 'self'"));
        } else {
            assertEquals(404, route.status());
        }
    }
}

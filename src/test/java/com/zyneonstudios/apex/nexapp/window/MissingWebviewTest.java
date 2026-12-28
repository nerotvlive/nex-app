package com.zyneonstudios.apex.nexapp.window;

import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks when the app explains a missing WebView2 Runtime and with which text. */
class MissingWebviewTest {

    /** Only the error of a missing WebView2 on Windows counts, also as the cause of another error. */
    @Test
    void recognisesTheMissingRuntime() {
        UnsatisfiedLinkError missing = new UnsatisfiedLinkError("WebView2 not available - install Microsoft Edge or the WebView2 Runtime");
        assertTrue(MissingWebview.matches(missing, true));
        assertTrue(MissingWebview.matches(new IllegalStateException("window", missing), true));
        assertFalse(MissingWebview.matches(missing, false));
        assertFalse(MissingWebview.matches(new UnsatisfiedLinkError("no jawt in java.library.path"), true));
        assertFalse(MissingWebview.matches(new IllegalStateException("WebView2 crashed"), true));
    }

    /** The box speaks German and French, every other language gets English, and each names the download. */
    @Test
    void speaksTheLanguageOfTheSystem() {
        assertTrue(MissingWebview.text(Locale.GERMANY).message().contains("Möchtest du"));
        assertTrue(MissingWebview.text(Locale.FRANCE).message().contains("Voulez-vous"));
        assertEquals(MissingWebview.text(Locale.ENGLISH), MissingWebview.text(Locale.JAPAN));
        for (Locale locale : new Locale[]{Locale.GERMAN, Locale.FRENCH, Locale.ENGLISH}) {
            MissingWebview.Text text = MissingWebview.text(locale);
            assertTrue(text.message().contains("WebView2"));
            assertTrue(text.message().contains("Evergreen Bootstrapper"));
            assertFalse(text.title().isBlank());
        }
    }
}

package com.zyneonstudios.apex.nexapp.app.instance;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks how forwarded command lines are read. */
class LaunchRequestTest {

    /** The skin editor argument counts in every spelling, the shortcuts use {@code --skinEditor}. */
    @Test
    void readsSkinEditorArgument() {
        Path directory = Path.of("").toAbsolutePath();
        assertTrue(LaunchRequest.parse(new String[]{"--skinEditor"}, directory).skinEditor());
        assertTrue(LaunchRequest.parse(new String[]{"--skineditor"}, directory).skinEditor());
        assertTrue(LaunchRequest.parse(new String[]{"-se", "-p", "/tmp/nex"}, directory).skinEditor());
        assertFalse(LaunchRequest.parse(new String[]{"-p", "--skinEditor"}, directory).skinEditor());
        assertFalse(LaunchRequest.parse(new String[0], directory).skinEditor());
    }
}

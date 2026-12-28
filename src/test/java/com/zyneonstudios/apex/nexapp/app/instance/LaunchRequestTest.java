package com.zyneonstudios.apex.nexapp.app.instance;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
        assertTrue(LaunchRequest.parse(new String[]{"--measure", "run"}, directory).isEmpty());
        assertFalse(LaunchRequest.parse(new String[0], directory).skinEditor());
    }

    /**
     * Modpack files of all formats go to the import, skin files to the skin editor, other files are ignored.
     *
     * @param directory a temporary folder
     * @throws IOException if the files can't be written
     */
    @Test
    void sortsOpenedFiles(@TempDir Path directory) throws IOException {
        Path nexpack = Files.writeString(directory.resolve("a.nexpack"), "");
        Path mrpack = Files.writeString(directory.resolve("b.MRPACK"), "");
        Path zip = Files.writeString(directory.resolve("c.zip"), "");
        Path skin = Files.writeString(directory.resolve("d.nexskin"), "");
        Path text = Files.writeString(directory.resolve("e.txt"), "");
        LaunchRequest request = LaunchRequest.ofFiles(List.of(nexpack, mrpack, zip, skin, text));
        assertEquals(List.of(nexpack, mrpack, zip), request.packs());
        assertEquals(List.of(skin), request.files());
        assertTrue(request.skinEditor());
        assertTrue(LaunchRequest.ofFiles(List.of(text)).isEmpty());
    }
}

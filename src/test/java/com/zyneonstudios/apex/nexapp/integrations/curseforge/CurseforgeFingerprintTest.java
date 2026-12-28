package com.zyneonstudios.apex.nexapp.integrations.curseforge;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Checks that the fingerprint read in pieces matches the one over the whole file without whitespace. */
class CurseforgeFingerprintTest {

    /** A folder for the test files. */
    @TempDir
    Path folder;

    /**
     * @param data the content of a file
     * @return the fingerprint the way it was computed before: whitespace removed, then MurmurHash2 over all bytes
     */
    private static long whole(byte[] data) {
        ByteArrayOutputStream kept = new ByteArrayOutputStream();
        for (byte value : data) {
            if (value != 9 && value != 10 && value != 13 && value != 32) {
                kept.write(value);
            }
        }
        return CurseforgeFingerprint.murmur2(kept.toByteArray());
    }

    /**
     * @param name the name of the file
     * @param data its content
     * @return the written file
     * @throws IOException if it can't be written
     */
    private Path file(String name, byte[] data) throws IOException {
        Path file = folder.resolve(name);
        Files.write(file, data);
        return file;
    }

    /**
     * A known value, computed with an independent MurmurHash2 over the text without spaces and line breaks.
     *
     * @throws IOException if the file can't be written
     */
    @Test
    void knownValue() throws IOException {
        Path file = file("known.txt", "Hello, World!\r\nThis is a fingerprint.\t\n".getBytes(StandardCharsets.UTF_8));
        assertEquals(1261322978L, CurseforgeFingerprint.of(file));
    }

    /**
     * Every length of the rest after the last four bytes, with and without whitespace.
     *
     * @throws IOException if a file can't be written
     */
    @Test
    void everyRestLength() throws IOException {
        for (int length = 0; length < 12; length++) {
            byte[] data = new byte[length];
            for (int i = 0; i < length; i++) {
                data[i] = (byte) (i % 3 == 2 ? ' ' : 'a' + i);
            }
            assertEquals(whole(data), CurseforgeFingerprint.of(file("rest" + length, data)), "length " + length);
        }
    }

    /**
     * A file larger than the read buffer, with whitespace across the borders of the pieces.
     *
     * @throws IOException if the file can't be written
     */
    @Test
    void largeFile() throws IOException {
        byte[] data = new byte[(1 << 18) + 7];
        new Random(42).nextBytes(data);
        for (int i = 0; i < data.length; i += 97) {
            data[i] = (byte) (i % 2 == 0 ? 10 : 32);
        }
        assertEquals(whole(data), CurseforgeFingerprint.of(file("large.bin", data)));
    }
}

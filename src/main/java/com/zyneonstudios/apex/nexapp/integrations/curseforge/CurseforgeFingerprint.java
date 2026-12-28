package com.zyneonstudios.apex.nexapp.integrations.curseforge;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The fingerprint CurseForge identifies files by: MurmurHash2 (seed 1) over the file without the bytes 9, 10, 13
 * and 32 (tab, line feed, carriage return and space).
 */
public final class CurseforgeFingerprint {

    /** The multiplier of MurmurHash2. */
    private static final int M = 0x5bd1e995;

    /** The shift of MurmurHash2. */
    private static final int R = 24;

    /**
     * Only static methods.
     */
    private CurseforgeFingerprint() {
    }

    /** The size of the buffer the file is read with. */
    private static final int BUFFER = 1 << 16;

    /**
     * Reads the file twice in small pieces, first for the length without whitespace (MurmurHash2 starts with it), then
     * for the hash. The file is never held in memory as a whole, so large mods or resource packs fit into a small heap.
     *
     * @param file a file
     * @return its fingerprint as an unsigned 32-bit value
     * @throws IOException if the file can't be read
     */
    public static long of(Path file) throws IOException {
        byte[] buffer = new byte[BUFFER];
        long kept = 0;
        try (InputStream input = Files.newInputStream(file)) {
            int read;
            while ((read = input.read(buffer)) > 0) {
                for (int i = 0; i < read; i++) {
                    if (!isWhitespace(buffer[i])) {
                        kept++;
                    }
                }
            }
        }
        int hash = 1 ^ (int) kept;
        int k = 0;
        int filled = 0;
        try (InputStream input = Files.newInputStream(file)) {
            int read;
            while ((read = input.read(buffer)) > 0) {
                for (int i = 0; i < read; i++) {
                    byte value = buffer[i];
                    if (isWhitespace(value)) {
                        continue;
                    }
                    k |= (value & 0xff) << (8 * filled);
                    if (++filled == 4) {
                        hash = mix(hash, k);
                        k = 0;
                        filled = 0;
                    }
                }
            }
        }
        if (filled > 0) {
            hash ^= k;
            hash *= M;
        }
        return finish(hash);
    }

    /**
     * @param data bytes that are already without whitespace
     * @return the MurmurHash2 of the bytes with seed 1, as an unsigned 32-bit value
     */
    public static long murmur2(byte[] data) {
        int length = data.length;
        int hash = 1 ^ length;
        int index = 0;
        while (length >= 4) {
            int k = (data[index] & 0xff)
                    | (data[index + 1] & 0xff) << 8
                    | (data[index + 2] & 0xff) << 16
                    | (data[index + 3] & 0xff) << 24;
            hash = mix(hash, k);
            index += 4;
            length -= 4;
        }
        if (length == 3) {
            hash ^= (data[index + 2] & 0xff) << 16;
        }
        if (length >= 2) {
            hash ^= (data[index + 1] & 0xff) << 8;
        }
        if (length >= 1) {
            hash ^= data[index] & 0xff;
            hash *= M;
        }
        return finish(hash);
    }

    /**
     * @param hash the hash so far
     * @param k    the next four bytes, little endian
     * @return the hash with the four bytes mixed in
     */
    private static int mix(int hash, int k) {
        k *= M;
        k ^= k >>> R;
        k *= M;
        hash *= M;
        return hash ^ k;
    }

    /**
     * @param hash the hash after all bytes
     * @return the final hash as an unsigned 32-bit value
     */
    private static long finish(int hash) {
        hash ^= hash >>> 13;
        hash *= M;
        hash ^= hash >>> 15;
        return hash & 0xffffffffL;
    }

    /**
     * @param value a byte of the file
     * @return {@code true} if CurseForge leaves it out of the fingerprint
     */
    private static boolean isWhitespace(byte value) {
        return value == 9 || value == 10 || value == 13 || value == 32;
    }
}

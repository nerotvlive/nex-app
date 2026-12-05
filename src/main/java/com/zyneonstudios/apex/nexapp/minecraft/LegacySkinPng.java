package com.zyneonstudios.apex.nexapp.minecraft;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/** Converts modern square PNG skins to the classic 64 by 32 texture without desktop imaging APIs. */
final class LegacySkinPng {

    /** PNG file signature. */
    private static final byte[] SIGNATURE = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};

    /** Maximum supported texture file size. */
    private static final int LIMIT = 1024 * 1024;

    /** Utility class. */
    private LegacySkinPng() {}

    /**
     * Retains the first 32 scanlines of a non-interlaced 64 by 64 skin, preserving its PNG color format.
     * Existing classic skins and unsupported layouts are returned unchanged.
     *
     * @param png the original PNG bytes
     * @return the classic texture
     * @throws IOException if a square PNG is malformed
     */
    static byte[] classic(byte[] png) throws IOException {
        if (png.length < 33 || png.length > LIMIT || !Arrays.equals(SIGNATURE, Arrays.copyOf(png, 8))) return png;
        DataInputStream input = new DataInputStream(new ByteArrayInputStream(png, 8, png.length - 8));
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        result.write(SIGNATURE);
        DataOutputStream output = new DataOutputStream(result);
        int rowBytes = 0;
        boolean header = false;
        while (input.available() >= 12) {
            int size = input.readInt();
            if (size < 0 || size > LIMIT || size > input.available() - 8) throw new IOException("Invalid PNG chunk");
            byte[] type = input.readNBytes(4);
            byte[] content = input.readNBytes(size);
            input.readInt();
            switch (new String(type, StandardCharsets.US_ASCII)) {
                case "IHDR" -> {
                    if (header || size != 13) throw new IOException("Invalid PNG header");
                    ByteBuffer dimensions = ByteBuffer.wrap(content);
                    if (dimensions.getInt() != 64 || dimensions.getInt() != 64 || content[12] != 0) return png;
                    int channels = switch (content[9]) {
                        case 0, 3 -> 1;
                        case 2 -> 3;
                        case 4 -> 2;
                        case 6 -> 4;
                        default -> 0;
                    };
                    int depth = Byte.toUnsignedInt(content[8]);
                    if (channels == 0 || depth == 0 || depth > 16) return png;
                    rowBytes = 1 + (64 * channels * depth + 7) / 8;
                    dimensions.putInt(4, 32);
                    chunk(output, type, content);
                    header = true;
                }
                case "PLTE", "tRNS" -> chunk(output, type, content);
                case "IDAT" -> data.write(content);
                case "IEND" -> {
                    if (!header || data.size() == 0) throw new IOException("Incomplete PNG");
                    byte[] pixels;
                    try (InflaterInputStream decoded = new InflaterInputStream(new ByteArrayInputStream(data.toByteArray()))) {
                        pixels = decoded.readNBytes(rowBytes * 64 + 1);
                    }
                    if (pixels.length != rowBytes * 64) throw new IOException("Invalid PNG scanlines");
                    ByteArrayOutputStream compressed = new ByteArrayOutputStream();
                    try (DeflaterOutputStream encoded = new DeflaterOutputStream(compressed)) {
                        encoded.write(pixels, 0, rowBytes * 32);
                    }
                    chunk(output, "IDAT".getBytes(StandardCharsets.US_ASCII), compressed.toByteArray());
                    chunk(output, type, new byte[0]);
                    return result.toByteArray();
                }
                default -> {}
            }
        }
        throw new IOException("Incomplete PNG");
    }

    /**
     * Writes a PNG chunk with its recalculated CRC.
     *
     * @param output the PNG output
     * @param type four-byte chunk type
     * @param content chunk payload
     * @throws IOException if writing fails
     */
    private static void chunk(DataOutputStream output, byte[] type, byte[] content) throws IOException {
        CRC32 crc = new CRC32();
        crc.update(type);
        crc.update(content);
        output.writeInt(content.length);
        output.write(type);
        output.write(content);
        output.writeInt((int) crc.getValue());
    }
}

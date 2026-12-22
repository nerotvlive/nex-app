package com.zyneonstudios.apex.nexapp.integrations.discord;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * A frame of the Discord IPC protocol: opcode and length as little endian integers, followed by JSON.
 *
 * @param opcode  the frame type
 * @param payload the JSON payload
 */
public record DiscordFrame(DiscordOpcode opcode, byte[] payload) {

    /** The size of the header: the opcode and the length of the payload, both 32 bit little endian. */
    static final int HEADER_SIZE = 8;
    /** The largest payload that is accepted. */
    static final int MAX_PAYLOAD_SIZE = 1024 * 1024;

    /** @return the frame as bytes: opcode, length and payload */
    ByteBuffer encode() {
        ByteBuffer buffer = ByteBuffer.allocate(HEADER_SIZE + payload.length).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(opcode.getCode()).putInt(payload.length).put(payload).flip();
        return buffer;
    }

    /**
     * @param header the eight bytes of a header
     * @return the opcode and the length of the payload
     * @throws IOException if the length is negative or too large
     */
    static int[] decodeHeader(ByteBuffer header) throws IOException {
        header.order(ByteOrder.LITTLE_ENDIAN).flip();
        int opcode = header.getInt();
        int length = header.getInt();
        if (length < 0 || length > MAX_PAYLOAD_SIZE) throw new IOException("Invalid Discord frame length: " + length);
        return new int[]{opcode, length};
    }
}

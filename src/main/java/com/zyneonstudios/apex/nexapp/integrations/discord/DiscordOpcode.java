package com.zyneonstudios.apex.nexapp.integrations.discord;

/** Frame types of the Discord IPC protocol. */
public enum DiscordOpcode {

    /** Starts the connection. */
    HANDSHAKE(0),
    /** An ordinary message. */
    FRAME(1),
    /** Closes the connection. */
    CLOSE(2),
    /** Asks whether the other side is still there. */
    PING(3),
    /** Answers a ping. */
    PONG(4);

    /** The number of the opcode in the protocol. */
    private final int code;

    /** @param code the numeric opcode */
    DiscordOpcode(int code) {
        this.code = code;
    }

    /**
     * @return the numeric opcode
     */
    public int getCode() {
        return code;
    }

    /**
     * @param code a numeric opcode
     * @return the opcode
     * @throws IllegalArgumentException if the code is unknown
     */
    public static DiscordOpcode of(int code) {
        for (DiscordOpcode opcode : values()) {
            if (opcode.code == code) return opcode;
        }
        throw new IllegalArgumentException("Unknown Discord opcode: " + code);
    }
}

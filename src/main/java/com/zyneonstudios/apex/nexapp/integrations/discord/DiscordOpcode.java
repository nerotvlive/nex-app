package com.zyneonstudios.apex.nexapp.integrations.discord;

/** Frame types of the Discord IPC protocol. */
public enum DiscordOpcode {

    HANDSHAKE(0),
    FRAME(1),
    CLOSE(2),
    PING(3),
    PONG(4);

    /** The number of the opcode in the protocol. */
    private final int code;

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

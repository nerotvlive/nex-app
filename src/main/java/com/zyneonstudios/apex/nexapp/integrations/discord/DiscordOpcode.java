package com.zyneonstudios.apex.nexapp.integrations.discord;

public enum DiscordOpcode {

    HANDSHAKE(0),
    FRAME(1),
    CLOSE(2),
    PING(3),
    PONG(4);

    private final int code;

    DiscordOpcode(int code) {
        this.code = code;
    }

    public int getCode() {
        return code;
    }

    public static DiscordOpcode of(int code) {
        for (DiscordOpcode opcode : values()) {
            if (opcode.code == code) return opcode;
        }
        throw new IllegalArgumentException("Unknown Discord opcode: " + code);
    }
}

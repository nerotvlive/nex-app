package com.zyneonstudios.apex.nexapp.integrations.discord;

import java.io.Closeable;
import java.io.IOException;
import java.util.Locale;

public interface DiscordTransport extends Closeable {

    int MAX_PIPES = 10;

    void write(DiscordFrame frame) throws IOException;

    DiscordFrame read() throws IOException;

    boolean isOpen();

    static DiscordTransport connect() throws IOException {
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        return os.contains("win") ? WindowsDiscordTransport.connect() : UnixDiscordTransport.connect();
    }
}

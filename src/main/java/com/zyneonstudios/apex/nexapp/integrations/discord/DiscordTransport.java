package com.zyneonstudios.apex.nexapp.integrations.discord;

import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;

import java.io.Closeable;
import java.io.IOException;

public interface DiscordTransport extends Closeable {

    int MAX_PIPES = 10;

    void write(DiscordFrame frame) throws IOException;

    DiscordFrame read() throws IOException;

    boolean isOpen();

    static DiscordTransport connect() throws IOException {
        return OperatingSystem.isWindows() ? WindowsDiscordTransport.connect() : UnixDiscordTransport.connect();
    }
}

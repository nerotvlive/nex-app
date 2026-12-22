package com.zyneonstudios.apex.nexapp.integrations.discord;

import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;

import java.io.Closeable;
import java.io.IOException;

/** The connection to the Discord client: a Unix domain socket on Linux and macOS, a named pipe on Windows. */
public interface DiscordTransport extends Closeable {

    /** How many pipes or sockets Discord may use, {@code discord-ipc-0} to {@code discord-ipc-9}. */
    int MAX_PIPES = 10;

    /**
     * @param frame the frame to send
     * @throws IOException if the connection is closed
     */
    void write(DiscordFrame frame) throws IOException;

    /**
     * Blocks until a frame arrives.
     *
     * @return the frame
     * @throws IOException if the connection is closed
     */
    DiscordFrame read() throws IOException;

    /**
     * @return {@code true} while the connection is open
     */
    boolean isOpen();

    /**
     * Connects to the first Discord client found.
     *
     * @return the connection
     * @throws IOException if no Discord client is running
     */
    static DiscordTransport connect() throws IOException {
        return OperatingSystem.isWindows() ? WindowsDiscordTransport.connect() : UnixDiscordTransport.connect();
    }
}

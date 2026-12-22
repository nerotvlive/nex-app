package com.zyneonstudios.apex.nexapp.integrations.discord;

import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Connects through the Unix domain socket of Discord, including the Flatpak and Snap locations. */
final class UnixDiscordTransport implements DiscordTransport {

    /** The environment variables that may point to the folder with the socket. */
    private static final String[] ENVIRONMENT = {"XDG_RUNTIME_DIR", "TMPDIR", "TMP", "TEMP"};
    /** The places of the socket below that folder, also those of Flatpak and Snap installations. */
    private static final String[] SUBDIRECTORIES = {"", "app/com.discordapp.Discord", "app/com.discordapp.DiscordCanary", "app/com.discordapp.DiscordPTB", "app/dev.vencord.Vesktop", "snap.discord", "snap.discord-canary"};

    /** The socket. */
    private final SocketChannel channel;
    /** Keeps frames written by several threads apart. */
    private final Object writeLock = new Object();

    /** @param channel the connected socket */
    private UnixDiscordTransport(SocketChannel channel) {
        this.channel = channel;
    }

    /**
     * @return a connection to the first socket that answers
     * @throws IOException if no Discord client listens
     */
    static UnixDiscordTransport connect() throws IOException {
        IOException last = null;
        for (Path socket : candidates()) {
            SocketChannel channel = null;
            try {
                channel = SocketChannel.open(StandardProtocolFamily.UNIX);
                channel.connect(UnixDomainSocketAddress.of(socket));
                return new UnixDiscordTransport(channel);
            } catch (IOException e) {
                if (channel != null) channel.close();
                last = e;
            }
        }
        throw last != null ? last : new IOException("Discord is not running");
    }

    /**
     * @return the sockets Discord may listen on, {@code discord-ipc-0} to {@code discord-ipc-9} in each place
     */
    private static List<Path> candidates() {
        Set<Path> directories = new LinkedHashSet<>();
        for (String variable : ENVIRONMENT) {
            String value = System.getenv(variable);
            if (value != null && !value.isBlank()) directories.add(Path.of(value));
        }
        directories.add(Path.of("/tmp"));
        List<Path> sockets = new ArrayList<>();
        for (int i = 0; i < MAX_PIPES; i++) {
            for (Path directory : directories) {
                for (String subdirectory : SUBDIRECTORIES) {
                    Path socket = directory.resolve(subdirectory).resolve("discord-ipc-" + i);
                    if (Files.exists(socket) && !sockets.contains(socket)) sockets.add(socket);
                }
            }
        }
        return sockets;
    }

    @Override
    public void write(DiscordFrame frame) throws IOException {
        ByteBuffer buffer = frame.encode();
        synchronized (writeLock) {
            while (buffer.hasRemaining()) channel.write(buffer);
        }
    }

    @Override
    public DiscordFrame read() throws IOException {
        int[] header = DiscordFrame.decodeHeader(readFully(DiscordFrame.HEADER_SIZE));
        ByteBuffer payload = readFully(header[1]);
        return new DiscordFrame(DiscordOpcode.of(header[0]), payload.array());
    }

    /**
     * @param length how many bytes to read
     * @return the bytes
     * @throws IOException if the connection closes before
     */
    private ByteBuffer readFully(int length) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(length);
        while (buffer.hasRemaining()) {
            if (channel.read(buffer) < 0) throw new IOException("Discord closed the connection");
        }
        return buffer;
    }

    @Override
    public boolean isOpen() {
        return channel.isOpen();
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }
}

package com.zyneonstudios.apex.nexapp.app.instance;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;

/**
 * Makes sure only one NEX App runs per port.
 * <p>
 * The first instance listens on a Unix domain socket in the data directory. Later instances send their command line
 * to it and exit, so opening a skin file while NEX App runs opens it in the running instance.
 */
public class InstanceManager {

    private static final Logger LOGGER = Logger.get("Instance");

    private static final int MAX_MESSAGE_SIZE = 1024 * 1024;
    private static final long LAUNCH_TIMEOUT = 60_000;
    private static final int MAX_SOCKET_PATH = 100;

    private static ServerSocketChannel server;
    private static Path socket;
    private static Consumer<LaunchRequest> handler;

    /**
     * Becomes the running instance or forwards the launch to the running one.
     *
     * @param port the port of the local server, each port has its own instance
     * @param args the command line of this process
     * @return {@code true} if this process is the running instance and should start, {@code false} if the launch was
     * forwarded and this process should exit
     */
    public static boolean claim(int port, String[] args) {
        socket = socketPath(port);
        try {
            Files.createDirectories(socket.getParent());
            Path legacy = legacySocketPath(port);
            if (Files.exists(legacy)) {
                if (forward(legacy, args)) return false;
                Files.deleteIfExists(legacy);
            }
            if (Files.exists(socket)) {
                if (forward(socket, args)) return false;
                Files.deleteIfExists(socket);
            }
            try {
                server = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
                server.bind(UnixDomainSocketAddress.of(socket));
            } catch (IOException e) {
                if (server != null) server.close();
                server = null;
                if (forward(socket, args)) return false;
                throw e;
            }
            hide(socket);
            Runtime.getRuntime().addShutdownHook(new Thread(InstanceManager::release));
            Thread.ofPlatform().daemon().name("nex-instance").start(InstanceManager::listen);
        } catch (Exception e) {
            LOGGER.warn("Single instance lock unavailable: " + e.getMessage());
        }
        return true;
    }

    /**
     * @param port the port of the local server
     * @return the hidden socket file, {@code .instance-<port>.sock} in the app directory or, if that path is too long
     * for a socket, {@code .nex-app-<port>.sock} in the temp directory
     */
    private static Path socketPath(int port) {
        Path path = Main.getAppDirectory().resolve(".instance-" + port + ".sock");
        if (path.toString().getBytes(StandardCharsets.UTF_8).length < MAX_SOCKET_PATH) return path;
        return Path.of(System.getProperty("java.io.tmpdir"), ".nex-app-" + port + ".sock");
    }

    /**
     * @param port the port of the local server
     * @return the socket file of older versions, used to hand launches to a running older version
     */
    private static Path legacySocketPath(int port) {
        Path path = Main.getAppDirectory().resolve("instance-" + port + ".sock");
        if (path.toString().getBytes(StandardCharsets.UTF_8).length < MAX_SOCKET_PATH) return path;
        return Path.of(System.getProperty("java.io.tmpdir"), "nex-app-" + port + ".sock");
    }

    /**
     * Hides the socket file on Windows, on macOS and Linux the leading dot hides it. Failures are ignored.
     *
     * @param path the socket file
     */
    private static void hide(Path path) {
        if (!OperatingSystem.isWindows()) return;
        try {
            Files.setAttribute(path, "dos:hidden", true);
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Could not hide the instance socket: " + e.getMessage());
        }
    }

    /**
     * @param handler receives the launches forwarded by later instances
     */
    public static void setHandler(Consumer<LaunchRequest> handler) {
        InstanceManager.handler = handler;
    }

    private static boolean forward(Path target, String[] args) {
        try (SocketChannel channel = SocketChannel.open(UnixDomainSocketAddress.of(target))) {
            allowForeground();
            Map<String, Object> message = new LinkedHashMap<>();
            message.put("cwd", Path.of("").toAbsolutePath().toString());
            message.put("args", Arrays.stream(args).filter(Objects::nonNull).toList());
            ByteBuffer buffer = ByteBuffer.wrap(Json.mapper().writeValueAsString(message).getBytes(StandardCharsets.UTF_8));
            while (buffer.hasRemaining()) channel.write(buffer);
            channel.shutdownOutput();
            channel.read(ByteBuffer.allocate(8));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static void listen() {
        while (server != null && server.isOpen()) {
            try (SocketChannel client = server.accept()) {
                String message = read(client);
                client.write(ByteBuffer.wrap("ok".getBytes(StandardCharsets.UTF_8)));
                LaunchRequest request = parse(message);
                if (request != null) Thread.ofPlatform().name("nex-instance-request").start(() -> dispatch(request));
            } catch (Exception e) {
                if (server != null && server.isOpen()) LOGGER.warn("Failed to receive launch request: " + e.getMessage());
            }
        }
    }

    private static String read(SocketChannel client) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteBuffer buffer = ByteBuffer.allocate(8192);
        while (client.read(buffer) >= 0) {
            buffer.flip();
            out.write(buffer.array(), 0, buffer.limit());
            buffer.clear();
            if (out.size() > MAX_MESSAGE_SIZE) throw new IOException("Launch request too large");
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private static LaunchRequest parse(String message) {
        try {
            Map<?, ?> data = Json.mapper().readValue(message, Map.class);
            Object cwd = data.get("cwd");
            List<String> args = new ArrayList<>();
            if (data.get("args") instanceof List<?> list) {
                for (Object arg : list) if (arg != null) args.add(arg.toString());
            }
            return LaunchRequest.parse(args.toArray(String[]::new), cwd == null ? null : Path.of(cwd.toString()));
        } catch (Exception e) {
            LOGGER.warn("Invalid launch request: " + e.getMessage());
            return null;
        }
    }

    private static void dispatch(LaunchRequest request) {
        long deadline = System.currentTimeMillis() + LAUNCH_TIMEOUT;
        while (handler == null || Main.getNEXApp() == null || !Main.getNEXApp().isLaunched()) {
            if (System.currentTimeMillis() > deadline) return;
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                return;
            }
        }
        try {
            handler.accept(request);
        } catch (Exception e) {
            LOGGER.error("Failed to handle launch request: " + e.getMessage());
        }
    }

    private static void allowForeground() {
        if (!OperatingSystem.isWindows()) return;
        try {
            SymbolLookup user32 = SymbolLookup.libraryLookup("user32", Arena.global());
            MethodHandle allow = Linker.nativeLinker().downcallHandle(user32.find("AllowSetForegroundWindow").orElseThrow(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
            int result = (int) allow.invokeExact(-1);
        } catch (Throwable e) {
            LOGGER.warn("Failed to pass foreground rights: " + e.getMessage());
        }
    }

    private static void release() {
        try {
            if (server != null) server.close();
            if (socket != null) Files.deleteIfExists(socket);
        } catch (IOException ignored) {
        }
    }
}

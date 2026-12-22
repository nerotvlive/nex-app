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
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Makes sure only one NEX App runs per application directory.
 * <p>
 * Ownership is a lock on a file in the application directory, which the operating system releases when the process
 * ends, however it ends. The owner listens on a Unix domain socket next to it. Later instances send their command line
 * to that socket and exit, so opening a skin file while NEX App runs opens it in the running instance.
 */
public class InstanceManager {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Instance");

    /** The largest launch request another start may send, in bytes. */
    private static final int MAX_MESSAGE_SIZE = 1024 * 1024;
    /** How long a launch request waits for the application to be ready, in milliseconds. */
    private static final long LAUNCH_TIMEOUT = 60_000;

    /**
     * How long a forwarding process is kept waiting for its launch to be handled, in milliseconds. While it waits, the
     * running instance may bring a new window to the front with the foreground rights the forwarding process passed on;
     * on Windows they expire with that process.
     */
    private static final long ANSWER_TIMEOUT = 15_000;
    /** The longest socket path the systems accept. */
    private static final int MAX_SOCKET_PATH = 100;
    /** How often a second start tries to reach the running one. */
    private static final int FORWARD_ATTEMPTS = 25;
    /** The pause between those tries, in milliseconds. */
    private static final long FORWARD_DELAY = 200;

    /** The socket the running instance listens on. */
    private static ServerSocketChannel server;
    /** The channel of the lock file. */
    private static FileChannel lockChannel;
    /** The lock that marks the running instance. */
    private static FileLock lock;
    /** The path of the socket. */
    private static Path socket;
    /** Handles the launch requests of later starts. */
    private static Consumer<LaunchRequest> handler;

    /**
     * Only static methods.
     */
    private InstanceManager() {
    }

    /**
     * Becomes the running instance or forwards the launch to the running one.
     *
     * @param args the command line of this process
     * @return {@code true} if this process is the running instance and should start, {@code false} if the launch was
     * forwarded and this process should exit
     */
    public static boolean claim(String[] args) {
        try {
            Path directory = Main.getAppDirectory();
            Files.createDirectories(directory);
            socket = socketPath(directory);
            if (acquire(directory.resolve(".instance.lock"))) {
                open();
                return true;
            }
            for (int attempt = 0; attempt < FORWARD_ATTEMPTS; attempt++) {
                if (forward(socket, args)) return false;
                Thread.sleep(FORWARD_DELAY);
            }
            LOGGER.warn("The running instance did not answer, starting anyway");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            LOGGER.warn("Single instance lock unavailable: " + e.getMessage());
        }
        return true;
    }

    /**
     * Tries to take the ownership lock.
     *
     * @param file the lock file
     * @return {@code true} if this process now owns the lock, {@code false} if another instance holds it
     * @throws IOException if the lock file cannot be opened
     */
    private static boolean acquire(Path file) throws IOException {
        FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            FileLock acquired = channel.tryLock();
            if (acquired == null) {
                channel.close();
                return false;
            }
            lockChannel = channel;
            lock = acquired;
            hide(file);
            return true;
        } catch (OverlappingFileLockException e) {
            channel.close();
            return false;
        }
    }

    /**
     * Starts listening for launches of later instances. A socket file left by a crashed instance is replaced, since the
     * lock proves nobody owns it.
     *
     * @throws IOException if the socket cannot be bound
     */
    private static void open() throws IOException {
        Files.deleteIfExists(socket);
        server = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
        server.bind(UnixDomainSocketAddress.of(socket));
        hide(socket);
        Runtime.getRuntime().addShutdownHook(new Thread(InstanceManager::release));
        Thread.ofPlatform().daemon().name("nex-instance").start(InstanceManager::listen);
    }

    /**
     * @param directory the application directory
     * @return the hidden socket file {@code .instance.sock} in the application directory or, if that path is too long
     * for a socket, a file in the temp directory named after a hash of the application directory
     */
    private static Path socketPath(Path directory) {
        Path path = directory.resolve(".instance.sock");
        if (path.toString().getBytes(StandardCharsets.UTF_8).length < MAX_SOCKET_PATH) return path;
        String hash = Integer.toHexString(directory.toAbsolutePath().normalize().toString().hashCode());
        return Path.of(System.getProperty("java.io.tmpdir"), ".nex-app-" + hash + ".sock");
    }

    /**
     * Hides a file on Windows, on macOS and Linux the leading dot hides it. Failures are ignored.
     *
     * @param path the file to hide
     */
    private static void hide(Path path) {
        if (!OperatingSystem.isWindows()) return;
        try {
            Files.setAttribute(path, "dos:hidden", true);
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Could not hide the instance file: " + e.getMessage());
        }
    }

    /**
     * @param handler receives the launches forwarded by later instances
     */
    public static void setHandler(Consumer<LaunchRequest> handler) {
        InstanceManager.handler = handler;
    }

    /**
     * Hands the arguments of this start to the running instance.
     *
     * @param target the socket of the running instance
     * @param args   the arguments of this start
     * @return {@code true} if the running instance took them
     */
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

    /**
     * Accepts the launches of later instances, each one is answered on its own thread.
     */
    private static void listen() {
        while (server != null && server.isOpen()) {
            try {
                SocketChannel client = server.accept();
                Thread.ofPlatform().name("nex-instance-request").start(() -> answer(client));
            } catch (Exception e) {
                if (server != null && server.isOpen()) LOGGER.warn("Failed to receive launch request: " + e.getMessage());
            }
        }
    }

    /**
     * Reads a forwarded launch, handles it and answers only then (at most after {@link #ANSWER_TIMEOUT}), so the
     * forwarding process and its foreground rights stay alive until the requested window exists and is in front.
     *
     * @param client the connection of the forwarding process
     */
    private static void answer(SocketChannel client) {
        try (client) {
            LaunchRequest request = parse(read(client));
            if (request != null) {
                CompletableFuture<Void> handled = CompletableFuture.runAsync(() -> dispatch(request), runnable -> Thread.ofPlatform().name("nex-instance-dispatch").start(runnable));
                try {
                    handled.get(ANSWER_TIMEOUT, TimeUnit.MILLISECONDS);
                } catch (Exception e) {
                    LOGGER.debug("Answering the launch request before it was handled: " + e.getMessage());
                }
            }
            client.write(ByteBuffer.wrap("ok".getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            LOGGER.warn("Failed to answer launch request: " + e.getMessage());
        }
    }

    /**
     * @param client a connection of another start
     * @return the whole message it sent
     * @throws IOException if it can't be read or is too large
     */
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

    /**
     * @param message a launch request as JSON
     * @return the request, {@code null} if it is invalid
     */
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

    /**
     * Waits until the application is launched, at most {@link #LAUNCH_TIMEOUT}, and passes the request on.
     *
     * @param request the launch request
     */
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

    /** Allows the running instance to bring its window to the front, needed on Windows. */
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

    /** Closes the socket and releases the lock. */
    private static void release() {
        try {
            if (server != null) server.close();
            if (socket != null) Files.deleteIfExists(socket);
            if (lock != null) lock.release();
            if (lockChannel != null) lockChannel.close();
        } catch (IOException ignored) {
        }
    }
}

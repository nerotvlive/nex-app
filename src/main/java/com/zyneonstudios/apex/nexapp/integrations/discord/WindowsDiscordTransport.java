package com.zyneonstudios.apex.nexapp.integrations.discord;

import com.zyneonstudios.apex.nexapp.logging.Logger;

import java.io.IOException;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * Connects through the named pipe of Discord using the Windows API over FFM.
 * <p>
 * Reads only happen when {@code PeekNamedPipe} reports data, so a waiting read never blocks a write on the same pipe.
 */
final class WindowsDiscordTransport implements DiscordTransport {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Discord");

    /** The access right to read the pipe. */
    private static final int GENERIC_READ = 0x80000000;
    /** The access right to write the pipe. */
    private static final int GENERIC_WRITE = 0x40000000;
    /** Opens the pipe only if it exists. */
    private static final int OPEN_EXISTING = 3;
    /** What {@code CreateFileW} returns on failure. */
    private static final long INVALID_HANDLE_VALUE = -1L;
    /** How long a read waits between two looks at the pipe, in milliseconds. */
    private static final long POLL_INTERVAL = 25;

    /** {@code CreateFileW} of kernel32. */
    private static MethodHandle createFile;
    /** {@code ReadFile} of kernel32. */
    private static MethodHandle readFile;
    /** {@code WriteFile} of kernel32. */
    private static MethodHandle writeFile;
    /** {@code PeekNamedPipe} of kernel32. */
    private static MethodHandle peekNamedPipe;
    /** {@code CloseHandle} of kernel32. */
    private static MethodHandle closeHandle;

    /** The handle of the pipe. */
    private final MemorySegment handle;
    /** Guards the handle. */
    private final Object lock = new Object();
    /** {@code false} after {@link #close()}. */
    private boolean open = true;

    /** @param handle the open pipe */
    private WindowsDiscordTransport(MemorySegment handle) {
        this.handle = handle;
    }

    /** Loads the functions of kernel32 once. */
    private static synchronized void init() {
        if (createFile != null) return;
        Linker linker = Linker.nativeLinker();
        SymbolLookup kernel32 = SymbolLookup.libraryLookup("kernel32", Arena.global());
        createFile = linker.downcallHandle(kernel32.find("CreateFileW").orElseThrow(), FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
        readFile = linker.downcallHandle(kernel32.find("ReadFile").orElseThrow(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
        writeFile = linker.downcallHandle(kernel32.find("WriteFile").orElseThrow(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
        peekNamedPipe = linker.downcallHandle(kernel32.find("PeekNamedPipe").orElseThrow(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
        closeHandle = linker.downcallHandle(kernel32.find("CloseHandle").orElseThrow(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
    }

    /**
     * @return a connection to the first pipe that answers
     * @throws IOException if no Discord client listens
     */
    static WindowsDiscordTransport connect() throws IOException {
        try {
            init();
        } catch (Throwable e) {
            throw new IOException("Named pipes are not available: " + e.getMessage(), e);
        }
        for (int i = 0; i < MAX_PIPES; i++) {
            try (Arena arena = Arena.ofConfined()) {
                MemorySegment path = arena.allocateFrom("\\\\.\\pipe\\discord-ipc-" + i, StandardCharsets.UTF_16LE);
                MemorySegment handle = (MemorySegment) createFile.invokeExact(path, GENERIC_READ | GENERIC_WRITE, 0, MemorySegment.NULL, OPEN_EXISTING, 0, MemorySegment.NULL);
                if (handle.address() != INVALID_HANDLE_VALUE && handle.address() != 0) return new WindowsDiscordTransport(handle);
            } catch (Throwable e) {
                throw new IOException("Failed to open the Discord pipe: " + e.getMessage(), e);
            }
        }
        throw new IOException("Discord is not running");
    }

    @Override
    public void write(DiscordFrame frame) throws IOException {
        ByteBuffer buffer = frame.encode();
        synchronized (lock) {
            ensureOpen();
            try (Arena arena = Arena.ofConfined()) {
                MemorySegment data = arena.allocate(buffer.remaining());
                data.copyFrom(MemorySegment.ofBuffer(buffer));
                MemorySegment written = arena.allocate(ValueLayout.JAVA_INT);
                long offset = 0;
                while (offset < data.byteSize()) {
                    int result = (int) writeFile.invokeExact(handle, data.asSlice(offset), (int) (data.byteSize() - offset), written, MemorySegment.NULL);
                    if (result == 0) throw new IOException("Failed to write to the Discord pipe");
                    offset += written.get(ValueLayout.JAVA_INT, 0);
                }
            } catch (IOException e) {
                throw e;
            } catch (Throwable e) {
                throw new IOException(e.getMessage(), e);
            }
        }
    }

    @Override
    public DiscordFrame read() throws IOException {
        int[] header = DiscordFrame.decodeHeader(readFully(DiscordFrame.HEADER_SIZE));
        return new DiscordFrame(DiscordOpcode.of(header[0]), readFully(header[1]).array());
    }

    /**
     * @param length how many bytes to read
     * @return the bytes
     * @throws IOException if the pipe closes before
     */
    private ByteBuffer readFully(int length) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(length);
        while (buffer.hasRemaining()) {
            int read = readAvailable(buffer);
            if (read == 0) {
                try {
                    Thread.sleep(POLL_INTERVAL);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted while reading from Discord", e);
                }
            }
        }
        return buffer;
    }

    /**
     * Reads what the pipe has without blocking.
     *
     * @param buffer receives the bytes
     * @return how many bytes were read
     * @throws IOException if the pipe broke
     */
    private int readAvailable(ByteBuffer buffer) throws IOException {
        synchronized (lock) {
            ensureOpen();
            try (Arena arena = Arena.ofConfined()) {
                MemorySegment available = arena.allocate(ValueLayout.JAVA_INT);
                int peeked = (int) peekNamedPipe.invokeExact(handle, MemorySegment.NULL, 0, MemorySegment.NULL, available, MemorySegment.NULL);
                if (peeked == 0) throw new IOException("Discord closed the connection");
                int count = Math.min(available.get(ValueLayout.JAVA_INT, 0), buffer.remaining());
                if (count <= 0) return 0;
                MemorySegment data = arena.allocate(count);
                MemorySegment read = arena.allocate(ValueLayout.JAVA_INT);
                int result = (int) readFile.invokeExact(handle, data, count, read, MemorySegment.NULL);
                if (result == 0) throw new IOException("Failed to read from the Discord pipe");
                int bytes = read.get(ValueLayout.JAVA_INT, 0);
                buffer.put(data.asSlice(0, bytes).toArray(ValueLayout.JAVA_BYTE));
                return bytes;
            } catch (IOException e) {
                throw e;
            } catch (Throwable e) {
                throw new IOException(e.getMessage(), e);
            }
        }
    }

    /**
     * @throws IOException if the pipe was closed
     */
    private void ensureOpen() throws IOException {
        if (!open) throw new IOException("The Discord pipe is closed");
    }

    @Override
    public boolean isOpen() {
        synchronized (lock) {
            return open;
        }
    }

    @Override
    public void close() {
        synchronized (lock) {
            if (!open) return;
            open = false;
            try {
                int result = (int) closeHandle.invokeExact(handle);
            } catch (Throwable e) {
                LOGGER.warn("Failed to close the pipe: " + e.getMessage());
            }
        }
    }
}

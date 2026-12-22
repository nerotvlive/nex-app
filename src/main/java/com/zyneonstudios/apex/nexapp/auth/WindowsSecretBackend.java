package com.zyneonstudios.apex.nexapp.auth;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.VarHandle;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/**
 * Stores secrets as files encrypted with the Windows Data Protection API (DPAPI).
 * <p>
 * DPAPI binds the encryption to the Windows user account, the files can't be decrypted by other users or on another
 * computer. This is the same protection the Windows Credential Manager uses, but without its size limit of 2560
 * bytes per entry.
 */
final class WindowsSecretBackend implements SecretBackend {

    /** The extension of the secret files. */
    private static final String EXTENSION = ".secret";
    /** {@code CRYPTPROTECT_UI_FORBIDDEN}. */
    private static final int CRYPTPROTECT_UI_FORBIDDEN = 0x1;
    /** The extra entropy for DPAPI. */
    private static final byte[] ENTROPY = "com.zyneonstudios.apex.nexapp".getBytes(StandardCharsets.UTF_8);
    /** The layout of a {@code DATA_BLOB}. */
    private static final StructLayout DATA_BLOB = MemoryLayout.structLayout(
            JAVA_INT.withName("cbData"),
            MemoryLayout.paddingLayout(4),
            ADDRESS.withName("pbData"));
    /** The size of a {@code DATA_BLOB}. */
    private static final VarHandle BLOB_SIZE = DATA_BLOB.varHandle(MemoryLayout.PathElement.groupElement("cbData"));
    /** The data of a {@code DATA_BLOB}. */
    private static final VarHandle BLOB_DATA = DATA_BLOB.varHandle(MemoryLayout.PathElement.groupElement("pbData"));
    /** The layout the last error is captured in. */
    private static final StructLayout CAPTURE = Linker.Option.captureStateLayout();
    /** The last error of a call. */
    private static final VarHandle LAST_ERROR = CAPTURE.varHandle(MemoryLayout.PathElement.groupElement("GetLastError"));

    /** The directory the encrypted secrets are kept in. */
    private final Path directory;
    /** {@code CryptProtectData}. */
    private final MethodHandle protect;
    /** {@code CryptUnprotectData}. */
    private final MethodHandle unprotect;
    /** {@code LocalFree}. */
    private final MethodHandle localFree;

    /**
     * @param directory the directory the encrypted files are stored in
     */
    WindowsSecretBackend(Path directory) {
        this.directory = directory;
        Arena arena = Arena.global();
        Linker linker = Linker.nativeLinker();
        SymbolLookup crypt32 = SymbolLookup.libraryLookup("crypt32.dll", arena);
        SymbolLookup kernel32 = SymbolLookup.libraryLookup("kernel32.dll", arena);
        Linker.Option lastError = Linker.Option.captureCallState("GetLastError");
        FunctionDescriptor descriptor = FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_INT, ADDRESS);
        protect = linker.downcallHandle(find(crypt32, "CryptProtectData"), descriptor, lastError);
        unprotect = linker.downcallHandle(find(crypt32, "CryptUnprotectData"), descriptor, lastError);
        localFree = linker.downcallHandle(find(kernel32, "LocalFree"), FunctionDescriptor.of(ADDRESS, ADDRESS));
    }

    @Override
    public String read(String key) {
        byte[] encrypted;
        try {
            encrypted = Files.readAllBytes(file(key));
        } catch (NoSuchFileException e) {
            return null;
        } catch (IOException e) {
            throw new SecretStoreException("Failed to read the secret file: " + e.getMessage(), e);
        }
        byte[] plain = transform(unprotect, encrypted, "decrypt");
        try {
            return new String(plain, StandardCharsets.UTF_8);
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    @Override
    public void write(String key, String secret) {
        byte[] plain = secret.getBytes(StandardCharsets.UTF_8);
        byte[] encrypted;
        try {
            encrypted = transform(protect, plain, "encrypt");
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
        Path target = file(key);
        Path temp = target.resolveSibling(target.getFileName() + ".tmp");
        try {
            Files.createDirectories(directory);
            Files.write(temp, encrypted);
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException ignored) {
            }
            throw new SecretStoreException("Failed to write the secret file: " + e.getMessage(), e);
        }
    }

    @Override
    public void delete(String key) {
        try {
            Files.deleteIfExists(file(key));
        } catch (IOException e) {
            throw new SecretStoreException("Failed to delete the secret file: " + e.getMessage(), e);
        }
    }

    @Override
    public String name() {
        return "Windows DPAPI";
    }

    /**
     * @param key a key
     * @return the file of the secret
     */
    private Path file(String key) {
        return directory.resolve(key + EXTENSION);
    }

    /**
     * @param function {@link #protect} or {@link #unprotect}
     * @param input    the bytes
     * @param action   what is done, for the message
     * @return the encrypted or decrypted bytes
     * @throws SecretStoreException if DPAPI fails
     */
    private byte[] transform(MethodHandle function, byte[] input, String action) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment inputData = arena.allocate(Math.max(1, input.length));
            MemorySegment.copy(input, 0, inputData, JAVA_BYTE, 0, input.length);
            MemorySegment in = blob(arena, inputData, input.length);
            MemorySegment entropy = blob(arena, arena.allocateFrom(JAVA_BYTE, ENTROPY), ENTROPY.length);
            MemorySegment out = arena.allocate(DATA_BLOB);
            MemorySegment state = arena.allocate(CAPTURE);
            try {
                int ok = (int) function.invokeExact(state, in, MemorySegment.NULL, entropy, MemorySegment.NULL, MemorySegment.NULL, CRYPTPROTECT_UI_FORBIDDEN, out);
                if (ok == 0) {
                    int error = (int) LAST_ERROR.get(state, 0L);
                    throw new SecretStoreException("DPAPI failed to " + action + " (error " + error + ")");
                }
                MemorySegment data = (MemorySegment) BLOB_DATA.get(out, 0L);
                int size = (int) BLOB_SIZE.get(out, 0L);
                try {
                    MemorySegment result = data.reinterpret(size);
                    byte[] bytes = result.toArray(JAVA_BYTE);
                    result.fill((byte) 0);
                    return bytes;
                } finally {
                    MemorySegment ignored = (MemorySegment) localFree.invokeExact(data);
                }
            } finally {
                inputData.fill((byte) 0);
            }
        } catch (SecretStoreException e) {
            throw e;
        } catch (Throwable e) {
            throw new SecretStoreException("DPAPI failed to " + action + ": " + e.getMessage(), e);
        }
    }

    /**
     * @param arena the memory
     * @param data  the bytes
     * @param size  their count
     * @return a {@code DATA_BLOB} pointing to them
     */
    private static MemorySegment blob(Arena arena, MemorySegment data, int size) {
        MemorySegment blob = arena.allocate(DATA_BLOB);
        BLOB_SIZE.set(blob, 0L, size);
        BLOB_DATA.set(blob, 0L, data);
        return blob;
    }

    /**
     * @param lookup a library
     * @param symbol a function name
     * @return the function
     * @throws SecretStoreException if the library has no such function
     */
    private static MemorySegment find(SymbolLookup lookup, String symbol) {
        return lookup.find(symbol).orElseThrow(() -> new SecretStoreException("Missing native symbol " + symbol));
    }
}

package com.zyneonstudios.apex.nexapp.auth;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/**
 * Stores secrets with libsecret in the Secret Service of the desktop (KWallet, GNOME Keyring, KeePassXC, ...). Inside
 * a Flatpak, libsecret uses the secret portal instead.
 */
final class LinuxSecretBackend implements SecretBackend {

    private static final String SCHEMA_NAME = "com.zyneonstudios.apex.nexapp.Secret";
    private static final long SCHEMA_SIZE = 592;
    private static final long SCHEMA_ATTRIBUTES_OFFSET = 16;
    private static final long SCHEMA_ATTRIBUTE_SIZE = 16;
    private static final int ATTRIBUTE_STRING = 0;
    private static final long ERROR_MESSAGE_OFFSET = 8;

    private final String service;
    private final MemorySegment schema;
    private final MethodHandle store;
    private final MethodHandle lookup;
    private final MethodHandle clear;
    private final MethodHandle passwordFree;
    private final MethodHandle errorFree;

    /**
     * @param service the service name the secrets are grouped under
     * @throws SecretStoreException if libsecret isn't installed
     */
    LinuxSecretBackend(String service) {
        this.service = service;
        Arena arena = Arena.global();
        SymbolLookup secret = library(arena, "libsecret-1.so.0", "libsecret-1.so");
        SymbolLookup glib = library(arena, "libglib-2.0.so.0", "libglib-2.0.so");
        Linker linker = Linker.nativeLinker();

        store = linker.downcallHandle(find(secret, "secret_password_store_sync"),
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
                Linker.Option.firstVariadicArg(6));
        lookup = linker.downcallHandle(find(secret, "secret_password_lookup_sync"),
                FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
                Linker.Option.firstVariadicArg(3));
        clear = linker.downcallHandle(find(secret, "secret_password_clear_sync"),
                FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS),
                Linker.Option.firstVariadicArg(3));
        passwordFree = linker.downcallHandle(find(secret, "secret_password_free"), FunctionDescriptor.ofVoid(ADDRESS));
        errorFree = linker.downcallHandle(find(glib, "g_error_free"), FunctionDescriptor.ofVoid(ADDRESS));

        schema = arena.allocate(SCHEMA_SIZE, 8);
        schema.set(ADDRESS, 0, arena.allocateFrom(SCHEMA_NAME));
        schema.set(JAVA_INT, 8, 0);
        setAttribute(arena, 0, "service");
        setAttribute(arena, 1, "account");
    }

    private void setAttribute(Arena arena, int index, String name) {
        long offset = SCHEMA_ATTRIBUTES_OFFSET + index * SCHEMA_ATTRIBUTE_SIZE;
        schema.set(ADDRESS, offset, arena.allocateFrom(name));
        schema.set(JAVA_INT, offset + 8, ATTRIBUTE_STRING);
    }

    @Override
    public String read(String key) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment error = arena.allocate(ADDRESS);
            MemorySegment result = (MemorySegment) lookup.invokeExact(schema, MemorySegment.NULL, error,
                    arena.allocateFrom("service"), arena.allocateFrom(service),
                    arena.allocateFrom("account"), arena.allocateFrom(key), MemorySegment.NULL);
            checkError(error, "read");
            if (result.equals(MemorySegment.NULL)) return null;
            try {
                return result.reinterpret(Long.MAX_VALUE).getString(0, StandardCharsets.UTF_8);
            } finally {
                passwordFree.invokeExact(result);
            }
        } catch (SecretStoreException e) {
            throw e;
        } catch (Throwable e) {
            throw new SecretStoreException("libsecret failed to read: " + e.getMessage(), e);
        }
    }

    @Override
    public void write(String key, String secret) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment error = arena.allocate(ADDRESS);
            MemorySegment password = arena.allocateFrom(secret, StandardCharsets.UTF_8);
            try {
                int stored = (int) store.invokeExact(schema, MemorySegment.NULL, arena.allocateFrom("NEX App (" + key + ")"),
                        password, MemorySegment.NULL, error,
                        arena.allocateFrom("service"), arena.allocateFrom(service),
                        arena.allocateFrom("account"), arena.allocateFrom(key), MemorySegment.NULL);
                checkError(error, "write");
                if (stored == 0) throw new SecretStoreException("libsecret didn't store the secret");
            } finally {
                password.fill((byte) 0);
            }
        } catch (SecretStoreException e) {
            throw e;
        } catch (Throwable e) {
            throw new SecretStoreException("libsecret failed to write: " + e.getMessage(), e);
        }
    }

    @Override
    public void delete(String key) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment error = arena.allocate(ADDRESS);
            int cleared = (int) clear.invokeExact(schema, MemorySegment.NULL, error,
                    arena.allocateFrom("service"), arena.allocateFrom(service),
                    arena.allocateFrom("account"), arena.allocateFrom(key), MemorySegment.NULL);
            checkError(error, "delete");
        } catch (SecretStoreException e) {
            throw e;
        } catch (Throwable e) {
            throw new SecretStoreException("libsecret failed to delete: " + e.getMessage(), e);
        }
    }

    @Override
    public String name() {
        return "libsecret";
    }

    private void checkError(MemorySegment errorPointer, String action) throws Throwable {
        MemorySegment error = errorPointer.get(ADDRESS, 0);
        if (error.equals(MemorySegment.NULL)) return;
        String message;
        try {
            MemorySegment text = error.reinterpret(ERROR_MESSAGE_OFFSET + ADDRESS.byteSize()).get(ADDRESS, ERROR_MESSAGE_OFFSET);
            message = text.equals(MemorySegment.NULL) ? "unknown error" : text.reinterpret(Long.MAX_VALUE).getString(0, StandardCharsets.UTF_8);
        } finally {
            errorFree.invokeExact(error);
        }
        throw new SecretStoreException("libsecret failed to " + action + ": " + message);
    }

    private static SymbolLookup library(Arena arena, String... names) {
        IllegalArgumentException last = null;
        for (String name : names) {
            try {
                return SymbolLookup.libraryLookup(name, arena);
            } catch (IllegalArgumentException e) {
                last = e;
            }
        }
        throw new SecretStoreException(names[0] + " is not installed", last);
    }

    private static MemorySegment find(SymbolLookup lookup, String symbol) {
        return lookup.find(symbol).orElseThrow(() -> new SecretStoreException("Missing native symbol " + symbol));
    }
}

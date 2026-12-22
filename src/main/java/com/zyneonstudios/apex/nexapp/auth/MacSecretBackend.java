package com.zyneonstudios.apex.nexapp.auth;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/**
 * Stores secrets as generic passwords in the macOS Keychain, using the {@code SecItem} functions of the Security
 * framework.
 */
final class MacSecretBackend implements SecretBackend {

    /** The Security framework. */
    private static final String SECURITY = "/System/Library/Frameworks/Security.framework/Security";
    /** The Core Foundation framework. */
    private static final String CORE_FOUNDATION = "/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation";
    /** {@code kCFStringEncodingUTF8}. */
    private static final int UTF8 = 0x08000100;
    /** {@code errSecSuccess}. */
    private static final int SUCCESS = 0;
    /** {@code errSecItemNotFound}. */
    private static final int ITEM_NOT_FOUND = -25300;
    /** {@code errSecDuplicateItem}. */
    private static final int DUPLICATE_ITEM = -25299;

    /** The service the secrets belong to. */
    private final String service;
    /** {@code CFStringCreateWithCString}. */
    private final MethodHandle stringCreate;
    /** {@code CFDataCreate}. */
    private final MethodHandle dataCreate;
    /** {@code CFDataGetLength}. */
    private final MethodHandle dataLength;
    /** {@code CFDataGetBytePtr}. */
    private final MethodHandle dataBytes;
    /** {@code CFDictionaryCreate}. */
    private final MethodHandle dictionaryCreate;
    /** {@code CFRelease}. */
    private final MethodHandle release;
    /** {@code SecItemCopyMatching}. */
    private final MethodHandle copyMatching;
    /** {@code SecItemAdd}. */
    private final MethodHandle add;
    /** {@code SecItemUpdate}. */
    private final MethodHandle update;
    /** {@code SecItemDelete}. */
    private final MethodHandle remove;
    /** {@code kCFTypeDictionaryKeyCallBacks}. */
    private final MemorySegment keyCallbacks;
    /** {@code kCFTypeDictionaryValueCallBacks}. */
    private final MemorySegment valueCallbacks;
    /** {@code kCFBooleanTrue}. */
    private final MemorySegment booleanTrue;
    /** {@code kSecClass}. */
    private final MemorySegment secClass;
    /** {@code kSecClassGenericPassword}. */
    private final MemorySegment secClassGenericPassword;
    /** {@code kSecAttrService}. */
    private final MemorySegment secAttrService;
    /** {@code kSecAttrAccount}. */
    private final MemorySegment secAttrAccount;
    /** {@code kSecAttrLabel}. */
    private final MemorySegment secAttrLabel;
    /** {@code kSecValueData}. */
    private final MemorySegment secValueData;
    /** {@code kSecReturnData}. */
    private final MemorySegment secReturnData;
    /** {@code kSecMatchLimit}. */
    private final MemorySegment secMatchLimit;
    /** {@code kSecMatchLimitOne}. */
    private final MemorySegment secMatchLimitOne;

    /**
     * @param service the service name the secrets are stored under
     */
    MacSecretBackend(String service) {
        this.service = service;
        Arena arena = Arena.global();
        Linker linker = Linker.nativeLinker();
        SymbolLookup security = SymbolLookup.libraryLookup(SECURITY, arena);
        SymbolLookup cf = SymbolLookup.libraryLookup(CORE_FOUNDATION, arena);

        stringCreate = linker.downcallHandle(find(cf, "CFStringCreateWithCString"), FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_INT));
        dataCreate = linker.downcallHandle(find(cf, "CFDataCreate"), FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_LONG));
        dataLength = linker.downcallHandle(find(cf, "CFDataGetLength"), FunctionDescriptor.of(JAVA_LONG, ADDRESS));
        dataBytes = linker.downcallHandle(find(cf, "CFDataGetBytePtr"), FunctionDescriptor.of(ADDRESS, ADDRESS));
        dictionaryCreate = linker.downcallHandle(find(cf, "CFDictionaryCreate"), FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS, ADDRESS));
        release = linker.downcallHandle(find(cf, "CFRelease"), FunctionDescriptor.ofVoid(ADDRESS));
        copyMatching = linker.downcallHandle(find(security, "SecItemCopyMatching"), FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
        add = linker.downcallHandle(find(security, "SecItemAdd"), FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
        update = linker.downcallHandle(find(security, "SecItemUpdate"), FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
        remove = linker.downcallHandle(find(security, "SecItemDelete"), FunctionDescriptor.of(JAVA_INT, ADDRESS));

        keyCallbacks = find(cf, "kCFTypeDictionaryKeyCallBacks");
        valueCallbacks = find(cf, "kCFTypeDictionaryValueCallBacks");
        booleanTrue = constant(cf, "kCFBooleanTrue");
        secClass = constant(security, "kSecClass");
        secClassGenericPassword = constant(security, "kSecClassGenericPassword");
        secAttrService = constant(security, "kSecAttrService");
        secAttrAccount = constant(security, "kSecAttrAccount");
        secAttrLabel = constant(security, "kSecAttrLabel");
        secValueData = constant(security, "kSecValueData");
        secReturnData = constant(security, "kSecReturnData");
        secMatchLimit = constant(security, "kSecMatchLimit");
        secMatchLimitOne = constant(security, "kSecMatchLimitOne");
    }

    @Override
    public String read(String key) {
        try (Refs refs = new Refs()) {
            MemorySegment query = refs.dictionary(
                    new MemorySegment[]{secClass, secAttrService, secAttrAccount, secReturnData, secMatchLimit},
                    new MemorySegment[]{secClassGenericPassword, refs.string(service), refs.string(key), booleanTrue, secMatchLimitOne});
            MemorySegment resultPointer = refs.arena.allocate(ADDRESS);
            int status = (int) copyMatching.invokeExact(query, resultPointer);
            if (status == ITEM_NOT_FOUND) return null;
            check(status, "read");
            MemorySegment data = refs.add(resultPointer.get(ADDRESS, 0));
            long length = (long) dataLength.invokeExact(data);
            MemorySegment bytes = ((MemorySegment) dataBytes.invokeExact(data)).reinterpret(length);
            byte[] plain = bytes.toArray(JAVA_BYTE);
            try {
                return new String(plain, StandardCharsets.UTF_8);
            } finally {
                Arrays.fill(plain, (byte) 0);
            }
        } catch (SecretStoreException e) {
            throw e;
        } catch (Throwable e) {
            throw new SecretStoreException("The Keychain failed to read: " + e.getMessage(), e);
        }
    }

    @Override
    public void write(String key, String secret) {
        byte[] plain = secret.getBytes(StandardCharsets.UTF_8);
        try (Refs refs = new Refs()) {
            MemorySegment value = refs.data(plain);
            MemorySegment serviceRef = refs.string(service);
            MemorySegment keyRef = refs.string(key);
            MemorySegment attributes = refs.dictionary(
                    new MemorySegment[]{secClass, secAttrService, secAttrAccount, secAttrLabel, secValueData},
                    new MemorySegment[]{secClassGenericPassword, serviceRef, keyRef, refs.string(service), value});
            int status = (int) add.invokeExact(attributes, MemorySegment.NULL);
            if (status == DUPLICATE_ITEM) {
                MemorySegment query = refs.dictionary(
                        new MemorySegment[]{secClass, secAttrService, secAttrAccount},
                        new MemorySegment[]{secClassGenericPassword, serviceRef, keyRef});
                MemorySegment changes = refs.dictionary(new MemorySegment[]{secValueData}, new MemorySegment[]{value});
                status = (int) update.invokeExact(query, changes);
            }
            check(status, "write");
        } catch (SecretStoreException e) {
            throw e;
        } catch (Throwable e) {
            throw new SecretStoreException("The Keychain failed to write: " + e.getMessage(), e);
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    @Override
    public void delete(String key) {
        try (Refs refs = new Refs()) {
            MemorySegment query = refs.dictionary(
                    new MemorySegment[]{secClass, secAttrService, secAttrAccount},
                    new MemorySegment[]{secClassGenericPassword, refs.string(service), refs.string(key)});
            int status = (int) remove.invokeExact(query);
            if (status == ITEM_NOT_FOUND) return;
            check(status, "delete");
        } catch (SecretStoreException e) {
            throw e;
        } catch (Throwable e) {
            throw new SecretStoreException("The Keychain failed to delete: " + e.getMessage(), e);
        }
    }

    @Override
    public String name() {
        return "macOS Keychain";
    }

    /**
     * @param status the OSStatus of a Keychain call
     * @param action what was done, for the message
     * @throws SecretStoreException if the call failed
     */
    private static void check(int status, String action) {
        if (status != SUCCESS) throw new SecretStoreException("The Keychain failed to " + action + " (OSStatus " + status + ")");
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

    /**
     * @param lookup a library
     * @param symbol the name of a constant pointer
     * @return the object the constant points to
     */
    private static MemorySegment constant(SymbolLookup lookup, String symbol) {
        return find(lookup, symbol).reinterpret(ADDRESS.byteSize()).get(ADDRESS, 0);
    }

    /**
     * Collects the Core Foundation objects of one call and releases them together.
     */
    private final class Refs implements AutoCloseable {

        /** The native memory of the call, wiped and freed on close. */
        private final Arena arena = Arena.ofConfined();
        /** The Core Foundation objects to release. */
        private final List<MemorySegment> owned = new ArrayList<>();
        /** The buffers with secrets to wipe. */
        private final List<MemorySegment> wipe = new ArrayList<>();

        /**
         * Creates an empty collection.
         */
        Refs() {
        }

        /**
         * @param ref a new Core Foundation object
         * @return the object, now released on close
         * @throws SecretStoreException if it is {@code null}
         */
        MemorySegment add(MemorySegment ref) {
            if (ref.equals(MemorySegment.NULL)) throw new SecretStoreException("Core Foundation returned no object");
            owned.add(ref);
            return ref;
        }

        /**
         * @param value a text
         * @return it as {@code CFString}
         * @throws Throwable if Core Foundation fails
         */
        MemorySegment string(String value) throws Throwable {
            return add((MemorySegment) stringCreate.invokeExact(MemorySegment.NULL, arena.allocateFrom(value, StandardCharsets.UTF_8), UTF8));
        }

        /**
         * @param value bytes, wiped on close
         * @return them as {@code CFData}
         * @throws Throwable if Core Foundation fails
         */
        MemorySegment data(byte[] value) throws Throwable {
            MemorySegment bytes = arena.allocate(Math.max(1, value.length));
            MemorySegment.copy(value, 0, bytes, JAVA_BYTE, 0, value.length);
            wipe.add(bytes);
            return add((MemorySegment) dataCreate.invokeExact(MemorySegment.NULL, bytes, (long) value.length));
        }

        /**
         * @param keys   the keys
         * @param values the values, same order
         * @return them as {@code CFDictionary}
         * @throws Throwable if Core Foundation fails
         */
        MemorySegment dictionary(MemorySegment[] keys, MemorySegment[] values) throws Throwable {
            MemorySegment keyArray = arena.allocate(ADDRESS, keys.length);
            MemorySegment valueArray = arena.allocate(ADDRESS, values.length);
            for (int i = 0; i < keys.length; i++) {
                keyArray.setAtIndex(ADDRESS, i, keys[i]);
                valueArray.setAtIndex(ADDRESS, i, values[i]);
            }
            return add((MemorySegment) dictionaryCreate.invokeExact(MemorySegment.NULL, keyArray, valueArray, (long) keys.length, keyCallbacks, valueCallbacks));
        }

        @Override
        public void close() {
            for (int i = owned.size() - 1; i >= 0; i--) {
                try {
                    release.invokeExact(owned.get(i));
                } catch (Throwable ignored) {
                }
            }
            for (MemorySegment segment : wipe) segment.fill((byte) 0);
            arena.close();
        }
    }
}

package com.zyneonstudios.apex.nexapp.legacy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.MessageDigest;
import java.security.ProtectionDomain;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Java 8 game-side compatibility agent. The original class loader reads and verifies the original JARs;
 * only the matching precomputed NEX compatibility changes are applied during normal class definition.
 */
public final class LegacyPatchAgent implements ClassFileTransformer {

    /** Expected original class hashes and replacements, generated for this game launch. */
    private final Map<String, Patch> patches;

    /** One compatibility change bound to the original class bytes. */
    private static final class Patch {

        /** Expected SHA-256 of the original class. */
        private final String hash;

        /** Replacement bytes. */
        private final byte[] bytes;

        /**
         * @param hash original class hash
         * @param bytes compatibility class bytes
         */
        private Patch(String hash, byte[] bytes) {
            this.hash = hash;
            this.bytes = bytes;
        }
    }

    /**
     * @param patches the prepared compatibility changes
     */
    private LegacyPatchAgent(Map<String, Patch> patches) {
        this.patches = patches;
    }

    /**
     * Installs the explicitly requested compatibility changes in the game process.
     *
     * @param archive local patch archive prepared by NEX App
     * @param instrumentation standard JVM instrumentation
     * @throws IOException if the archive cannot be read
     */
    public static void premain(String archive, Instrumentation instrumentation) throws IOException {
        Map<String, Patch> patches = new HashMap<String, Patch>();
        try (ZipFile zip = new ZipFile(archive)) {
            Properties originals = new Properties();
            ZipEntry metadata = zip.getEntry("META-INF/nex-originals.properties");
            if (metadata == null) throw new IOException("Missing legacy patch metadata");
            try (InputStream input = zip.getInputStream(metadata)) {
                originals.load(input);
            }
            for (String name : originals.stringPropertyNames()) {
                ZipEntry entry = zip.getEntry(name + ".class");
                String hash = originals.getProperty(name);
                if (entry == null || !hash.matches("[0-9a-f]{64}")) throw new IOException("Invalid legacy patch metadata");
                try (InputStream input = zip.getInputStream(entry)) {
                    patches.put(name, new Patch(hash, read(input)));
                }
            }
        }
        instrumentation.addTransformer(new LegacyPatchAgent(patches));
    }

    /**
     * Applies the compatibility change only to an original class with exactly the expected bytes.
     * JAR signatures and the original class's protection domain are handled by the JVM as usual.
     *
     * @param loader defining class loader
     * @param name internal class name
     * @param type class being redefined, null for first definition
     * @param domain original protection domain
     * @param original original class bytes
     * @return patched bytes, or null to preserve the original
     */
    @Override
    public byte[] transform(ClassLoader loader, String name, Class<?> type, ProtectionDomain domain, byte[] original) {
        if (name == null || type != null) return null;
        Patch patch = patches.get(name);
        if (patch == null) return null;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(original);
            StringBuilder hash = new StringBuilder(64);
            for (byte value : digest) {
                hash.append(Character.forDigit((value >>> 4) & 15, 16));
                hash.append(Character.forDigit(value & 15, 16));
            }
            return patch.hash.equals(hash.toString()) ? patch.bytes : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Completes a missing cosmetic profile before the old 1.7.6/1.7.7 skin worker asks for textures.
     * Existing profile properties are left intact. The original secure lookup flag and all AuthLib verification
     * are retained. Reflection keeps the Java 8 agent independent of any AuthLib build dependency.
     *
     * @param service the game's MinecraftSessionService
     * @param profile the original GameProfile
     * @param secure the game's original require-secure flag
     * @return textures accepted by the original AuthLib implementation
     */
    public static Map<?, ?> skinTextures(Object service, Object profile, boolean secure) {
        try {
            ClassLoader loader = profile.getClass().getClassLoader();
            Class<?> profileType = Class.forName("com.mojang.authlib.GameProfile", false, loader);
            Class<?> serviceType = Class.forName("com.mojang.authlib.minecraft.MinecraftSessionService", false, loader);
            Object properties = profileType.getMethod("getProperties").invoke(profile);
            Method contains = properties.getClass().getMethod("containsKey", Object.class);
            Object selected = profile;
            if (!Boolean.TRUE.equals(contains.invoke(properties, "textures"))) {
                Object resolved = serviceType.getMethod("fillProfileProperties", profileType, boolean.class).invoke(service, profile, true);
                Method id = profileType.getMethod("getId");
                Method name = profileType.getMethod("getName");
                if (resolved != null && Objects.equals(id.invoke(profile), id.invoke(resolved))
                        && Objects.equals(name.invoke(profile), name.invoke(resolved))) {
                    selected = resolved;
                }
            }
            return (Map<?, ?>) serviceType.getMethod("getTextures", profileType, boolean.class).invoke(service, selected, secure);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            if (cause instanceof Error) throw (Error) cause;
            throw new IllegalStateException("Legacy skin lookup failed", cause);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Legacy skin lookup failed", e);
        }
    }

    /**
     * @param input patch data stream
     * @return complete class bytes
     * @throws IOException if reading fails
     */
    private static byte[] read(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int length;
        while ((length = input.read(buffer)) != -1) output.write(buffer, 0, length);
        return output.toByteArray();
    }
}

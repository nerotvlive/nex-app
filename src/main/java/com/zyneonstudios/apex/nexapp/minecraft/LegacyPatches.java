package com.zyneonstudios.apex.nexapp.minecraft;

import com.zyneonstudios.apex.nexapp.logging.Logger;

import java.io.*;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HexFormat;
import java.util.Properties;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Own, narrowly scoped compatibility patches for old vanilla clients.
 * Modified classes are applied by the game-side NEX agent; installed Mojang artifacts and their signers remain unchanged.
 */
final class LegacyPatches implements AutoCloseable {

    /** Logger for patch preparation. */
    private static final Logger LOGGER = Logger.get("MinecraftLegacy");

    /** Exact legacy cosmetic URL prefixes found in the original clients. */
    private static final List<String> SKINS = List.of("http://s3.amazonaws.com/MinecraftSkins/", "http://skins.minecraft.net/MinecraftSkins/",
            "http://www.minecraft.net/skin/");

    /** Exact legacy cape URL prefixes. */
    private static final List<String> CAPES = List.of("http://s3.amazonaws.com/MinecraftCloaks/", "http://skins.minecraft.net/MinecraftCloaks/");

    /** Original cape endpoint used before Amazon S3. */
    private static final String OLD_CAPE = "http://www.minecraft.net/cloak/get.jsp?user=";

    /** Original line-based resource listing endpoint used before Alpha 1.1.2_01. */
    private static final String OLD_RESOURCES = "http://www.minecraft.net/resources/";

    /** Legacy client authentication endpoints, not server-side verification endpoints. */
    private static final List<String> JOIN = List.of("http://session.minecraft.net/game/joinserver.jsp",
            "http://www.minecraft.net/game/joinserver.jsp");

    /** Authlib compatibility target containing the old unsigned default profile lookup. */
    private static final String PROFILE_SERVICE = "com/mojang/authlib/minecraft/BaseMinecraftSessionService.class";

    /** Java 8 compatibility agent extracted from the application resources. */
    private final Path agent;

    /** Temporary archive containing only changed classes and their expected original hashes. */
    private final Path overlay;

    /** Game-specific local service. */
    private final LegacyGameBridge bridge;

    /** Whether all legacy session handling for the selected client is redirected locally. */
    private final boolean clientJoin;

    /**
     * Holds the resources needed for a single launch.
     *
     * @param agent bundled compatibility agent
     * @param overlay prepared patch archive
     * @param bridge loopback service
     * @param clientJoin whether the old join URL was replaced
     */
    private LegacyPatches(Path agent, Path overlay, LegacyGameBridge bridge, boolean clientJoin) {
        this.agent = agent;
        this.overlay = overlay;
        this.bridge = bridge;
        this.clientJoin = clientJoin;
    }

    /**
     * Prepares compatibility patches for vanilla releases up to 1.7.7 and historical alpha/beta clients.
     * Modern versions and modded profiles retain their original classpaths.
     *
     * @param paths shared installation paths
     * @param version version to launch
     * @param session the real account session
     * @return active patch resources, or null if no patch applies
     * @throws IOException if patch preparation fails
     */
    static LegacyPatches prepare(MinecraftPaths paths, ResolvedVersion version, MinecraftSession session) throws IOException {
        String id = version.id();
        if (!id.equals(version.rootId()) || !id.equals(version.jarId())
                || !(id.matches("1\\.[0-6](?:\\.\\d+)?") || id.matches("1\\.7(?:\\.[0-7])?")
                || "old_alpha".equals(version.type()) || "old_beta".equals(version.type()))) {
            return null;
        }

        LegacyGameBridge bridge = new LegacyGameBridge(session, LegacyResourceIndex.load(paths, version));
        Path overlay = null;
        boolean prepared = false;
        try {
            overlay = Files.createTempFile(paths.versionDirectory(id), "nex-legacy-", ".jar");
            boolean joined = false;
            int patched = 0;
            Properties originals = new Properties();
            boolean earlyProfile = id.equals("1.7.6") || id.equals("1.7.7");
            try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(overlay));
                 ZipFile original = new ZipFile(paths.versionJar(id).toFile())) {
                Enumeration<? extends ZipEntry> entries = original.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (!entry.getName().endsWith(".class") || entry.isDirectory()) continue;
                    byte[] data;
                    try (InputStream input = original.getInputStream(entry)) {
                        data = input.readAllBytes();
                    }
                    Rewritten changed = rewrite(data, bridge.base());
                    byte[] replacement = changed == null ? null : changed.bytes();
                    if (earlyProfile && "btw.class".equals(entry.getName())) {
                        replacement = cosmeticProfileLookup(replacement == null ? data : replacement);
                    }
                    if (replacement == null) continue;
                    put(out, originals, entry.getName(), data, replacement);
                    if (changed != null) joined |= changed.join();
                    patched++;
                }
                if (earlyProfile) {
                    for (Library library : version.libraries(paths)) {
                        if (library.natives() || !library.relative().matches("com/mojang/authlib/1\\.5\\.[68]/authlib-1\\.5\\.[68]\\.jar")) continue;
                        try (ZipFile authlib = new ZipFile(library.path().toFile())) {
                            ZipEntry target = authlib.getEntry(PROFILE_SERVICE);
                            if (target == null) throw new IOException("Legacy AuthLib profile service missing");
                            try (InputStream input = authlib.getInputStream(target)) {
                                byte[] data = input.readAllBytes();
                                put(out, originals, PROFILE_SERVICE, data, signedProfileLookup(data));
                                patched++;
                            }
                        }
                        break;
                    }
                }
                out.putNextEntry(new ZipEntry("META-INF/nex-originals.properties"));
                originals.store(out, "NEX legacy compatibility");
                out.closeEntry();
            }
            if (patched == 0) return null;
            Path agent = agent(paths);
            LOGGER.info("Prepared " + patched + " legacy compatibility classes for Minecraft " + id);
            prepared = true;
            return new LegacyPatches(agent, overlay, bridge, joined);
        } finally {
            if (!prepared) {
                bridge.close();
                if (overlay != null) Files.deleteIfExists(overlay);
            }
        }
    }

    /**
     * Result of a constant-pool rewrite.
     *
     * @param bytes transformed class bytes
     * @param join whether the client join endpoint was rewritten
     */
    record Rewritten(byte[] bytes, boolean join) {}

    /**
     * Replaces only the known URL prefixes in the constant pool. The rest of the original class file remains intact,
     * including instructions, class version, stack maps and indices. Other network endpoints are never rewritten.
     *
     * @param source original class file
     * @param base the dedicated loopback service URL
     * @return changed bytes or null if no relevant constants occur
     * @throws IOException if the class file cannot be read
     */
    static Rewritten rewrite(byte[] source, String base) throws IOException {
        DataInputStream input = new DataInputStream(new ByteArrayInputStream(source));
        ByteArrayOutputStream buffer = new ByteArrayOutputStream(source.length);
        DataOutputStream output = new DataOutputStream(buffer);
        int magic = input.readInt();
        if (magic != 0xcafebabe) throw new IOException("Invalid class file");
        output.writeInt(magic);
        output.writeInt(input.readInt());
        int count = input.readUnsignedShort();
        output.writeShort(count);
        boolean changed = false;
        boolean joined = false;
        for (int index = 1; index < count; index++) {
            int tag = input.readUnsignedByte();
            output.writeByte(tag);
            if (tag == 1) {
                int length = input.readUnsignedShort();
                byte[] raw = input.readNBytes(length);
                if (raw.length != length) throw new EOFException();
                String original = new String(raw, java.nio.charset.StandardCharsets.ISO_8859_1);
                String replacement = null;
                for (String prefix : SKINS) if (original.startsWith(prefix)) replacement = base + "skin/" + original.substring(prefix.length());
                for (String prefix : CAPES) if (original.startsWith(prefix)) replacement = base + "cape/" + original.substring(prefix.length());
                if (original.startsWith(OLD_CAPE)) replacement = base + "cape/" + original.substring(OLD_CAPE.length());
                if (original.equals(OLD_RESOURCES)) replacement = base + "resources/";
                for (String endpoint : JOIN) {
                    if (original.equals(endpoint) || original.startsWith(endpoint + "?")) {
                        replacement = base + "join" + original.substring(endpoint.length());
                        joined = true;
                    }
                }
                if (replacement != null) {
                    output.writeUTF(replacement);
                    changed = true;
                } else {
                    output.writeShort(length);
                    output.write(raw);
                }
                continue;
            }
            int length = switch (tag) {
                case 3, 4, 9, 10, 11, 12, 17, 18 -> 4;
                case 5, 6 -> 8;
                case 7, 8, 16, 19, 20 -> 2;
                case 15 -> 3;
                default -> throw new IOException("Unknown class constant " + tag);
            };
            byte[] raw = input.readNBytes(length);
            if (raw.length != length) throw new EOFException();
            output.write(raw);
            if (tag == 5 || tag == 6) index++;
        }
        if (!changed) return null;
        input.transferTo(output);
        return new Rewritten(buffer.toByteArray(), joined);
    }

    /**
     * Requests signed profile properties for the old one-argument AuthLib call. Original signature and online-mode
     * validation remain entirely intact. Only the known boolean argument of the delegating method changes.
     *
     * @param source the original BaseMinecraftSessionService class
     * @return the modified class bytes
     * @throws IOException if the expected method shape is absent
     */
    static byte[] signedProfileLookup(byte[] source) throws IOException {
        ClassFile files = ClassFile.of();
        AtomicInteger replaced = new AtomicInteger();
        byte[] result = files.transformClass(files.parse(source), ClassTransform.transformingMethodBodies(
                method -> method.methodName().equalsString("fillProfileProperties")
                        && method.methodType().equalsString("(Lcom/mojang/authlib/GameProfile;)Lcom/mojang/authlib/GameProfile;"),
                (builder, element) -> {
                    if (element instanceof ConstantInstruction instruction && instruction.opcode() == Opcode.ICONST_0) {
                        builder.iconst_1();
                        replaced.incrementAndGet();
                    } else builder.with(element);
                }));
        if (replaced.get() != 1) throw new IOException("Unexpected legacy AuthLib profile lookup");
        return result;
    }

    /**
     * Makes the first texture lookup in the known 1.7.6/1.7.7 cosmetic worker complete a missing signed profile.
     * The game's original secure lookup flag and AuthLib's verification remain intact.
     *
     * @param source original client skin worker
     * @return modified worker class
     * @throws IOException if the expected call is absent
     */
    static byte[] cosmeticProfileLookup(byte[] source) throws IOException {
        ClassFile files = ClassFile.of();
        AtomicInteger replaced = new AtomicInteger();
        byte[] result = files.transformClass(files.parse(source), ClassTransform.transformingMethodBodies(
                method -> method.methodName().equalsString("run") && method.methodType().equalsString("()V"),
                (builder, element) -> {
                    if (replaced.get() == 0 && element instanceof InvokeInstruction instruction
                            && instruction.owner().asInternalName().equals("com/mojang/authlib/minecraft/MinecraftSessionService")
                            && instruction.name().equalsString("getTextures")
                            && instruction.type().equalsString("(Lcom/mojang/authlib/GameProfile;Z)Ljava/util/Map;")) {
                        builder.invokestatic(ClassDesc.of("com.zyneonstudios.apex.nexapp.legacy.LegacyPatchAgent"),
                                "skinTextures", MethodTypeDesc.ofDescriptor("(Ljava/lang/Object;Ljava/lang/Object;Z)Ljava/util/Map;"));
                        replaced.incrementAndGet();
                    } else builder.with(element);
                }));
        if (replaced.get() != 1) throw new IOException("Unexpected legacy skin worker");
        return result;
    }

    /**
     * Extracts the bundled Java 8 agent to a shared, content-addressed path.
     *
     * @param paths shared Minecraft paths
     * @return the agent JAR
     * @throws IOException if resources cannot be read or written
     */
    private static Path agent(MinecraftPaths paths) throws IOException {
        byte[] bytes;
        try (InputStream input = LegacyPatches.class.getResourceAsStream("/legacy/nex-legacy-agent.jar")) {
            if (input == null) throw new IOException("Bundled legacy agent is missing");
            bytes = input.readAllBytes();
        }
        Path target = paths.root().resolve("legacy/nex-legacy-agent-" + hash(bytes) + ".jar");
        if (!Files.isRegularFile(target) || !Arrays.equals(Files.readAllBytes(target), bytes)) {
            Files.createDirectories(target.getParent());
            Files.write(target, bytes);
        }
        return target;
    }

    /**
     * Writes one patch and records the expected original class hash.
     *
     * @param out archive
     * @param originals expected class hashes
     * @param name class entry name
     * @param original original class bytes
     * @param data changed class bytes
     * @throws IOException if writing fails
     */
    private static void put(ZipOutputStream out, Properties originals, String name, byte[] original, byte[] data) throws IOException {
        out.putNextEntry(new ZipEntry(name));
        out.write(data);
        out.closeEntry();
        originals.setProperty(name.substring(0, name.length() - 6), hash(original));
    }

    /**
     * @param bytes content bytes
     * @return SHA-256 in hexadecimal
     */
    private static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** @return the JVM argument for applying the compatibility patches to verified original classes */
    String agentArgument() {
        return "-javaagent:" + agent + "=" + overlay;
    }

    /** @return the prepared patch archive */
    Path overlay() {
        return overlay;
    }

    /**
     * @param session the real account
     * @return the local opaque session if applicable, otherwise the normal session argument
     */
    String sessionArgument(MinecraftSession session) {
        return clientJoin ? bridge.opaqueSession() : "token:" + session.accessToken() + ":" + session.uuid();
    }

    /**
     * @param text output or command text
     * @return output with the local capabilities hidden
     */
    String redact(String text) {
        return bridge.redact(text);
    }

    /** Releases the local service and removes the temporary overlay after the game exits. */
    @Override
    public void close() {
        bridge.close();
        try {
            Files.deleteIfExists(overlay);
        } catch (IOException e) {
            LOGGER.debug("Could not remove the temporary legacy overlay");
        }
    }
}

package com.zyneonstudios.apex.nexapp.minecraft;

import com.zyneonstudios.apex.nexapp.logging.Logger;

import java.io.*;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.ConstantInstruction;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Own, narrowly scoped compatibility patches for old vanilla clients.
 * Modified classes are written to a temporary classpath overlay; installed Mojang artifacts remain unchanged.
 */
final class LegacyPatches implements AutoCloseable {

    /** Logger for patch preparation. */
    private static final Logger LOGGER = Logger.get("MinecraftLegacy");

    /** Exact legacy cosmetic URL prefixes found in the original clients. */
    private static final List<String> SKINS = List.of("http://s3.amazonaws.com/MinecraftSkins/", "http://skins.minecraft.net/MinecraftSkins/");

    /** Exact legacy cape URL prefixes. */
    private static final List<String> CAPES = List.of("http://s3.amazonaws.com/MinecraftCloaks/", "http://skins.minecraft.net/MinecraftCloaks/");

    /** Legacy client authentication endpoint, not the server-side verification endpoint. */
    private static final String JOIN = "http://session.minecraft.net/game/joinserver.jsp";

    /** Authlib compatibility target containing the old unsigned default profile lookup. */
    private static final String PROFILE_SERVICE = "com/mojang/authlib/minecraft/BaseMinecraftSessionService.class";

    /** Temporary overlay with only changed classes. */
    private final Path overlay;

    /** Game-specific local service. */
    private final LegacyGameBridge bridge;

    /** Whether all legacy session handling for the selected client is redirected locally. */
    private final boolean clientJoin;

    /**
     * Holds the resources needed for a single launch.
     *
     * @param overlay patched classpath entries
     * @param bridge loopback service
     * @param clientJoin whether the old join URL was replaced
     */
    private LegacyPatches(Path overlay, LegacyGameBridge bridge, boolean clientJoin) {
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
                || "old_alpha".equals(version.type()) || "old_beta".equals(version.type()))) return null;

        LegacyGameBridge bridge = new LegacyGameBridge(session);
        Path overlay = null;
        boolean prepared = false;
        try {
            overlay = Files.createTempFile(paths.versionDirectory(id), "nex-legacy-", ".jar");
            boolean joined = false;
            int patched = 0;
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
                    if (changed == null) continue;
                    put(out, entry.getName(), changed.bytes());
                    joined |= changed.join();
                    patched++;
                }
                if (id.equals("1.7.6") || id.equals("1.7.7")) {
                    for (Library library : version.libraries(paths)) {
                        if (library.natives() || !library.relative().matches("com/mojang/authlib/1\\.5\\.[68]/authlib-1\\.5\\.[68]\\.jar")) continue;
                        try (ZipFile authlib = new ZipFile(library.path().toFile())) {
                            ZipEntry target = authlib.getEntry(PROFILE_SERVICE);
                            if (target == null) throw new IOException("Legacy AuthLib profile service missing");
                            try (InputStream input = authlib.getInputStream(target)) {
                                put(out, PROFILE_SERVICE, signedProfileLookup(input.readAllBytes()));
                                patched++;
                            }
                        }
                        break;
                    }
                }
            }
            if (patched == 0) return null;
            LOGGER.info("Prepared " + patched + " legacy compatibility classes for Minecraft " + id);
            prepared = true;
            return new LegacyPatches(overlay, bridge, joined);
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
                if (original.equals(JOIN) || original.startsWith(JOIN + "?")) {
                    replacement = base + "join" + original.substring(JOIN.length());
                    joined = true;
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
     * Writes one patched class into the overlay.
     *
     * @param out output archive
     * @param name class entry name
     * @param data class bytes
     * @throws IOException if writing fails
     */
    private static void put(ZipOutputStream out, String name, byte[] data) throws IOException {
        out.putNextEntry(new ZipEntry(name));
        out.write(data);
        out.closeEntry();
    }

    /** @return the highest-priority classpath entry for these fixes */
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

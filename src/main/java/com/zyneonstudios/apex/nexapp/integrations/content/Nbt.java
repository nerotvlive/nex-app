package com.zyneonstudios.apex.nexapp.integrations.content;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * A small reader and writer for Minecraft's NBT format, enough for {@code level.dat} (compressed) and
 * {@code servers.dat} (uncompressed). Compounds become {@link LinkedHashMap}s, lists {@link List}s, strings
 * {@link String}s and numbers their boxed types; arrays become {@code byte[]}, {@code int[]} and {@code long[]}.
 * A list remembers its element type in {@link TypedList}, so it is written back unchanged.
 */
public final class Nbt {

    /** The deepest nesting that is read, against broken or hostile files. */
    private static final int MAX_DEPTH = 64;

    /** The largest array or list that is read. */
    private static final int MAX_LENGTH = 1 << 24;

    /**
     * A list of NBT values with the type of its elements.
     *
     * @param type   the tag type of the elements
     * @param values the elements
     */
    public record TypedList(int type, List<Object> values) {
    }

    /**
     * Only static methods.
     */
    private Nbt() {
    }

    /**
     * Reads a file that may be compressed with gzip.
     *
     * @param file the file
     * @return the root compound
     * @throws IOException if the file can't be read or isn't NBT
     */
    public static Map<String, Object> read(Path file) throws IOException {
        byte[] data = Files.readAllBytes(file);
        InputStream input = new ByteArrayInputStream(data);
        if (data.length > 1 && (data[0] & 0xff) == 0x1f && (data[1] & 0xff) == 0x8b) {
            input = new GZIPInputStream(input);
        }
        try (DataInputStream in = new DataInputStream(input)) {
            int type = in.readUnsignedByte();
            if (type != 10) {
                throw new IOException("The file doesn't start with a compound");
            }
            in.readUTF();
            return compound(in, 0);
        }
    }

    /**
     * Writes an uncompressed file with an unnamed root compound.
     *
     * @param file the file
     * @param root the root compound
     * @throws IOException if the file can't be written
     */
    public static void write(Path file, Map<String, Object> root) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeByte(10);
            out.writeUTF("");
            writeCompound(out, root);
        }
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        Files.write(temporary, bytes.toByteArray());
        Files.move(temporary, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * @param in    the input after the name of the compound
     * @param depth how deep the compound is nested
     * @return the compound
     * @throws IOException if the data is broken
     */
    private static Map<String, Object> compound(DataInputStream in, int depth) throws IOException {
        if (depth > MAX_DEPTH) throw new IOException("NBT nested too deep");
        Map<String, Object> values = new LinkedHashMap<>();
        while (true) {
            int type = in.readUnsignedByte();
            if (type == 0) {
                return values;
            }
            String name = in.readUTF();
            values.put(name, value(in, type, depth + 1));
        }
    }

    /**
     * @param in    the input at the value
     * @param type  the tag type
     * @param depth how deep the value is nested
     * @return the value
     * @throws IOException if the data is broken
     */
    private static Object value(DataInputStream in, int type, int depth) throws IOException {
        return switch (type) {
            case 1 -> in.readByte();
            case 2 -> in.readShort();
            case 3 -> in.readInt();
            case 4 -> in.readLong();
            case 5 -> in.readFloat();
            case 6 -> in.readDouble();
            case 7 -> {
                byte[] array = new byte[length(in)];
                in.readFully(array);
                yield array;
            }
            case 8 -> in.readUTF();
            case 9 -> {
                int elementType = in.readUnsignedByte();
                int length = length(in);
                List<Object> list = new ArrayList<>();
                for (int i = 0; i < length; i++) {
                    list.add(value(in, elementType, depth + 1));
                }
                yield new TypedList(elementType, list);
            }
            case 10 -> compound(in, depth);
            case 11 -> {
                int[] array = new int[length(in)];
                for (int i = 0; i < array.length; i++) {
                    array[i] = in.readInt();
                }
                yield array;
            }
            case 12 -> {
                long[] array = new long[length(in)];
                for (int i = 0; i < array.length; i++) {
                    array[i] = in.readLong();
                }
                yield array;
            }
            default -> throw new IOException("Unknown NBT type " + type);
        };
    }

    /**
     * @param in the input at a length
     * @return the length
     * @throws IOException if the length is negative or too large
     */
    private static int length(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length < 0 || length > MAX_LENGTH) throw new IOException("Invalid NBT length");
        return length;
    }

    /**
     * @param out    the output
     * @param values the compound
     * @throws IOException if writing fails or a value has no NBT type
     */
    private static void writeCompound(DataOutputStream out, Map<String, Object> values) throws IOException {
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            int type = type(entry.getValue());
            out.writeByte(type);
            out.writeUTF(entry.getKey());
            writeValue(out, type, entry.getValue());
        }
        out.writeByte(0);
    }

    /**
     * @param out   the output
     * @param type  the tag type
     * @param value the value
     * @throws IOException if writing fails or a value has no NBT type
     */
    @SuppressWarnings("unchecked")
    private static void writeValue(DataOutputStream out, int type, Object value) throws IOException {
        switch (type) {
            case 1 -> out.writeByte((Byte) value);
            case 2 -> out.writeShort((Short) value);
            case 3 -> out.writeInt((Integer) value);
            case 4 -> out.writeLong((Long) value);
            case 5 -> out.writeFloat((Float) value);
            case 6 -> out.writeDouble((Double) value);
            case 7 -> {
                byte[] array = (byte[]) value;
                out.writeInt(array.length);
                out.write(array);
            }
            case 8 -> out.writeUTF((String) value);
            case 9 -> {
                TypedList list = (TypedList) value;
                out.writeByte(list.values().isEmpty() ? 0 : list.type());
                out.writeInt(list.values().size());
                for (Object element : list.values()) {
                    writeValue(out, list.type(), element);
                }
            }
            case 10 -> writeCompound(out, (Map<String, Object>) value);
            case 11 -> {
                int[] array = (int[]) value;
                out.writeInt(array.length);
                for (int element : array) {
                    out.writeInt(element);
                }
            }
            case 12 -> {
                long[] array = (long[]) value;
                out.writeInt(array.length);
                for (long element : array) {
                    out.writeLong(element);
                }
            }
            default -> throw new IOException("Unknown NBT type " + type);
        }
    }

    /**
     * @param value a value
     * @return its tag type
     * @throws IOException if it has none
     */
    private static int type(Object value) throws IOException {
        return switch (value) {
            case Byte ignored -> 1;
            case Short ignored -> 2;
            case Integer ignored -> 3;
            case Long ignored -> 4;
            case Float ignored -> 5;
            case Double ignored -> 6;
            case byte[] ignored -> 7;
            case String ignored -> 8;
            case TypedList ignored -> 9;
            case Map<?, ?> ignored -> 10;
            case int[] ignored -> 11;
            case long[] ignored -> 12;
            default -> throw new IOException("No NBT type for " + value.getClass().getSimpleName());
        };
    }

    /**
     * @param compound a compound
     * @param path     names of nested compounds and the value at the end
     * @return the value, {@code null} if a step is missing
     */
    @SuppressWarnings("unchecked")
    public static Object path(Map<String, Object> compound, String... path) {
        Object current = compound;
        for (String name : path) {
            if (!(current instanceof Map<?, ?> map)) return null;
            current = ((Map<String, Object>) map).get(name);
        }
        return current;
    }
}

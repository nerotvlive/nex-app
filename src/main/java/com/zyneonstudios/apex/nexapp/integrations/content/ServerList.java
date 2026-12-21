package com.zyneonstudios.apex.nexapp.integrations.content;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The server list of an instance, the {@code servers.dat} in its game directory. Values the app doesn't know are kept
 * when the list is written.
 */
public final class ServerList {

    /** The longest server name. */
    public static final int MAX_NAME = 64;

    /** The longest server address. */
    public static final int MAX_ADDRESS = 255;

    /**
     * A server as the library shows it.
     *
     * @param index   its position in the list
     * @param name    the name
     * @param address the address with an optional port
     * @param icon    the icon as a {@code data:} URL, {@code null} without one
     */
    public record Server(int index, String name, String address, String icon) {
    }

    /**
     * Only static methods.
     */
    private ServerList() {
    }

    /**
     * @param instance an instance
     * @return its servers in the order of the game
     * @throws IOException if the file exists but can't be read
     */
    public static List<Server> list(LocalInstance instance) throws IOException {
        List<Server> servers = new ArrayList<>();
        List<Map<String, Object>> entries = entries(read(instance));
        for (int i = 0; i < entries.size(); i++) {
            Map<String, Object> entry = entries.get(i);
            Object icon = entry.get("icon");
            servers.add(new Server(i, text(entry.get("name")), text(entry.get("ip")),
                    icon instanceof String data && !data.isBlank() ? "data:image/png;base64," + data : null));
        }
        return servers;
    }

    /**
     * Adds a server at the end.
     *
     * @param instance the instance
     * @param name     the name
     * @param address  the address
     * @throws IOException if the file can't be read or written
     * @throws IllegalArgumentException if name or address are invalid
     */
    public static void add(LocalInstance instance, String name, String address) throws IOException {
        validate(name, address);
        Map<String, Object> root = read(instance);
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("name", name.trim());
        entry.put("ip", address.trim());
        list(root).values().add(entry);
        Nbt.write(file(instance), root);
    }

    /**
     * Changes name and address of a server.
     *
     * @param instance the instance
     * @param index    the position
     * @param name     the new name
     * @param address  the new address
     * @throws IOException if the file can't be read or written
     * @throws IllegalArgumentException if a value or the position is invalid
     */
    public static void update(LocalInstance instance, int index, String name, String address) throws IOException {
        validate(name, address);
        Map<String, Object> root = read(instance);
        Map<String, Object> entry = entry(root, index);
        entry.put("name", name.trim());
        if (!address.trim().equals(text(entry.get("ip")))) entry.remove("icon");
        entry.put("ip", address.trim());
        Nbt.write(file(instance), root);
    }

    /**
     * Removes a server.
     *
     * @param instance the instance
     * @param index    the position
     * @throws IOException if the file can't be read or written
     * @throws IllegalArgumentException if the position is invalid
     */
    public static void remove(LocalInstance instance, int index) throws IOException {
        Map<String, Object> root = read(instance);
        entry(root, index);
        list(root).values().remove(index);
        Nbt.write(file(instance), root);
    }

    /**
     * Moves a server to another position.
     *
     * @param instance the instance
     * @param from     the current position
     * @param to       the new position
     * @throws IOException if the file can't be read or written
     * @throws IllegalArgumentException if a position is invalid
     */
    public static void move(LocalInstance instance, int from, int to) throws IOException {
        Map<String, Object> root = read(instance);
        Object entry = entry(root, from);
        List<Object> values = list(root).values();
        if (to < 0 || to >= values.size()) throw new IllegalArgumentException("Invalid position");
        values.remove(from);
        values.add(to, entry);
        Nbt.write(file(instance), root);
    }

    /**
     * @param instance an instance
     * @return its {@code servers.dat}
     */
    private static Path file(LocalInstance instance) {
        return instance.directory().resolve("servers.dat");
    }

    /**
     * @param instance an instance
     * @return the root compound of its {@code servers.dat}, an empty list if the file doesn't exist
     * @throws IOException if the file exists but can't be read
     */
    private static Map<String, Object> read(LocalInstance instance) throws IOException {
        Path file = file(instance);
        if (Files.isRegularFile(file)) return Nbt.read(file);
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("servers", new Nbt.TypedList(10, new ArrayList<>()));
        return root;
    }

    /**
     * @param root the root compound
     * @return the list of servers in it, created if missing
     */
    private static Nbt.TypedList list(Map<String, Object> root) {
        Object list = root.get("servers");
        if (list instanceof Nbt.TypedList typed && (typed.type() == 10 || typed.values().isEmpty())) {
            if (typed.type() != 10) {
                Nbt.TypedList fixed = new Nbt.TypedList(10, new ArrayList<>(typed.values()));
                root.put("servers", fixed);
                return fixed;
            }
            return typed;
        }
        Nbt.TypedList created = new Nbt.TypedList(10, new ArrayList<>());
        root.put("servers", created);
        return created;
    }

    /**
     * @param root the root compound
     * @return the server compounds
     */
    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> entries(Map<String, Object> root) {
        List<Map<String, Object>> entries = new ArrayList<>();
        for (Object value : list(root).values()) {
            if (value instanceof Map<?, ?> map) entries.add((Map<String, Object>) map);
        }
        return entries;
    }

    /**
     * @param root  the root compound
     * @param index a position
     * @return the server compound at that position
     * @throws IllegalArgumentException if there is none
     */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> entry(Map<String, Object> root, int index) {
        List<Object> values = list(root).values();
        if (index < 0 || index >= values.size() || !(values.get(index) instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("Invalid position");
        }
        return (Map<String, Object>) map;
    }

    /**
     * @param name    a server name
     * @param address a server address
     * @throws IllegalArgumentException if one is blank, too long or has control characters
     */
    private static void validate(String name, String address) {
        if (name == null || name.isBlank() || name.length() > MAX_NAME || name.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid name");
        }
        if (address == null || address.isBlank() || address.length() > MAX_ADDRESS || address.trim().contains(" ") || address.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid address");
        }
    }

    /**
     * @param value an NBT value
     * @return it as text, empty if it isn't one
     */
    private static String text(Object value) {
        if (value instanceof String text) return text;
        return "";
    }
}

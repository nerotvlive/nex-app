package com.zyneonstudios.apex.nexapp.data;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.File;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * A {@link EditableStorage} backed by a pretty printed JSON file.
 * <p>
 * The file is cached in memory and read again when it changes on disk. Changes are written to a temporary file which
 * then replaces the original, so a crash while saving never leaves a broken file behind. A file that can't be parsed
 * is backed up as {@code <name>.corrupted-<time>} before it is overwritten.
 */
public class JsonStorage implements EditableStorage {

    private static final Logger LOGGER = Logger.get("Storage");

    private final ObjectMapper mapper = Json.mapper();
    private final Object lock = new Object();
    private final File jsonFile;
    private final String path;
    private ObjectNode root;
    private long loadedModified = -1;
    private long loadedSize = -1;

    /**
     * Opens a storage and creates an empty file if there is none.
     *
     * @param file the JSON file
     */
    public JsonStorage(File file) {
        this.jsonFile = file.getAbsoluteFile();
        this.path = URLDecoder.decode(this.jsonFile.getAbsolutePath(), StandardCharsets.UTF_8);
        File parent = this.jsonFile.getParentFile();
        if (parent != null) parent.mkdirs();
        if (!this.jsonFile.exists()) {
            try {
                write(mapper.createObjectNode());
            } catch (IOException e) {
                throw new RuntimeException("Failed to create " + this.path, e);
            }
        }
    }

    /**
     * Opens a storage and creates an empty file if there is none.
     *
     * @param path the path of the JSON file
     */
    public JsonStorage(String path) {
        this(new File(path));
    }

    /**
     * @return the JSON file
     */
    public File getJsonFile() {
        return this.jsonFile;
    }

    /**
     * @return the absolute path of the JSON file
     */
    public String getPath() {
        return this.path;
    }

    /**
     * @return the object mapper used to read and write the file
     */
    public ObjectMapper getObjectMapper() {
        return this.mapper;
    }

    /**
     * {@inheritDoc}
     * <p>
     * Objects are returned as {@link java.util.Map}, arrays as {@link java.util.List} and numbers as the smallest
     * fitting {@link Number} type.
     */
    @Override
    public Object get(String path) {
        synchronized (lock) {
            JsonNode node = node(path);
            return node == null || node.isNull() ? null : mapper.convertValue(node, Object.class);
        }
    }

    /**
     * @param path the key path
     * @return a copy of the JSON node at the path or {@code null} if there is none
     */
    public JsonNode getNode(String path) {
        synchronized (lock) {
            JsonNode node = node(path);
            return node == null ? null : node.deepCopy();
        }
    }

    @Override
    public boolean has(String path) {
        return this.get(path) != null;
    }

    @Override
    public String getString(String path) {
        Object value = this.get(path);
        return value == null ? null : value.toString();
    }

    @Override
    public Integer getInteger(String path) {
        return this.get(path) instanceof Number number ? number.intValue() : null;
    }

    @Override
    public int getInt(String path) {
        Integer value = this.getInteger(path);
        return value == null ? 0 : value;
    }

    @Override
    public Double getDouble(String path) {
        return this.get(path) instanceof Number number ? number.doubleValue() : null;
    }

    @Override
    public double getDoub(String path) {
        Double value = this.getDouble(path);
        return value == null ? 0 : value;
    }

    @Override
    public Boolean getBoolean(String path) {
        return this.get(path) instanceof Boolean bool ? bool : null;
    }

    @Override
    public boolean getBool(String path) {
        return Boolean.TRUE.equals(this.getBoolean(path));
    }

    @Override
    public boolean ensure(String path, Object value) {
        synchronized (lock) {
            JsonNode node = node(path);
            if (node != null && !node.isNull()) return true;
            this.set(path, value);
            return false;
        }
    }

    @Override
    public boolean set(String path, Object value) {
        synchronized (lock) {
            try {
                ObjectNode rootNode = load().deepCopy();
                String[] parts = path.split("\\.");
                ObjectNode currentNode = rootNode;
                for (int i = 0; i < parts.length - 1; i++) {
                    JsonNode child = currentNode.get(parts[i]);
                    ObjectNode next = child instanceof ObjectNode objectNode ? objectNode : mapper.createObjectNode();
                    if (next != child) currentNode.set(parts[i], next);
                    currentNode = next;
                }
                currentNode.set(parts[parts.length - 1], mapper.valueToTree(value));
                write(rootNode);
                return true;
            } catch (Exception e) {
                LOGGER.error("Failed to write " + path + " to " + this.path + ": " + e.getMessage());
                return false;
            }
        }
    }

    @Override
    public boolean delete(String path) {
        synchronized (lock) {
            try {
                ObjectNode rootNode = load().deepCopy();
                String[] parts = path.split("\\.");
                JsonNode currentNode = rootNode;
                for (int i = 0; i < parts.length - 1; i++) {
                    currentNode = currentNode.get(parts[i]);
                    if (!(currentNode instanceof ObjectNode)) return true;
                }
                if (((ObjectNode) currentNode).remove(parts[parts.length - 1]) == null) return true;
                write(rootNode);
                return true;
            } catch (Exception e) {
                LOGGER.error("Failed to delete " + path + " from " + this.path + ": " + e.getMessage());
                return false;
            }
        }
    }

    private JsonNode node(String path) {
        JsonNode currentNode = load();
        for (String part : path.split("\\.")) {
            if (!(currentNode instanceof ObjectNode) || !currentNode.has(part)) return null;
            currentNode = currentNode.get(part);
        }
        return currentNode;
    }

    private ObjectNode load() {
        long modified = jsonFile.lastModified();
        long size = jsonFile.length();
        if (root != null && modified == loadedModified && size == loadedSize) return root;
        try {
            JsonNode tree = jsonFile.exists() && size > 0 ? mapper.readTree(jsonFile) : null;
            root = tree instanceof ObjectNode objectNode ? objectNode : mapper.createObjectNode();
        } catch (Exception e) {
            LOGGER.error("Failed to read " + this.path + ": " + e.getMessage());
            backupCorrupted();
            if (root == null) root = mapper.createObjectNode();
        }
        loadedModified = modified;
        loadedSize = size;
        return root;
    }

    private void backupCorrupted() {
        try {
            Path target = jsonFile.toPath();
            Files.copy(target, target.resolveSibling(target.getFileName() + ".corrupted-" + System.currentTimeMillis()), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOGGER.error("Failed to back up " + this.path + ": " + e.getMessage());
        }
    }

    private void write(ObjectNode rootNode) throws IOException {
        Path target = jsonFile.toPath();
        Path temp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.write(temp, mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(rootNode));
        try {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        }
        root = rootNode;
        loadedModified = jsonFile.lastModified();
        loadedSize = jsonFile.length();
    }
}

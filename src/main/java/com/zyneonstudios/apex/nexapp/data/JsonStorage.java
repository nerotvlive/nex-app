package com.zyneonstudios.apex.nexapp.data;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;

/**
 * An {@link EditableStorage} backed by a pretty-printed JSON file.
 * <p>
 * Handles opened with the same absolute path share a cache and a write lock within this JVM.
 * The file is read again when its timestamp or size changes. Changes are written to a temporary file which
 * then replaces the original, so a crash while saving never leaves a broken file behind. A file that can't be parsed
 * is backed up as {@code <name>.corrupted-<time>} before it is overwritten.
 */
public class JsonStorage implements EditableStorage {

    /** Project logger for storage failures. */
    private static final Logger LOGGER = Logger.get("Storage");
    /** Shares the cache and write lock while the same file is open in this JVM. */
    private static final Map<File, WeakReference<Document>> DOCUMENTS = new WeakHashMap<>();
    /** Shared application JSON mapper. */
    private final ObjectMapper mapper = Json.mapper();
    /** Cache and lock for this storage. */
    private final Document document;
    /** Absolute backing file. */
    private final File jsonFile;

    /** A published JSON tree is replaced as a unit after a successful read or write. */
    private static final class Document {
        /** The actual registry key, kept alive by open handles. */
        final File file;
        /** Most recently published root. */
        ObjectNode root;
        /** File timestamp used to detect external changes. */
        FileTime modified;
        /** Last observed file size in bytes. */
        long size = -1;
        /** Generation used by clients that cache derived data. */
        long revision;

        /** @param file the backing file */
        Document(File file) {
            this.file = file;
        }
    }

    /**
     * Returns the shared document for an absolute file path.
     *
     * @param file the file
     * @return its document, shared by every storage of the same path
     */
    private static synchronized Document documentFor(File file) {
        WeakReference<Document> reference = DOCUMENTS.get(file);
        Document document = reference == null ? null : reference.get();
        if (document == null) {
            DOCUMENTS.remove(file);
            document = new Document(file);
            DOCUMENTS.put(file, new WeakReference<>(document));
        }
        return document;
    }

    /**
     * Opens a storage and creates an empty file if there is none.
     *
     * @param file the JSON file
     */
    public JsonStorage(File file) {
        document = documentFor(file.getAbsoluteFile());
        jsonFile = document.file;
        synchronized (document) {
            if (!jsonFile.exists()) {
                try {
                    Files.createDirectories(jsonFile.toPath().getParent());
                    write(mapper.createObjectNode());
                } catch (IOException e) {
                    throw new IllegalStateException("Failed to create " + jsonFile, e);
                }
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

    /** {@return the JSON file} */
    public File getJsonFile() {
        return this.jsonFile;
    }

    /**
     * Reads the file again even if its timestamp and size have not changed.
     *
     * @return whether the current file could be read as a JSON object
     */
    public boolean reload() {
        synchronized (document) {
            try {
                BasicFileAttributes attributes = attributes();
                if (!attributes.isRegularFile()) return false;
                return read(attributes, true);
            } catch (Exception e) {
                LOGGER.error("Failed to reload " + jsonFile + ": " + e.getMessage());
                return false;
            }
        }
    }

    /** {@return a detached copy of the current root node, reading the file if necessary} */
    public JsonNode getRoot() {
        synchronized (document) {
            return load().deepCopy();
        }
    }

    /** {@return the current document generation, including detected external changes} */
    public long revision() {
        synchronized (document) {
            load();
            return document.revision;
        }
    }

    /**
     * Edits the root as one atomic save. The operation's result is returned after any changes are saved,
     * including successful edits in a partially successful batch. If the callback also changes this storage
     * through another handle, its nested write takes precedence and the conflicting edit returns false.
     *
     * @param operation the operation performed on a detached copy of the root
     * @return the operation's result, or false if the edit or save failed
     */
    public boolean editRoot(Predicate<ObjectNode> operation) {
        synchronized (document) {
            try {
                ObjectNode previous = load();
                long revision = document.revision;
                ObjectNode edited = previous.deepCopy();
                boolean result = operation.test(edited);
                if (previous.equals(edited)) return result;
                if (document.revision != revision) return false;
                write(edited.deepCopy());
                return result;
            } catch (Exception e) {
                LOGGER.error("Failed to edit " + jsonFile + ": " + e.getMessage());
                return false;
            }
        }
    }

    /** {@return the absolute path of the JSON file} */
    public String getPath() {
        return jsonFile.getPath();
    }

    /** {@return the object mapper used to read and write the file} */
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
        synchronized (document) {
            JsonNode node = node(path);
            return node == null || node.isNull() ? null : mapper.convertValue(node, Object.class);
        }
    }

    /**
     * Reads a detached node at a dotted key path.
     * @param path the key path
     * @return a copy of the JSON node at the path or {@code null} if there is none
     */
    public JsonNode getNode(String path) {
        synchronized (document) {
            JsonNode node = node(path);
            return node == null ? null : node.deepCopy();
        }
    }

    /** {@inheritDoc} */
    @Override
    public boolean has(String path) {
        synchronized (document) {
            JsonNode value = node(path);
            return value != null && !value.isNull();
        }
    }

    /** {@inheritDoc} */
    @Override
    public String getString(String path) {
        synchronized (document) {
            JsonNode value = node(path);
            if (value == null || value.isNull()) return null;
            if (value.isString()) return value.asString();
            return mapper.convertValue(value, Object.class).toString();
        }
    }

    /** {@inheritDoc} */
    @Override
    public Integer getInteger(String path) {
        synchronized (document) {
            JsonNode value = node(path);
            return value != null && value.isNumber() ? value.numberValue().intValue() : null;
        }
    }

    /** {@inheritDoc} */
    @Override
    public int getInt(String path) {
        Integer value = this.getInteger(path);
        return value == null ? 0 : value;
    }

    /** {@inheritDoc} */
    @Override
    public Double getDouble(String path) {
        synchronized (document) {
            JsonNode value = node(path);
            return value != null && value.isNumber() ? value.numberValue().doubleValue() : null;
        }
    }

    /** {@inheritDoc} */
    @Override
    public double getDoub(String path) {
        Double value = this.getDouble(path);
        return value == null ? 0 : value;
    }

    /** {@inheritDoc} */
    @Override
    public Boolean getBoolean(String path) {
        synchronized (document) {
            JsonNode value = node(path);
            return value != null && value.isBoolean() ? value.booleanValue() : null;
        }
    }

    /** {@inheritDoc} */
    @Override
    public boolean getBool(String path) {
        return Boolean.TRUE.equals(this.getBoolean(path));
    }

    /** {@inheritDoc} */
    @Override
    public boolean ensure(String path, Object value) {
        synchronized (document) {
            JsonNode node = node(path);
            if (node != null && !node.isNull()) return true;
            this.set(path, value);
            return false;
        }
    }

    /** {@inheritDoc} */
    @Override
    public boolean set(String path, Object value) {
        synchronized (document) {
            try {
                ObjectNode root = load();
                JsonNode replacement = mapper.valueToTree(value);
                if (!replacement.equals(node(root, path))) {
                    write(withValue(root, path, replacement));
                }
                return true;
            } catch (Exception e) {
                LOGGER.error("Failed to write " + path + " to " + jsonFile + ": " + e.getMessage());
                return false;
            }
        }
    }

    /** {@inheritDoc} */
    @Override
    public boolean delete(String path) {
        synchronized (document) {
            try {
                ObjectNode root = load();
                if (node(root, path) != null) write(withValue(root, path, null));
                return true;
            } catch (Exception e) {
                LOGGER.error("Failed to delete " + path + " from " + jsonFile + ": " + e.getMessage());
                return false;
            }
        }
    }

    /**
     * Replaces the supplied top-level fields together. Field names are literal keys.
     *
     * @param fields the fields to add or replace, including explicit JSON nulls
     * @return true if at least one field changed and the changes were saved
     */
    public boolean updateFields(ObjectNode fields) {
        synchronized (document) {
            try {
                ObjectNode root = load();
                ObjectNode updated = mapper.createObjectNode().setAll(root);
                boolean changed = false;
                for (Map.Entry<String, JsonNode> field : fields.properties()) {
                    if (!field.getValue().equals(root.get(field.getKey()))) {
                        updated.set(field.getKey(), field.getValue().deepCopy());
                        changed = true;
                    }
                }
                if (changed) write(updated);
                return changed;
            } catch (Exception e) {
                LOGGER.error("Failed to update fields in " + jsonFile + ": " + e.getMessage());
                return false;
            }
        }
    }

    /**
     * Returns a node from the current file generation while holding the document lock.
     *
     * @param path the dotted key
     * @return the node, a missing node if there is none
     */
    private JsonNode node(String path) {
        return node(load(), path);
    }

    /**
     * Resolves a dotted key without converting the value to a Java object.
     *
     * @param root the root
     * @param path the dotted key
     * @return the node, a missing node if there is none
     */
    private static JsonNode node(ObjectNode root, String path) {
        if (path.indexOf('.') < 0) return root.get(path);
        JsonNode current = root;
        for (String part : path.split("\\.")) {
            current = current.get(part);
            if (current == null) break;
        }
        return current;
    }

    /**
     * Copies only objects along the edited path. A null replacement removes the leaf.
     *
     * @param root        the current root
     * @param path        the dotted key
     * @param replacement the new value, {@code null} to remove it
     * @return the new root
     */
    private ObjectNode withValue(ObjectNode root, String path, JsonNode replacement) {
        String[] parts = path.split("\\.");
        ObjectNode result = mapper.createObjectNode().setAll(root);
        ObjectNode parent = result;
        for (int i = 0; i < parts.length - 1; i++) {
            ObjectNode child = mapper.createObjectNode();
            if (parent.get(parts[i]) instanceof ObjectNode existing) child.setAll(existing);
            parent.set(parts[i], child);
            parent = child;
        }
        String leaf = parts[parts.length - 1];
        if (replacement == null) parent.remove(leaf);
        else parent.set(leaf, replacement);
        return result;
    }

    /**
     * Reads the file's timestamp and size together.
     *
     * @return the attributes of the file
     * @throws IOException if they can't be read
     */
    private BasicFileAttributes attributes() throws IOException {
        return Files.readAttributes(jsonFile.toPath(), BasicFileAttributes.class);
    }

    /**
     * Reads the document, optionally rejecting a non-object root during an explicit reload.
     *
     * @param attributes    the attributes read before
     * @param requireObject {@code true} to refuse a root that isn't an object
     * @return {@code false} if the root was refused
     * @throws IOException if the file can't be read
     */
    private boolean read(BasicFileAttributes attributes, boolean requireObject) throws IOException {
        JsonNode tree = attributes.size() == 0 ? mapper.createObjectNode() : mapper.readTree(jsonFile);
        if (requireObject && !(tree instanceof ObjectNode)) return false;
        ObjectNode root = tree instanceof ObjectNode object ? object : mapper.createObjectNode();
        publish(root, attributes.lastModifiedTime(), attributes.size());
        return true;
    }

    /**
     * Updates both the root and its change-detection state.
     *
     * @param root     the new root
     * @param modified the modification time of the file
     * @param size     the size of the file
     */
    private void publish(ObjectNode root, FileTime modified, long size) {
        document.root = root;
        document.modified = modified;
        document.size = size;
        document.revision++;
    }

    /**
     * Refreshes the cache when the on-disk file changes.
     *
     * @return the current root
     */
    private ObjectNode load() {
        BasicFileAttributes attributes = null;
        try {
            attributes = attributes();
            if (!attributes.lastModifiedTime().equals(document.modified) || attributes.size() != document.size) {
                read(attributes, false);
            }
        } catch (NoSuchFileException e) {
            if (document.root == null || document.modified != null) publish(mapper.createObjectNode(), null, 0);
        } catch (Exception e) {
            LOGGER.error("Failed to read " + jsonFile + ": " + e.getMessage());
            backupCorrupted();
            if (document.root == null) publish(mapper.createObjectNode(), null, 0);
            if (attributes != null) {
                document.modified = attributes.lastModifiedTime();
                document.size = attributes.size();
            }
        }
        return document.root;
    }

    /** Preserves the unreadable file before a later write can replace it. */
    private void backupCorrupted() {
        try {
            Path target = jsonFile.toPath();
            Files.copy(target, target.resolveSibling(target.getFileName() + ".corrupted-" + System.currentTimeMillis()), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOGGER.error("Failed to back up " + jsonFile + ": " + e.getMessage());
        }
    }

    /**
     * Publishes a new tree after its temporary file has replaced the backing file.
     *
     * @param rootNode the new root
     * @throws IOException if the file can't be written
     */
    private void write(ObjectNode rootNode) throws IOException {
        Path target = jsonFile.toPath();
        Path temp = target.resolveSibling(target.getFileName() + ".tmp");
        mapper.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), rootNode);
        BasicFileAttributes attributes = Files.readAttributes(temp, BasicFileAttributes.class);
        try {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        }
        publish(rootNode, attributes.lastModifiedTime(), attributes.size());
    }
}

package com.zyneonstudios.apex.nexapp.integrations.imports;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Remembers which folders of other launchers were imported into which instance, and the folders the user added
 * because the app doesn't find them by itself, for example a portable MultiMC. Kept in {@code imports.json}.
 */
public final class ImportRegistry {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("ImportRegistry");

    /** The most folders the user can add. */
    public static final int MAX_FOLDERS = 32;

    /** The file. */
    private final Path file;

    /** The instance id by imported game directory. */
    private final Map<String, String> imported = new LinkedHashMap<>();

    /** The folders the user added. */
    private final List<String> folders = new ArrayList<>();

    /**
     * Reads the file; a missing or broken file counts as empty.
     *
     * @param file the {@code imports.json}
     */
    public ImportRegistry(Path file) {
        this.file = file;
        try {
            if (!Files.isRegularFile(file)) return;
            JsonNode root = Json.mapper().readTree(Files.readString(file, StandardCharsets.UTF_8));
            for (Map.Entry<String, JsonNode> entry : root.path("imported").properties()) {
                imported.put(entry.getKey(), entry.getValue().asString(""));
            }
            for (JsonNode folder : root.path("folders")) {
                folders.add(folder.asString(""));
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("The import list couldn't be read: " + e.getMessage());
        }
    }

    /**
     * @param folder a game directory of another launcher
     * @return the instance it was imported into, {@code null} if it wasn't
     */
    public synchronized String imported(String folder) {
        return imported.get(folder);
    }

    /**
     * @param folder   a game directory of another launcher
     * @param instance the instance it was imported into
     * @throws IOException if the file can't be written
     */
    public synchronized void remember(String folder, String instance) throws IOException {
        imported.put(folder, instance);
        save();
    }

    /**
     * @return the folders the user added
     */
    public synchronized List<String> folders() {
        return List.copyOf(folders);
    }

    /**
     * @param folder a folder to search for instances
     * @throws IllegalArgumentException if too many folders were added
     * @throws IOException if the file can't be written
     */
    public synchronized void addFolder(String folder) throws IOException {
        if (folders.contains(folder)) return;
        if (folders.size() >= MAX_FOLDERS) throw new IllegalArgumentException("Too many folders");
        folders.add(folder);
        save();
    }

    /**
     * @param folder a folder the user added
     * @throws IOException if the file can't be written
     */
    public synchronized void removeFolder(String folder) throws IOException {
        if (folders.remove(folder)) save();
    }

    /**
     * Writes the file.
     *
     * @throws IOException if it can't be written
     */
    private void save() throws IOException {
        ObjectNode root = Json.object();
        ObjectNode map = root.putObject("imported");
        imported.forEach(map::put);
        ArrayNode list = root.putArray("folders");
        folders.forEach(list::add);
        Files.createDirectories(file.getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temp, Json.mapper().writerWithDefaultPrettyPrinter().writeValueAsString(root), StandardCharsets.UTF_8);
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
    }
}

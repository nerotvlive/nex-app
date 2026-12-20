package com.zyneonstudios.apex.nexapp.integrations.zyndex.instance;

import com.zyneonstudios.apex.nexapp.data.JsonStorage;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.local.MemoryZyndex;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.local.StoredInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResource;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The game instances of this computer, kept in a local Zyndex in memory.
 *
 * <p>Every instance is a folder, which is also its game directory. The folder name is the id of the instance. Two files
 * in it describe the instance: {@value #INSTANCE_FILE} (the modpack resource with name, versions and times) and
 * {@value #SETTINGS_FILE} (the settings that differ from the defaults). The files are the truth, the Zyndex is built
 * from them: instances whose file is gone are removed from it, and folders with an {@value #INSTANCE_FILE} that appear
 * in the instances folder, for example because the user copied them there, are added. This happens on every access.
 *
 * <p>Only the folders of the instances are remembered in a small file, so instances created in an earlier instances
 * folder are still found after the user chose another one.
 */
public final class LocalInstances {

    /** The name of the file that describes an instance. */
    public static final String INSTANCE_FILE = "nexInstance.json";

    /** The name of the file with the settings of an instance that differ from the defaults. */
    public static final String SETTINGS_FILE = "nexSettings.json";

    /** The longest allowed name and version of an instance. */
    public static final int MAX_LENGTH = 64;

    /** The logger of the instances. */
    private static final Logger LOGGER = Logger.get("Instances");

    /** The format of an instance id: lowercase letters and digits, separated by single hyphens. */
    private static final Pattern ID = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");

    /** The longest allowed instance id. */
    private static final int MAX_ID_LENGTH = 64;

    /** The longest part of the id that comes from the name, so a random suffix still fits. */
    private static final int MAX_SLUG_LENGTH = 48;

    /** The number of random characters appended to an id that is already taken. */
    private static final int SUFFIX_LENGTH = 8;

    /** The characters of the random suffix. */
    private static final String SUFFIX_CHARACTERS = "abcdefghijklmnopqrstuvwxyz0123456789";

    /** Names Windows doesn't allow for a folder. */
    private static final Pattern RESERVED = Pattern.compile("con|prn|aux|nul|com[1-9]|lpt[1-9]");

    /** Creates the random suffix of an id. */
    private static final SecureRandom RANDOM = new SecureRandom();

    /** Remembers the folders of the instances, in the field {@code folders}. */
    private final JsonStorage registry;

    /** Returns the folder for the game directories of new instances. */
    private final Supplier<Path> root;

    /** The local Zyndex with the instances. */
    private final MemoryZyndex index = new MemoryZyndex();

    /** The folders that were already reported as unusable, so the log isn't filled on every access. */
    private final Set<Path> reported = new HashSet<>();

    /**
     * @param registryFile the file that remembers the folders of the instances
     * @param root         returns the folder for the game directories of new instances, asked on every access
     */
    public LocalInstances(Path registryFile, Supplier<Path> root) {
        this.registry = new JsonStorage(registryFile.toFile());
        this.root = root;
        index.title("NEX App instances");
    }

    /**
     * Looks for new and removed instances and returns all of them.
     *
     * @return the instances, newest first
     */
    public synchronized List<LocalInstance> list() {
        sync();
        List<LocalInstance> instances = new ArrayList<>();
        for (ZyndexResource resource : index.resourceList()) {
            LocalInstance instance = StoredInstance.of(resource);
            if (instance != null) {
                instances.add(instance);
            }
        }
        instances.sort(Comparator.comparingLong(LocalInstance::created).reversed());
        return instances;
    }

    /**
     * @param id the id of an instance
     * @return the instance, {@code null} if it doesn't exist (any more)
     */
    public synchronized LocalInstance get(String id) {
        if (!isId(id)) {
            return null;
        }
        sync();
        return known(id);
    }

    /**
     * Creates the game directory with the two instance files.
     *
     * @param name             the name shown in the library
     * @param version          the version of the instance
     * @param minecraftVersion the Minecraft version
     * @param loader           the mod loader
     * @param loaderVersion    the version of the mod loader, {@code null} for the recommended one
     * @return the new instance
     * @throws IOException if the folder or the files can't be written
     */
    public synchronized LocalInstance create(String name, String version, String minecraftVersion, ModLoader loader,
                                             String loaderVersion) throws IOException {
        sync();
        Path folder = root.get().toAbsolutePath().normalize();
        String id = uniqueId(name, folder);
        Path directory = folder.resolve(id);
        Files.createDirectories(directory);

        try {
            ObjectNode file = StoredInstance.create(id, name, version, minecraftVersion, loader, loaderVersion,
                    System.currentTimeMillis());
            writeObject(directory.resolve(INSTANCE_FILE), file);
            writeObject(directory.resolve(SETTINGS_FILE), Json.object());
        } catch (IOException e) {
            deleteTree(directory);
            throw e;
        }

        LocalInstance instance = get(id);
        if (instance == null) {
            throw new IOException("Could not read the new instance");
        }
        LOGGER.info("Created instance " + id + " (Minecraft " + minecraftVersion + ", " + loader + ")");
        return instance;
    }

    /**
     * Deletes an instance with all its files, including worlds and mods.
     *
     * @param id the id of the instance
     * @return {@code true} if the instance existed
     * @throws IOException if a file can't be deleted
     */
    public synchronized boolean delete(String id) throws IOException {
        LocalInstance instance = get(id);
        if (instance == null) {
            return false;
        }
        Path directory = instance.directory();
        if (Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            deleteTree(directory);
        }
        sync();
        LOGGER.info("Deleted instance " + id);
        return true;
    }

    /**
     * Remembers which game version an instance started with, so the next start can skip the installation.
     *
     * @param id      the id of the instance
     * @param version the id of the game version, for example the id of the Fabric profile
     * @return {@code true} if the instance exists and the value was saved
     */
    public synchronized boolean setInstalledVersion(String id, String version) {
        return editInstanceFile(id, node -> node.put("installedVersion", version));
    }

    /**
     * Stores the version of the mod loader of an instance in {@code modLoaderVersions}, under its first mod loader.
     *
     * @param id      the id of the instance
     * @param version the loader version
     * @return {@code true} if the instance exists, has a mod loader and the value was saved
     */
    public synchronized boolean setLoaderVersion(String id, String version) {
        return editInstanceFile(id, node -> {
            String loader = node.path("modLoaders").path(0).asString(null);
            if (loader == null || loader.isBlank()) {
                return;
            }
            ObjectNode versions;
            if (node.get("modLoaderVersions") instanceof ObjectNode existing) {
                versions = existing;
            } else {
                versions = node.putObject("modLoaderVersions");
            }
            versions.put(loader, version);
        });
    }

    /**
     * Remembers that an instance was started now.
     *
     * @param id the id of the instance
     * @return {@code true} if the instance exists and the value was saved
     */
    public synchronized boolean markPlayed(String id) {
        long now = System.currentTimeMillis();
        return editInstanceFile(id, node -> node.put("lastPlayed", now));
    }

    /**
     * Changes one setting of an instance in its {@value #SETTINGS_FILE}.
     *
     * @param id    the id of the instance
     * @param field the name of the setting, see {@link InstanceSettings#FIELDS}
     * @param value the new value, {@code null} to use the default again
     * @return {@code true} if the instance exists and the value was saved
     * @throws IllegalArgumentException if the field is unknown or the value is invalid
     */
    public synchronized boolean setSetting(String id, String field, JsonNode value) {
        JsonNode normalized = InstanceSettings.normalize(field, value);
        LocalInstance instance = known(id);
        if (instance == null) {
            return false;
        }

        Path file = instance.directory().resolve(SETTINGS_FILE);
        ObjectNode settings = readObject(file);
        if (settings == null) {
            settings = Json.object();
        }
        if (normalized == null) {
            settings.remove(field);
        } else {
            settings.set(field, normalized);
        }
        try {
            writeObject(file, settings);
        } catch (IOException e) {
            LOGGER.warn("Could not save the settings of instance " + id + ": " + e.getMessage());
            return false;
        }
        sync();
        return true;
    }

    /**
     * @param id a value to check
     * @return {@code true} if the value has the format of an instance id
     */
    public static boolean isId(String id) {
        return id != null && id.length() <= MAX_ID_LENGTH && ID.matcher(id).matches();
    }

    /**
     * @param id an instance id
     * @return the instance as the Zyndex knows it now, {@code null} if it doesn't
     */
    private LocalInstance known(String id) {
        if (!isId(id)) {
            return null;
        }
        return StoredInstance.of(index.resource(id));
    }

    /**
     * Brings the Zyndex in line with the folders: reads the instance files of all remembered folders and of the
     * instances folder, drops instances whose file is gone and remembers new folders.
     */
    private void sync() {
        List<Path> remembered = rememberedFolders();
        Set<Path> candidates = new LinkedHashSet<>(remembered);
        candidates.addAll(scan(root.get()));

        List<ZyndexResource> found = new ArrayList<>();
        List<Path> usable = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (Path folder : candidates) {
            ZyndexResource resource = load(folder);
            if (resource == null) {
                continue;
            }
            if (!ids.add(resource.id())) {
                report(folder, "another instance already uses the id " + resource.id());
                continue;
            }
            found.add(resource);
            usable.add(folder);
        }

        index.resources(found);
        if (!usable.equals(remembered)) {
            List<String> paths = new ArrayList<>();
            for (Path folder : usable) {
                paths.add(folder.toString());
            }
            registry.set("folders", paths);
        }
    }

    /**
     * Reads the instance files of a folder.
     *
     * @param folder the game directory of the instance
     * @return the resource of the instance, {@code null} if the folder has no usable instance
     */
    private ZyndexResource load(Path folder) {
        ObjectNode resource = readObject(folder.resolve(INSTANCE_FILE));
        if (resource == null) {
            return null;
        }
        Path name = folder.getFileName();
        String id = "";
        if (name != null) {
            id = name.toString();
        }
        if (!isId(id)) {
            report(folder, "the folder name must only contain a-z, 0-9 and hyphens");
            return null;
        }
        if (!"MOD_PACK".equals(resource.path("type").asString(null))
                || !(resource.get("latestVersion") instanceof ObjectNode version)) {
            report(folder, "it is not an instance");
            return null;
        }

        // The folder decides where the instance is and what it is called, whatever the file says
        resource.put("id", id);
        resource.put("slug", id);
        resource.put("origin", StoredInstance.ORIGIN);
        version.put("id", id);
        version.put("fileName", id);
        version.put("filePath", folder.toString());
        version.set("settings", readSettings(folder));
        return StoredInstance.read(resource);
    }

    /**
     * @param folder the game directory of an instance
     * @return the valid settings in its {@value #SETTINGS_FILE}, empty if there are none
     */
    private ObjectNode readSettings(Path folder) {
        ObjectNode settings = Json.object();
        ObjectNode file = readObject(folder.resolve(SETTINGS_FILE));
        if (file == null) {
            return settings;
        }
        for (String field : InstanceSettings.FIELDS) {
            try {
                JsonNode value = InstanceSettings.normalize(field, file.get(field));
                if (value != null) {
                    settings.set(field, value);
                }
            } catch (IllegalArgumentException e) {
                report(folder, "ignored the invalid setting " + field);
            }
        }
        return settings;
    }

    /**
     * Changes the {@value #INSTANCE_FILE} of an instance. Only what is in the file is written back, not what was
     * added to it in memory.
     *
     * @param id   the id of the instance
     * @param edit changes the latest version, where the instance keeps its own values
     * @return {@code true} if the instance exists and the file was saved
     */
    private boolean editInstanceFile(String id, Consumer<ObjectNode> edit) {
        LocalInstance instance = known(id);
        if (instance == null) {
            return false;
        }
        Path file = instance.directory().resolve(INSTANCE_FILE);
        ObjectNode resource = readObject(file);
        if (resource == null || !(resource.get("latestVersion") instanceof ObjectNode version)) {
            return false;
        }
        edit.accept(version);
        try {
            writeObject(file, resource);
        } catch (IOException e) {
            LOGGER.warn("Could not save instance " + id + ": " + e.getMessage());
            return false;
        }
        sync();
        return true;
    }

    /**
     * @param folder the instances folder
     * @return its subfolders that contain an {@value #INSTANCE_FILE}
     */
    private List<Path> scan(Path folder) {
        List<Path> folders = new ArrayList<>();
        Path absolute = folder.toAbsolutePath().normalize();
        if (!Files.isDirectory(absolute)) {
            return folders;
        }
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(absolute)) {
            for (Path entry : entries) {
                if (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS) && Files.isRegularFile(entry.resolve(INSTANCE_FILE))) {
                    folders.add(entry);
                }
            }
        } catch (IOException e) {
            LOGGER.warn("Could not read the instances folder: " + e.getMessage());
        }
        folders.sort(Comparator.comparing(Path::toString));
        return folders;
    }

    /**
     * @return the remembered instance folders
     */
    private List<Path> rememberedFolders() {
        List<Path> folders = new ArrayList<>();
        if (!(registry.getNode("folders") instanceof ArrayNode paths)) {
            return folders;
        }
        for (JsonNode path : paths) {
            try {
                folders.add(Path.of(path.asString("")).toAbsolutePath().normalize());
            } catch (InvalidPathException e) {
                continue;
            }
        }
        return folders;
    }

    /**
     * Logs why a folder isn't used, once.
     *
     * @param folder the folder
     * @param reason what is wrong
     */
    private void report(Path folder, String reason) {
        if (reported.add(folder)) {
            LOGGER.warn("Ignored " + folder + ": " + reason);
        }
    }

    /**
     * @param file a JSON file
     * @return its content, {@code null} if the file is missing, broken or not an object
     */
    private ObjectNode readObject(Path file) {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            if (Json.mapper().readTree(file.toFile()) instanceof ObjectNode object) {
                return object;
            }
        } catch (RuntimeException e) {
            report(file, "the file is not valid JSON");
        }
        return null;
    }

    /**
     * Writes a JSON file. A temporary file is replaced, so a crash never leaves half a file.
     *
     * @param file    the file
     * @param content the content
     * @throws IOException if the file can't be written
     */
    private static void writeObject(Path file, ObjectNode content) throws IOException {
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Json.mapper().writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), content);
        } catch (RuntimeException e) {
            throw new IOException(e.getMessage(), e);
        }
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    /**
     * Turns a name into an id: lowercase, only {@code a-z}, {@code 0-9} and hyphens. If the id is already taken by
     * an instance or a folder, a hyphen and a random text are appended.
     *
     * @param name   the name of the instance
     * @param folder the folder of the game directories
     * @return an id that is free
     */
    private String uniqueId(String name, Path folder) {
        String base = slug(name);
        String id = base;
        while (isTaken(id, folder)) {
            id = base + "-" + randomSuffix();
        }
        return id;
    }

    /**
     * @param id     an id
     * @param folder the folder of the game directories
     * @return {@code true} if an instance or a folder already uses the id
     */
    private boolean isTaken(String id, Path folder) {
        if (index.resource(id) != null) {
            return true;
        }
        return Files.exists(folder.resolve(id), LinkOption.NOFOLLOW_LINKS);
    }

    /**
     * @param name a name
     * @return the name as an id: accents removed, lowercase, everything except {@code a-z} and {@code 0-9} turned into
     * single hyphens, at most 48 characters, {@code instance} if nothing is left
     */
    static String slug(String name) {
        String plain = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        String slug = plain.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
        slug = slug.replaceAll("^-+|-+$", "");
        if (slug.length() > MAX_SLUG_LENGTH) {
            slug = slug.substring(0, MAX_SLUG_LENGTH).replaceAll("-+$", "");
        }
        if (slug.isEmpty()) {
            return "instance";
        }
        if (RESERVED.matcher(slug).matches()) {
            return "instance-" + slug;
        }
        return slug;
    }

    /**
     * @return a random text of lowercase letters and digits
     */
    private static String randomSuffix() {
        StringBuilder suffix = new StringBuilder();
        for (int i = 0; i < SUFFIX_LENGTH; i++) {
            suffix.append(SUFFIX_CHARACTERS.charAt(RANDOM.nextInt(SUFFIX_CHARACTERS.length())));
        }
        return suffix.toString();
    }

    /**
     * @param directory the folder to delete with everything in it
     * @throws IOException if a file can't be deleted
     */
    private static void deleteTree(Path directory) throws IOException {
        try (Stream<Path> files = Files.walk(directory)) {
            List<Path> deepestFirst = files.sorted(Comparator.reverseOrder()).toList();
            for (Path file : deepestFirst) {
                Files.delete(file);
            }
        }
    }
}

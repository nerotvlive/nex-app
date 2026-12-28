package com.zyneonstudios.apex.nexapp.integrations.zyndex.instance;

import com.zyneonstudios.apex.nexapp.data.JsonStorage;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.local.MemoryZyndex;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.local.StoredInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResource;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import com.zyneonstudios.apex.nexapp.utils.Json;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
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

    /** The name of the Markdown file with the description of an instance, it replaces the one of the metadata. */
    public static final String ABOUT_FILE = "nexAbout.md";

    /** The name the description file had in the old Zyneon launcher, it is renamed to {@link #ABOUT_FILE}. */
    public static final String LEGACY_ABOUT_FILE = "zyneonAbout.md";

    /** The largest description file that is read, in bytes. */
    public static final long MAX_ABOUT_SIZE = 1024 * 1024;

    /** The hidden folder in the game directory with the files of the app, see {@link #dataFolder}. */
    public static final String DATA_FOLDER = ".nex";

    /** The folder in {@link #DATA_FOLDER} with the pictures of the instance, see {@link #styleFolder}. */
    public static final String STYLE_FOLDER = "style";

    /** The folder in the game directory that held the pictures before, it is moved to {@link #styleFolder}. */
    public static final String LEGACY_STYLE_FOLDER = "nexStyle";

    /** The file that marks the game directory of another launcher used as an instance, see {@link #link}. */
    public static final String LINK_MARKER = "nexLinked";

    /** The pictures an instance can have, they are named like this in the {@value #STYLE_FOLDER} folder. */
    public static final List<String> STYLE_KINDS = List.of("icon", "logo", "thumbnail", "background");

    /** The file types a picture may have, with their media types. */
    public static final Map<String, String> IMAGE_TYPES = Map.of(
            "png", "image/png",
            "jpg", "image/jpeg",
            "jpeg", "image/jpeg",
            "gif", "image/gif",
            "webp", "image/webp");

    /** The largest picture that is accepted, in bytes. */
    public static final long MAX_IMAGE_SIZE = 25L * 1024 * 1024;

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

    /** The ids of the instances that are being installed, for example from a modpack; they can't be started yet. */
    private final Set<String> installing = ConcurrentHashMap.newKeySet();

    /**
     * Marks an instance as being installed or done.
     *
     * @param id         the id of the instance
     * @param installing {@code true} while it is being installed
     */
    public void installing(String id, boolean installing) {
        if (installing) {
            this.installing.add(id);
        } else {
            this.installing.remove(id);
        }
    }

    /**
     * @param id the id of an instance
     * @return {@code true} while it is being installed or its modpack is updated or repaired; it can't be started then
     */
    public boolean isInstalling(String id) {
        return installing.contains(id) || updating.contains(id);
    }

    /** The ids of the instances whose modpack is updated or repaired; unlike new ones they stay listed. */
    private final Set<String> updating = ConcurrentHashMap.newKeySet();

    /**
     * Marks an instance whose modpack is updated or repaired, or done with it.
     *
     * @param id       the id of the instance
     * @param updating {@code true} while its modpack is updated or repaired
     */
    public void updating(String id, boolean updating) {
        if (updating) {
            this.updating.add(id);
        } else {
            this.updating.remove(id);
        }
    }

    /**
     * @param id the id of an instance
     * @return {@code true} while its modpack is updated or repaired
     */
    public boolean isUpdating(String id) {
        return updating.contains(id);
    }

    /**
     * @param id the id of an instance
     * @return {@code true} while it is installed for the first time; it isn't listed then
     */
    public boolean isNew(String id) {
        return installing.contains(id);
    }

    /**
     * @return the ids of the instances whose modpack is updated or repaired
     */
    public Set<String> updatingIds() {
        return Set.copyOf(updating);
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
     * @return the new instance, owned by {@link StoredInstance#ANONYMOUS_OWNER}
     * @throws IOException if the folder or the files can't be written
     */
    public LocalInstance create(String name, String version, String minecraftVersion, ModLoader loader,
                                String loaderVersion) throws IOException {
        return create(name, version, minecraftVersion, loader, loaderVersion, null);
    }

    /**
     * Creates the game directory with the two instance files.
     *
     * @param name             the name shown in the library
     * @param version          the version of the instance
     * @param minecraftVersion the Minecraft version
     * @param loader           the mod loader
     * @param loaderVersion    the version of the mod loader, {@code null} for the recommended one
     * @param owner            the owner, {@link StoredInstance#ANONYMOUS_OWNER} if {@code null} or blank
     * @return the new instance
     * @throws IOException if the folder or the files can't be written
     */
    public synchronized LocalInstance create(String name, String version, String minecraftVersion, ModLoader loader,
                                             String loaderVersion, String owner) throws IOException {
        sync();
        name = instanceName(name);
        owner = owner == null ? null : cleanText(owner, InstanceChanges.MAX_TEXT_LENGTH);
        Path folder = root.get().toAbsolutePath().normalize();
        String id = uniqueId(name, folder);
        Path directory = folder.resolve(id);
        Files.createDirectories(directory);

        try {
            ObjectNode file = StoredInstance.create(id, name, version, minecraftVersion, loader, loaderVersion, owner,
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
     * Uses the game directory of another launcher as an instance: the instance files are written into that folder and
     * the folder is remembered. Deleting the instance later only removes these files again.
     *
     * @param folder           the game directory
     * @param name             the name shown in the library
     * @param minecraftVersion the Minecraft version
     * @param loader           the mod loader
     * @param loaderVersion    the version of the mod loader, {@code null} for the recommended one
     * @return the new instance
     * @throws IllegalArgumentException if the folder is missing or already an instance
     * @throws IOException              if the files can't be written
     */
    public synchronized LocalInstance link(Path folder, String name, String minecraftVersion, ModLoader loader,
                                           String loaderVersion) throws IOException {
        sync();
        Path directory = folder.toAbsolutePath().normalize();
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("The folder doesn't exist");
        }
        if (Files.exists(directory.resolve(INSTANCE_FILE))) {
            throw new IllegalArgumentException("The folder is already an instance");
        }
        name = instanceName(name);
        String id = uniqueId(name, root.get().toAbsolutePath().normalize());
        ObjectNode file = StoredInstance.create(id, name, "1.0", minecraftVersion, loader, loaderVersion, null,
                System.currentTimeMillis());
        writeObject(directory.resolve(INSTANCE_FILE), file);
        writeObject(directory.resolve(SETTINGS_FILE), Json.object());
        Files.writeString(directory.resolve(LINK_MARKER), "This folder is used by the NEX App. Deleting the instance there only removes its files.\n");
        List<String> paths = new ArrayList<>();
        for (Path remembered : rememberedFolders()) {
            paths.add(remembered.toString());
        }
        paths.add(directory.toString());
        registry.set("folders", paths);
        sync();
        LOGGER.info("Linked instance " + id + " to " + directory);
        return known(id);
    }

    /**
     * @param instance an instance
     * @return {@code true} if its game directory belongs to another launcher, see {@link #link}
     */
    public boolean isLinked(LocalInstance instance) {
        return Files.isRegularFile(instance.directory().resolve(LINK_MARKER), LinkOption.NOFOLLOW_LINKS);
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
        if (isLinked(instance)) {
            Files.deleteIfExists(directory.resolve(INSTANCE_FILE));
            Files.deleteIfExists(directory.resolve(SETTINGS_FILE));
            Files.deleteIfExists(directory.resolve(LINK_MARKER));
            for (Path folder : List.of(directory.resolve(DATA_FOLDER), directory.resolve(LEGACY_STYLE_FOLDER))) {
                if (Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) {
                    deleteTree(folder);
                }
            }
        } else if (Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            deleteTree(directory);
        }
        sync();
        LOGGER.info("Deleted instance " + id);
        return true;
    }

    /**
     * Changes the metadata of an instance, see {@link InstanceChanges} for the fields. If the Minecraft version or the
     * mod loader changes, the game is installed again on the next start.
     *
     * @param id      the id of the instance
     * @param changes the changes
     * @return the changed instance, {@code null} if it doesn't exist
     * @throws IllegalArgumentException if a field is unknown or a value is invalid
     * @throws IOException              if the file can't be written
     */
    public synchronized LocalInstance update(String id, JsonNode changes) throws IOException {
        LocalInstance instance = get(id);
        if (instance == null) {
            return null;
        }
        Path file = instance.directory().resolve(INSTANCE_FILE);
        ObjectNode resource = readObject(file);
        if (resource == null) {
            throw new IOException("Could not read the instance file");
        }
        InstanceChanges.apply(resource, changes);
        writeObject(file, resource);
        sync();
        LOGGER.info("Changed instance " + id);
        return known(id);
    }

    /**
     * Gives an instance a new id: its game directory is renamed. The caller has to make sure the instance doesn't run.
     *
     * @param id    the id of the instance
     * @param newId the new id, see {@link #isId}
     * @return the renamed instance, {@code null} if it doesn't exist
     * @throws IllegalArgumentException if the new id is invalid or already taken
     * @throws IOException              if the folder can't be renamed
     */
    public synchronized LocalInstance rename(String id, String newId) throws IOException {
        LocalInstance instance = get(id);
        if (instance == null) {
            return null;
        }
        if (id.equals(newId)) {
            return instance;
        }
        if (isLinked(instance)) {
            throw new IllegalArgumentException("A linked instance keeps its id");
        }
        if (!isId(newId) || RESERVED.matcher(newId).matches()) {
            throw new IllegalArgumentException("The id may only contain a-z, 0-9 and single hyphens");
        }
        Path parent = instance.directory().getParent();
        if (isTaken(newId, parent)) {
            throw new IllegalArgumentException("The id is already taken");
        }
        Path target = parent.resolve(newId);
        Files.move(instance.directory(), target);
        List<String> paths = new ArrayList<>();
        for (Path folder : rememberedFolders()) {
            paths.add(folder.equals(instance.directory()) ? target.toString() : folder.toString());
        }
        registry.set("folders", paths);
        sync();
        LOGGER.info("Renamed instance " + id + " to " + newId);
        return known(newId);
    }

    /**
     * @param id the id of the instance
     * @return the pictures the user chose in the app, by kind (see {@link #STYLE_KINDS}), each with the time it was
     * changed in milliseconds; empty if there are none or the instance doesn't exist
     */
    public synchronized Map<String, Long> localStyle(String id) {
        LocalInstance instance = known(id);
        if (instance == null) {
            return new TreeMap<>();
        }
        return localStyle(instance.directory());
    }

    /**
     * @param directory the game directory of an instance
     * @return the pictures the user chose in the app, by kind (see {@link #STYLE_KINDS}), each with the time it was
     * changed in milliseconds
     */
    public static Map<String, Long> localStyle(Path directory) {
        Map<String, Long> style = new TreeMap<>();
        for (String kind : STYLE_KINDS) {
            Path file = styleImage(directory, kind);
            if (file != null) {
                try {
                    style.put(kind, Files.getLastModifiedTime(file).toMillis());
                } catch (IOException e) {
                    continue;
                }
            }
        }
        return style;
    }

    /**
     * @param id   the id of the instance
     * @param kind the kind of picture, see {@link #STYLE_KINDS}
     * @return the picture the user chose in the app, {@code null} if there is none
     */
    public synchronized Path styleImage(String id, String kind) {
        LocalInstance instance = known(id);
        if (instance == null || !STYLE_KINDS.contains(kind)) {
            return null;
        }
        return styleImage(instance.directory(), kind);
    }

    /**
     * Copies a picture into the {@value #STYLE_FOLDER} folder of an instance. It replaces the picture of that kind,
     * and on screen also the address of the same picture in the metadata. The copy gets the current time (later than
     * the picture it replaces), not the one of its source, so the time always names this picture (the page caches it
     * by that time).
     *
     * @param id     the id of the instance
     * @param kind   the kind of picture, see {@link #STYLE_KINDS}
     * @param source the picture to copy
     * @return {@code true} if the instance exists and the picture was copied
     * @throws IllegalArgumentException if the kind is unknown or the file isn't a picture of an accepted type and size
     * @throws IOException              if the picture can't be copied
     */
    public synchronized boolean setStyleImage(String id, String kind, Path source) throws IOException {
        LocalInstance instance = get(id);
        if (instance == null) {
            return false;
        }
        if (!STYLE_KINDS.contains(kind)) {
            throw new IllegalArgumentException("Unknown picture " + kind);
        }
        String extension = extension(source);
        if (!IMAGE_TYPES.containsKey(extension) || !Files.isRegularFile(source)) {
            throw new IllegalArgumentException("Only PNG, JPG, GIF and WebP pictures are supported");
        }
        if (Files.size(source) > MAX_IMAGE_SIZE) {
            throw new IllegalArgumentException("The picture is larger than " + (MAX_IMAGE_SIZE / 1024 / 1024) + " MB");
        }
        dataFolder(instance.directory());
        Path folder = Files.createDirectories(styleFolder(instance.directory()));
        Path target = folder.resolve(kind + "." + extension);
        Path temp = folder.resolve(kind + "." + extension + ".tmp");
        Files.copy(source, temp, StandardCopyOption.REPLACE_EXISTING);
        long changed = System.currentTimeMillis();
        Path previous = styleImage(instance.directory(), kind);
        if (previous != null) {
            changed = Math.max(changed, Files.getLastModifiedTime(previous).toMillis() + 1);
        }
        Files.setLastModifiedTime(temp, FileTime.fromMillis(changed));
        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        for (String other : IMAGE_TYPES.keySet()) {
            if (!other.equals(extension)) {
                Files.deleteIfExists(folder.resolve(kind + "." + other));
            }
        }
        LOGGER.info("Changed the " + kind + " of instance " + id);
        return true;
    }

    /**
     * Removes the picture of a kind the user chose in the app, the address in the metadata is used again.
     *
     * @param id   the id of the instance
     * @param kind the kind of picture, see {@link #STYLE_KINDS}
     * @return {@code true} if the instance exists
     * @throws IOException if the picture can't be deleted
     */
    public synchronized boolean removeStyleImage(String id, String kind) throws IOException {
        LocalInstance instance = get(id);
        if (instance == null || !STYLE_KINDS.contains(kind)) {
            return false;
        }
        Path folder = styleFolder(instance.directory());
        for (String extension : IMAGE_TYPES.keySet()) {
            Files.deleteIfExists(folder.resolve(kind + "." + extension));
        }
        return true;
    }

    /**
     * @param directory the game directory of an instance
     * @param kind      the kind of picture
     * @return the picture of that kind in its {@link #styleFolder}, {@code null} if there is none
     */
    private static Path styleImage(Path directory, String kind) {
        Path folder = styleFolder(directory);
        for (String extension : IMAGE_TYPES.keySet()) {
            Path file = folder.resolve(kind + "." + extension);
            if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                return file;
            }
        }
        return null;
    }

    /**
     * @param file a file
     * @return the lowercase extension of its name, empty if it has none
     */
    public static String extension(Path file) {
        Path name = file.getFileName();
        if (name == null) {
            return "";
        }
        String text = name.toString();
        int dot = text.lastIndexOf('.');
        return dot < 0 ? "" : text.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * Reads the description file of an instance, see {@link #ABOUT_FILE}.
     *
     * @param id the id of the instance
     * @return the Markdown text, {@code null} if the instance has no description file or it can't be read or is larger
     * than {@link #MAX_ABOUT_SIZE}
     */
    public synchronized String about(String id) {
        LocalInstance instance = get(id);
        if (instance == null) {
            return null;
        }
        Path file = instance.directory().resolve(ABOUT_FILE);
        try {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                return null;
            }
            if (Files.size(file) > MAX_ABOUT_SIZE) {
                LOGGER.warn("The description of instance " + id + " is too large to show");
                return null;
            }
            return Files.readString(file);
        } catch (IOException e) {
            LOGGER.warn("Could not read the description of instance " + id + ": " + e.getMessage());
            return null;
        }
    }

    /**
     * Writes the description file of an instance, see {@link #ABOUT_FILE}. A temporary file is replaced, so a crash
     * never leaves half a file.
     *
     * @param id       the id of the instance
     * @param markdown the Markdown text
     * @return {@code true} if the instance exists and the file was written
     * @throws IllegalArgumentException if the text is larger than {@link #MAX_ABOUT_SIZE}
     * @throws IOException              if the file can't be written
     */
    public synchronized boolean writeAbout(String id, String markdown) throws IOException {
        LocalInstance instance = get(id);
        if (instance == null) {
            return false;
        }
        byte[] content = markdown.getBytes(StandardCharsets.UTF_8);
        if (content.length > MAX_ABOUT_SIZE) {
            throw new IllegalArgumentException("The description is too large");
        }
        Path file = instance.directory().resolve(ABOUT_FILE);
        Path temp = file.resolveSibling(ABOUT_FILE + ".tmp");
        Files.write(temp, content);
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        LOGGER.info("Changed the description file of instance " + id);
        return true;
    }

    /**
     * Renames the {@link #LEGACY_ABOUT_FILE} of an instance to {@link #ABOUT_FILE}. An existing {@link #ABOUT_FILE}
     * that is older is deleted first; if it is as new or newer, it is kept and the old file stays as it is.
     *
     * @param folder the game directory of the instance
     */
    static void migrateAbout(Path folder) {
        Path legacy = folder.resolve(LEGACY_ABOUT_FILE);
        if (!Files.isRegularFile(legacy, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        Path about = folder.resolve(ABOUT_FILE);
        try {
            if (Files.exists(about, LinkOption.NOFOLLOW_LINKS)) {
                if (!Files.getLastModifiedTime(about).toInstant().isBefore(Files.getLastModifiedTime(legacy).toInstant())) {
                    return;
                }
                Files.delete(about);
            }
            Files.move(legacy, about);
            LOGGER.info("Renamed " + LEGACY_ABOUT_FILE + " to " + ABOUT_FILE + " in " + folder.getFileName());
        } catch (IOException e) {
            LOGGER.warn("Could not rename " + LEGACY_ABOUT_FILE + " in " + folder.getFileName() + ": " + e.getMessage());
        }
    }

    /**
     * Creates the hidden folder of the app in a game directory. On Windows it gets the hidden attribute, on macOS and
     * Linux the leading dot hides it.
     *
     * @param directory the game directory of an instance
     * @return the folder
     * @throws IOException if it can't be created
     */
    public static Path dataFolder(Path directory) throws IOException {
        Path folder = Files.createDirectories(directory.resolve(DATA_FOLDER));
        hide(folder);
        return folder;
    }

    /**
     * Finds the folder with the pictures of an instance. Pictures in the {@value #LEGACY_STYLE_FOLDER} folder of older
     * versions and of imported packs are moved there first.
     *
     * @param directory the game directory of an instance
     * @return the folder, it may not exist yet
     */
    public static Path styleFolder(Path directory) {
        Path folder = directory.resolve(DATA_FOLDER).resolve(STYLE_FOLDER);
        Path legacy = directory.resolve(LEGACY_STYLE_FOLDER);
        if (!Files.isDirectory(legacy, LinkOption.NOFOLLOW_LINKS)) {
            return folder;
        }
        try {
            dataFolder(directory);
            Files.createDirectories(folder);
            try (DirectoryStream<Path> files = Files.newDirectoryStream(legacy)) {
                for (Path file : files) {
                    if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                        Files.move(file, folder.resolve(file.getFileName().toString()), StandardCopyOption.REPLACE_EXISTING);
                    }
                }
            }
            deleteTree(legacy);
            LOGGER.info("Moved " + LEGACY_STYLE_FOLDER + " to " + DATA_FOLDER + "/" + STYLE_FOLDER + " in " + directory.getFileName());
        } catch (IOException e) {
            LOGGER.warn("Could not move " + LEGACY_STYLE_FOLDER + " in " + directory.getFileName() + ": " + e.getMessage());
        }
        return folder;
    }

    /**
     * Gives a folder the hidden attribute on Windows. Failures and missing folders are ignored.
     *
     * @param folder the folder
     */
    private static void hide(Path folder) {
        if (!OperatingSystem.isWindows() || !Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try {
            Files.setAttribute(folder, "dos:hidden", true, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException | UnsupportedOperationException | SecurityException e) {
            LOGGER.debug("Could not hide " + folder + ": " + e.getMessage());
        }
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
     * Cleans a text that is shown in the interface, like the name of an instance from a modpack of the internet:
     * control characters and the characters that turn the writing direction (they can disguise a name) are removed,
     * blanks at the ends are cut and the text is shortened without splitting a character.
     *
     * @param text      the text, may be {@code null}
     * @param maxLength the most characters, counted as code points
     * @return the clean text, empty for {@code null}
     */
    public static String cleanText(String text, int maxLength) {
        if (text == null) return "";
        StringBuilder clean = new StringBuilder(Math.min(text.length(), maxLength * 2));
        text.codePoints()
                .filter(point -> !Character.isISOControl(point) && !(point >= 0x202A && point <= 0x202E) && !(point >= 0x2066 && point <= 0x2069))
                .forEach(clean::appendCodePoint);
        String stripped = clean.toString().strip();
        if (stripped.codePointCount(0, stripped.length()) <= maxLength) return stripped;
        return stripped.substring(0, stripped.offsetByCodePoints(0, maxLength)).strip();
    }

    /**
     * @param name a name for an instance
     * @return the cleaned name, see {@link #cleanText}, "Instance" if nothing is left
     */
    private static String instanceName(String name) {
        String clean = cleanText(name, MAX_LENGTH);
        return clean.isEmpty() ? "Instance" : clean;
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
            migrateAbout(folder);
            styleFolder(folder);
            hide(folder.resolve(DATA_FOLDER));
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
     * Reads the instance files of a folder. The folder decides where the instance is and what it is called, whatever
     * the file says.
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
        if (!isId(id) && Files.isRegularFile(folder.resolve(LINK_MARKER), LinkOption.NOFOLLOW_LINKS)) {
            id = resource.path("id").asString("");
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

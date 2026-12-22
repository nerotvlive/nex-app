package com.zyneonstudios.apex.nexapp.integrations.imports;

import com.zyneonstudios.apex.nexapp.downloads.DownloadManager;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Turns an instance of another launcher into a NEX instance: as a copy, moved out of the other launcher or linked, so
 * the instance uses the folder of the other launcher.
 */
public final class LauncherImporter {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("LauncherImporter");

    /** The kind of the download group that shows the import. */
    private static final String DOWNLOAD_KIND = "modpack";

    /** Files and folders of launchers and the game that aren't taken over, lowercase. */
    private static final Set<String> SKIPPED = Set.of("versions", "libraries", "assets", "runtime", "natives", "logs",
            "crash-reports", "bin", "cache", "webcache", "webcache2", "debug", ".mixin.out", ".fabric", ".quilt",
            "minecraftinstance.json", "profile.json", "instance.cfg", "mmc-pack.json", "launcher_profiles.json",
            "launcher_accounts.json", "launcher_settings.json", "launcher_msa_credentials.bin", "launcher_log.txt",
            "usercache.json", "usernamecache.json", "zyneoninstance.json", "zyneonsettings.json", "zyneoncontents.json",
            "client.jar", LocalInstances.INSTANCE_FILE.toLowerCase(Locale.ROOT),
            LocalInstances.SETTINGS_FILE.toLowerCase(Locale.ROOT), LocalInstances.LINK_MARKER.toLowerCase(Locale.ROOT));

    /**
     * The version files the NEX App 3 kept in the game directory, for example {@code 26.4.json} or
     * {@code fabric-loader-0.20.1-26.4.json}.
     */
    private static final Pattern VERSION_FILE = Pattern.compile("(\\d[\\w.+-]*|(fabric|quilt)-loader-.+|(neo)?forge-.+)\\.json");

    /** How an instance is taken over. */
    public enum Mode {

        /** The files are copied, the other launcher keeps its instance. */
        COPY,

        /** The files are moved and the instance is removed from the other launcher. */
        MOVE,

        /** The instance uses the folder of the other launcher. */
        LINK
    }

    /**
     * Links a new instance to the modpack the instance was installed from.
     */
    public interface PackAdopter {

        /**
         * @param instance the new instance
         * @param pack     the modpack
         * @throws IOException if the pack can't be loaded
         * @throws InterruptedException if the thread is interrupted while it waits
         */
        void adopt(LocalInstance instance, LauncherImports.Pack pack) throws IOException, InterruptedException;
    }

    /** The instances. */
    private final LocalInstances instances;

    /** Remembers what was imported. */
    private final ImportRegistry registry;

    /** Links instances to their modpack. */
    private final PackAdopter adopter;

    /**
     * @param instances the instances
     * @param registry  remembers what was imported
     * @param adopter   links instances to their modpack
     */
    public LauncherImporter(LocalInstances instances, ImportRegistry registry, PackAdopter adopter) {
        this.instances = instances;
        this.registry = registry;
        this.adopter = adopter;
    }

    /**
     * Imports an instance of another launcher.
     *
     * @param found          the instance
     * @param launcherFolder where its launcher keeps the instances, see {@link LauncherImports.Launcher#folder()}
     * @param mode           how it is taken over
     * @return the new instance
     * @throws IllegalArgumentException if the instance can't be imported like this
     * @throws IOException if the import fails or is cancelled
     */
    public LocalInstance importInstance(LauncherImports.Found found, String launcherFolder, Mode mode) throws IOException {
        if (found.minecraft() == null) throw new IllegalArgumentException("The Minecraft version is unknown");
        if (mode == Mode.MOVE && !found.movable()) throw new IllegalArgumentException("The instance can't be moved");
        Path source = Path.of(found.folder()).toAbsolutePath().normalize();
        if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) throw new IllegalArgumentException("The folder doesn't exist");
        LocalInstance instance;
        if (mode == Mode.LINK) {
            instance = instances.link(source, found.name(), found.minecraft(), found.loader(), found.loaderVersion());
        } else {
            if (mode == Mode.MOVE) forget(found, Path.of(launcherFolder));
            DownloadManager.Job job = DownloadManager.INSTANCE.enqueue(DOWNLOAD_KIND, found.name());
            instance = job.execute(() -> take(found, source, mode, job));
        }
        registry.remember(found.folder(), instance.id());
        boolean linked = false;
        if (found.pack() != null) {
            try {
                adopter.adopt(instance, found.pack());
                linked = true;
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("The instance " + instance.id() + " couldn't be linked to its modpack: " + e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (LauncherImports.NEX_APP_3.equals(found.launcher())) {
            NexApp3Values.apply(instances, instance, source, !linked);
        }
        LOGGER.info("Imported " + found.launcher() + " instance into " + instance.id() + " (" + mode + ")");
        return instance;
    }

    /**
     * Copies or moves the files into a new instance.
     *
     * @param found  the instance of the other launcher
     * @param source its game directory
     * @param mode   {@link Mode#COPY} or {@link Mode#MOVE}
     * @param job    the download group, for the progress
     * @return the new instance
     * @throws IOException if a file can't be taken over
     */
    private LocalInstance take(LauncherImports.Found found, Path source, Mode mode, DownloadManager.Job job) throws IOException {
        LocalInstance instance = instances.create(found.name(), "1.0", found.minecraft(), found.loader(), found.loaderVersion());
        instances.installing(instance.id(), true);
        try {
            if (mode == Mode.MOVE) {
                move(source, instance.directory(), job);
                Path root = Path.of(found.root()).toAbsolutePath().normalize();
                if (Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) deleteTree(root);
            } else {
                copy(source, instance.directory(), job);
            }
            return instance;
        } catch (IOException | RuntimeException e) {
            if (mode == Mode.COPY) {
                try {
                    instances.delete(instance.id());
                } catch (IOException cleanup) {
                    LOGGER.warn("Couldn't remove the half copied instance " + instance.id() + ": " + cleanup.getMessage());
                }
            }
            throw e;
        } finally {
            instances.installing(instance.id(), false);
        }
    }

    /**
     * Removes the instance from its launcher before it is moved. Launchers that only look at their folders need
     * nothing.
     *
     * @param found          the instance
     * @param launcherFolder where its launcher keeps the instances
     * @throws IOException if the launcher's files can't be changed
     */
    private static void forget(LauncherImports.Found found, Path launcherFolder) throws IOException {
        switch (found.launcher()) {
            case "modrinth" -> {
                Path root = Path.of(found.root());
                Path database = launcherFolder.getParent() == null ? null : launcherFolder.getParent().resolve("app.db");
                if (database != null && Files.isRegularFile(database)) {
                    ModrinthAppDatabase.remove(database, root.getFileName().toString());
                }
            }
            case "minecraft" -> removeProfile(launcherFolder.resolve("launcher_profiles.json"), Path.of(found.folder()));
            default -> {
            }
        }
    }

    /**
     * Removes the profiles with a game directory from the profiles of the Minecraft Launcher.
     *
     * @param file the {@code launcher_profiles.json}
     * @param game the game directory
     * @throws IOException if the file can't be changed
     */
    static void removeProfile(Path file, Path game) throws IOException {
        if (!Files.isRegularFile(file)) return;
        JsonNode root = Json.mapper().readTree(Files.readString(file, StandardCharsets.UTF_8));
        if (!(root.path("profiles") instanceof ObjectNode profiles)) return;
        Path target = game.toAbsolutePath().normalize();
        List<String> remove = new ArrayList<>();
        for (Map.Entry<String, JsonNode> entry : profiles.properties()) {
            String dir = entry.getValue().path("gameDir").asString("");
            if (!dir.isBlank() && Path.of(dir).toAbsolutePath().normalize().equals(target)) remove.add(entry.getKey());
        }
        if (remove.isEmpty()) return;
        remove.forEach(profiles::remove);
        Path temp = file.resolveSibling(file.getFileName() + ".nex.tmp");
        Files.writeString(temp, Json.mapper().writerWithDefaultPrettyPrinter().writeValueAsString(root), StandardCharsets.UTF_8);
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * Moves the entries of a game directory without the files of the launcher and the game. Entries that can't be
     * moved, for example to another drive, are copied and deleted.
     *
     * @param source the game directory of the other launcher
     * @param target the game directory of the new instance
     * @param job    the download group, for the progress
     * @throws IOException if an entry can't be moved
     */
    private static void move(Path source, Path target, DownloadManager.Job job) throws IOException {
        List<Path> entries = new ArrayList<>();
        try (DirectoryStream<Path> children = Files.newDirectoryStream(source)) {
            for (Path child : children) {
                if (!skipped(source.relativize(child))) entries.add(child);
            }
        }
        int done = 0;
        for (Path entry : entries) {
            Path destination = target.resolve(entry.getFileName().toString());
            try {
                Files.move(entry, destination);
            } catch (IOException e) {
                copyTree(entry, destination);
                deleteTree(entry);
            }
            job.progress(++done, entries.size());
        }
    }

    /**
     * Copies a game directory without the files of the launcher and the game.
     *
     * @param source the game directory of the other launcher
     * @param target the game directory of the new instance
     * @param job    the download group, for the progress
     * @throws IOException if a file can't be copied
     */
    private static void copy(Path source, Path target, DownloadManager.Job job) throws IOException {
        List<Path> files = new ArrayList<>();
        long total = 0;
        try (Stream<Path> entries = Files.walk(source)) {
            Iterator<Path> iterator = entries.iterator();
            while (iterator.hasNext()) {
                Path file = iterator.next();
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || skipped(source.relativize(file))) continue;
                files.add(file);
                total += Files.size(file);
            }
        }
        long done = 0;
        for (Path file : files) {
            Path destination = target.resolve(source.relativize(file).toString());
            Files.createDirectories(destination.getParent());
            Files.copy(file, destination, StandardCopyOption.REPLACE_EXISTING);
            done += Files.size(file);
            job.progress(done, total);
        }
    }

    /**
     * @param source a file or folder
     * @param target where to copy it
     * @throws IOException if a file can't be copied
     */
    private static void copyTree(Path source, Path target) throws IOException {
        try (Stream<Path> entries = Files.walk(source)) {
            Iterator<Path> iterator = entries.iterator();
            while (iterator.hasNext()) {
                Path file = iterator.next();
                Path destination = target.resolve(source.relativize(file).toString());
                if (Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS)) {
                    Files.createDirectories(destination);
                } else {
                    Files.createDirectories(destination.getParent());
                    Files.copy(file, destination, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    /**
     * @param path a file or folder
     * @throws IOException if something can't be deleted
     */
    private static void deleteTree(Path path) throws IOException {
        try (Stream<Path> entries = Files.walk(path)) {
            List<Path> all = entries.sorted((a, b) -> b.getNameCount() - a.getNameCount()).toList();
            for (Path entry : all) {
                Files.deleteIfExists(entry);
            }
        }
    }

    /**
     * @param relative a path in the game directory
     * @return {@code true} if its first part is a file or folder of the launcher or the game, or a version file the
     * NEX App 3 kept in the game directory
     */
    static boolean skipped(Path relative) {
        if (relative.getNameCount() == 0) return true;
        String first = relative.getName(0).toString().toLowerCase(Locale.ROOT);
        return SKIPPED.contains(first) || (relative.getNameCount() == 1 && (first.endsWith(".log") || VERSION_FILE.matcher(first).matches()));
    }
}

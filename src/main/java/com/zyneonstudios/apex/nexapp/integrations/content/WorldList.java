package com.zyneonstudios.apex.nexapp.integrations.content;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.logging.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * The worlds of an instance: the folders in {@code saves} with a {@code level.dat}.
 */
public final class WorldList {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("WorldList");

    /** The largest world archive that is unpacked. */
    private static final long MAX_UNPACKED = 8L * 1024 * 1024 * 1024;

    /**
     * A world as the library shows it.
     *
     * @param folder     the folder in {@code saves}
     * @param name       the name of the world
     * @param lastPlayed when it was last played, in milliseconds, {@code 0} if unknown
     * @param gameMode   {@code survival}, {@code creative}, {@code adventure}, {@code spectator} or {@code null}
     * @param hardcore   {@code true} for hardcore worlds
     * @param cheats     {@code true} if commands are allowed
     * @param version    the Minecraft version it was last saved with, {@code null} if unknown
     * @param size       the size of the folder in bytes
     * @param icon       {@code true} if the world has an {@code icon.png}
     */
    public record World(String folder, String name, long lastPlayed, String gameMode, boolean hardcore, boolean cheats,
                        String version, long size, boolean icon) {
    }

    /**
     * Only static methods.
     */
    private WorldList() {
    }

    /**
     * @param instance an instance
     * @return its {@code saves} folder
     */
    public static Path folder(LocalInstance instance) {
        return instance.directory().resolve("saves");
    }

    /**
     * @param instance an instance
     * @return its worlds, last played first
     * @throws IOException if the folder can't be read
     */
    public static List<World> list(LocalInstance instance) throws IOException {
        Path saves = folder(instance);
        if (!Files.isDirectory(saves)) return List.of();
        List<World> worlds = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(saves)) {
            for (Path folder : stream) {
                if (Files.isRegularFile(folder.resolve("level.dat"))) {
                    worlds.add(read(folder));
                }
            }
        }
        worlds.sort(Comparator.comparingLong(World::lastPlayed).reversed().thenComparing(World::name));
        return worlds;
    }

    /**
     * @param folder a world folder
     * @return the world, with the folder name as name if {@code level.dat} can't be read
     */
    private static World read(Path folder) {
        String name = folder.getFileName().toString();
        long size = size(folder);
        boolean icon = Files.isRegularFile(folder.resolve("icon.png"));
        try {
            Map<String, Object> root = Nbt.read(folder.resolve("level.dat"));
            Object levelName = Nbt.path(root, "Data", "LevelName");
            Object lastPlayed = Nbt.path(root, "Data", "LastPlayed");
            Object gameType = Nbt.path(root, "Data", "GameType");
            Object hardcore = Nbt.path(root, "Data", "hardcore");
            Object cheats = Nbt.path(root, "Data", "allowCommands");
            Object version = Nbt.path(root, "Data", "Version", "Name");
            return new World(name, levelName instanceof String text && !text.isBlank() ? text : name,
                    lastPlayed instanceof Long time ? time : 0, gameMode(gameType),
                    hardcore instanceof Byte value && value != 0, cheats instanceof Byte value && value != 0,
                    version instanceof String text ? text : null, size, icon);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Couldn't read the world " + name + ": " + e.getMessage());
            return new World(name, name, 0, null, false, false, null, size, icon);
        }
    }

    /**
     * @param gameType the {@code GameType} of a {@code level.dat}
     * @return its name, {@code null} if unknown
     */
    private static String gameMode(Object gameType) {
        if (!(gameType instanceof Integer value)) return null;
        return switch (value) {
            case 0 -> "survival";
            case 1 -> "creative";
            case 2 -> "adventure";
            case 3 -> "spectator";
            default -> null;
        };
    }

    /**
     * @param folder a folder
     * @return the size of all files in it, {@code 0} if it can't be read
     */
    private static long size(Path folder) {
        try (Stream<Path> walk = Files.walk(folder)) {
            return walk.filter(Files::isRegularFile).mapToLong(WorldList::fileSize).sum();
        } catch (IOException | RuntimeException e) {
            return 0;
        }
    }

    /**
     * @param file a file
     * @return its size, {@code 0} if it can't be read
     */
    private static long fileSize(Path file) {
        try {
            return Files.size(file);
        } catch (IOException e) {
            return 0;
        }
    }

    /**
     * Adds worlds: folders with a {@code level.dat} are copied, zip files with a world inside are unpacked. A free folder
     * name is chosen when the name is taken.
     *
     * @param instance the instance
     * @param sources  folders or zip files
     * @return the folder names of the added worlds and the names of sources without a world
     * @throws IOException if copying or unpacking fails
     */
    public static ContentManager.Added add(LocalInstance instance, List<Path> sources) throws IOException {
        Path saves = folder(instance);
        Files.createDirectories(saves);
        List<String> added = new ArrayList<>();
        List<String> rejected = new ArrayList<>();
        for (Path source : sources) {
            String name = source.getFileName().toString();
            if (Files.isDirectory(source) && Files.isRegularFile(source.resolve("level.dat"))) {
                Path target = free(saves, name);
                ContentManager.copyTree(source, target);
                added.add(target.getFileName().toString());
            } else if (Files.isRegularFile(source) && name.toLowerCase(java.util.Locale.ROOT).endsWith(".zip")) {
                String world = unpack(source, saves, name.substring(0, name.length() - 4));
                if (world == null) {
                    rejected.add(name);
                } else {
                    added.add(world);
                }
            } else {
                rejected.add(name);
            }
        }
        return new ContentManager.Added(added, rejected);
    }

    /**
     * Unpacks the world in a zip file: the folder that holds the {@code level.dat} closest to the root.
     *
     * @param zip      the zip file
     * @param saves    the {@code saves} folder
     * @param fallback the folder name if the world sits at the root of the archive
     * @return the folder name of the unpacked world, {@code null} if the archive holds no world
     * @throws IOException if unpacking fails or the archive is too large
     */
    private static String unpack(Path zip, Path saves, String fallback) throws IOException {
        String root = null;
        try (ZipInputStream input = new ZipInputStream(Files.newInputStream(zip))) {
            ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                String name = entry.getName().replace('\\', '/');
                if (name.equals("level.dat") || name.endsWith("/level.dat")) {
                    String prefix = name.substring(0, name.length() - "level.dat".length());
                    if (root == null || prefix.length() < root.length()) root = prefix;
                }
            }
        }
        if (root == null) return null;
        String folderName = root.isEmpty() ? fallback : Path.of(root).getFileName().toString();
        Path target = free(saves, folderName);
        Path staging = Files.createTempDirectory(saves, ".nex-world-");
        long written = 0;
        try {
            try (ZipInputStream input = new ZipInputStream(Files.newInputStream(zip))) {
                ZipEntry entry;
                while ((entry = input.getNextEntry()) != null) {
                    String name = entry.getName().replace('\\', '/');
                    if (!name.startsWith(root) || name.length() == root.length()) continue;
                    Path destination = staging.resolve(name.substring(root.length())).normalize();
                    if (!destination.startsWith(staging)) throw new IOException("The archive points outside its folder");
                    if (entry.isDirectory()) {
                        Files.createDirectories(destination);
                        continue;
                    }
                    Files.createDirectories(destination.getParent());
                    written += Files.copy(limited(input, MAX_UNPACKED - written), destination, StandardCopyOption.REPLACE_EXISTING);
                    if (written >= MAX_UNPACKED) throw new IOException("The world is too large");
                }
            }
            Files.move(staging, target);
            return target.getFileName().toString();
        } finally {
            ContentManager.deleteTree(staging);
        }
    }

    /**
     * @param input a stream
     * @param limit how many bytes may still be read
     * @return a stream that ends after the limit
     */
    private static InputStream limited(InputStream input, long limit) {
        return new InputStream() {
            /** Bytes left. */
            private long left = limit;

            @Override
            public int read() throws IOException {
                if (left <= 0) return -1;
                int value = input.read();
                if (value >= 0) left--;
                return value;
            }

            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                if (left <= 0) return -1;
                int read = input.read(buffer, offset, (int) Math.min(length, left));
                if (read > 0) left -= read;
                return read;
            }
        };
    }

    /**
     * @param saves the {@code saves} folder
     * @param name  a wanted folder name
     * @return a folder that doesn't exist yet: the name, else the name with {@code (2)}, {@code (3)} and so on
     */
    private static Path free(Path saves, String name) {
        String safe = name.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        if (safe.isEmpty() || safe.startsWith(".")) safe = "World";
        Path candidate = saves.resolve(safe);
        int number = 2;
        while (Files.exists(candidate)) {
            candidate = saves.resolve(safe + " (" + number + ")");
            number++;
        }
        return candidate;
    }
}

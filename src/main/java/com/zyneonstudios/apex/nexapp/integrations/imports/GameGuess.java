package com.zyneonstudios.apex.nexapp.integrations.imports;

import com.zyneonstudios.apex.nexapp.integrations.content.Nbt;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/**
 * Works out the Minecraft version and the mod loader of a game directory when a launcher doesn't name them: from the
 * last log, the worlds and the mods.
 */
final class GameGuess {

    /** How many lines of the log are read at most. */
    private static final int MAX_LOG_LINES = 400;

    /** How many worlds and mods are looked at at most. */
    private static final int MAX_FILES = 20;

    /** The Fabric or Quilt start line, for example {@code Loading Minecraft 1.21.4 with Fabric Loader 0.16.9}. */
    private static final Pattern LOADER_LINE = Pattern.compile("Loading Minecraft (\\S+) with (Fabric|Quilt) Loader (\\S+)");

    /** The Minecraft version among the start arguments of Forge and NeoForge. */
    private static final Pattern FML_MINECRAFT = Pattern.compile("--fml\\.mcVersion,? (\\S+?)[,\\]]");

    /** The Forge version among the start arguments. */
    private static final Pattern FML_FORGE = Pattern.compile("--fml\\.forgeVersion,? (\\S+?)[,\\]]");

    /** The NeoForge version among the start arguments. */
    private static final Pattern FML_NEOFORGE = Pattern.compile("--fml\\.neoForgeVersion,? (\\S+?)[,\\]]");

    /** The line of Vanilla, for example {@code Minecraft Version: 1.21.4} or {@code Setting user} after the version. */
    private static final Pattern VANILLA_LINE = Pattern.compile("(?:Minecraft Version:|Starting Minecraft|Loading Minecraft) (\\d[\\w.\\-]*)");

    /**
     * What was found.
     *
     * @param minecraft     the Minecraft version, {@code null} if unknown
     * @param loader        the mod loader, {@code null} if unknown
     * @param loaderVersion the version of the mod loader, {@code null} if unknown
     */
    record Guess(String minecraft, ModLoader loader, String loaderVersion) {
    }

    /**
     * Not to be instantiated.
     */
    private GameGuess() {
    }

    /**
     * @param directory a game directory
     * @return what the files tell
     */
    static Guess guess(Path directory) {
        Guess log = fromLog(directory.resolve("logs").resolve("latest.log"));
        String minecraft = log.minecraft() != null ? log.minecraft() : fromWorlds(directory.resolve("saves"));
        ModLoader loader = log.loader() != null ? log.loader() : fromMods(directory.resolve("mods"));
        return new Guess(minecraft, loader, log.loaderVersion());
    }

    /**
     * @param file the last log of the game
     * @return what its first lines tell
     */
    static Guess fromLog(Path file) {
        if (!Files.isRegularFile(file)) return new Guess(null, null, null);
        String minecraft = null;
        ModLoader loader = null;
        String loaderVersion = null;
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            int count = 0;
            while ((line = reader.readLine()) != null && count++ < MAX_LOG_LINES) {
                Matcher fabric = LOADER_LINE.matcher(line);
                if (fabric.find()) {
                    return new Guess(fabric.group(1), "Quilt".equals(fabric.group(2)) ? ModLoader.QUILT : ModLoader.FABRIC, fabric.group(3));
                }
                Matcher fml = FML_MINECRAFT.matcher(line);
                if (fml.find()) minecraft = fml.group(1);
                Matcher neoforge = FML_NEOFORGE.matcher(line);
                if (neoforge.find()) {
                    loader = ModLoader.NEOFORGE;
                    loaderVersion = neoforge.group(1);
                }
                Matcher forge = FML_FORGE.matcher(line);
                if (forge.find() && loader == null) {
                    loader = ModLoader.FORGE;
                    loaderVersion = forge.group(1);
                }
                Matcher vanilla = VANILLA_LINE.matcher(line);
                if (minecraft == null && vanilla.find()) minecraft = vanilla.group(1);
                if (minecraft != null && loader != null) break;
            }
        } catch (IOException | RuntimeException e) {
            return new Guess(null, null, null);
        }
        return new Guess(minecraft, loader, loaderVersion);
    }

    /**
     * @param saves the {@code saves} folder
     * @return the version the newest world was last played with, {@code null} if none tells
     */
    static String fromWorlds(Path saves) {
        if (!Files.isDirectory(saves)) return null;
        String version = null;
        long newest = Long.MIN_VALUE;
        int count = 0;
        try (DirectoryStream<Path> worlds = Files.newDirectoryStream(saves)) {
            for (Path world : worlds) {
                if (count++ >= MAX_FILES) break;
                Path level = world.resolve("level.dat");
                if (!Files.isRegularFile(level)) continue;
                try {
                    Map<String, Object> root = Nbt.read(level);
                    Object name = Nbt.path(root, "Data", "Version", "Name");
                    Object played = Nbt.path(root, "Data", "LastPlayed");
                    long time = played instanceof Number number ? number.longValue() : 0;
                    if (name instanceof String text && time >= newest) {
                        version = text;
                        newest = time;
                    }
                } catch (IOException | RuntimeException e) {
                    continue;
                }
            }
        } catch (IOException e) {
            return version;
        }
        return version;
    }

    /**
     * @param mods the {@code mods} folder
     * @return the mod loader the mods are made for, {@code null} if there are none or it is unclear
     */
    static ModLoader fromMods(Path mods) {
        if (!Files.isDirectory(mods)) return null;
        int count = 0;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(mods, "*.jar")) {
            for (Path file : files) {
                if (count++ >= MAX_FILES) break;
                ModLoader loader = loaderOf(file);
                if (loader != null) return loader;
            }
        } catch (IOException e) {
            return null;
        }
        return null;
    }

    /**
     * @param jar a mod
     * @return the mod loader its metadata names, {@code null} if it names none
     */
    private static ModLoader loaderOf(Path jar) {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (Map.Entry<String, ModLoader> entry : List.of(
                    Map.entry("META-INF/neoforge.mods.toml", ModLoader.NEOFORGE),
                    Map.entry("quilt.mod.json", ModLoader.QUILT),
                    Map.entry("fabric.mod.json", ModLoader.FABRIC),
                    Map.entry("META-INF/mods.toml", ModLoader.FORGE))) {
                if (zip.getEntry(entry.getKey()) != null) return entry.getValue();
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
        return null;
    }
}

package com.zyneonstudios.apex.nexapp.integrations.packs;

import com.zyneonstudios.apex.nexapp.integrations.content.ContentCache;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Takes over files of a pack the user downloaded by hand because the platform doesn't let apps download them: they
 * are looked for in the downloads folder of the user, checked by SHA-1 and copied to where the pack wants them.
 */
public final class BlockedFiles {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("BlockedFiles");

    /**
     * Only static methods.
     */
    private BlockedFiles() {
    }

    /**
     * @return the downloads folder of the user: {@code XDG_DOWNLOAD_DIR} on Linux if set, else {@code ~/Downloads}
     */
    public static Path downloadsFolder() {
        Path home = Path.of(System.getProperty("user.home"));
        if (OperatingSystem.isLinux()) {
            Path dirs = home.resolve(".config").resolve("user-dirs.dirs");
            try {
                if (Files.isRegularFile(dirs)) {
                    for (String line : Files.readAllLines(dirs)) {
                        String trimmed = line.trim();
                        if (!trimmed.startsWith("XDG_DOWNLOAD_DIR=")) continue;
                        String value = trimmed.substring("XDG_DOWNLOAD_DIR=".length()).replace("\"", "").replace("$HOME", home.toString());
                        if (!value.isBlank()) return Path.of(value);
                    }
                }
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("Couldn't read the user folders: " + e.getMessage());
            }
        }
        return home.resolve("Downloads");
    }

    /**
     * Takes over the blocked files of an instance that are in a folder.
     *
     * @param instance the instance
     * @param folder   the folder to look in, usually {@link #downloadsFolder()}
     * @return the files that are still missing
     * @throws IOException if the link can't be written
     */
    public static List<PackLink.Blocked> resolve(LocalInstance instance, Path folder) throws IOException {
        PackLink link = PackLink.read(instance.directory());
        if (link == null || link.blocked().isEmpty()) return List.of();
        List<PackLink.Blocked> remaining = new ArrayList<>();
        for (PackLink.Blocked blocked : link.blocked()) {
            if (!take(instance, blocked, folder)) remaining.add(blocked);
        }
        if (remaining.size() != link.blocked().size()) {
            link.withBlocked(remaining).write(instance.directory());
        }
        return remaining;
    }

    /**
     * @param instance the instance
     * @param blocked  a blocked file
     * @param folder   the folder to look in
     * @return {@code true} if the file was found, checked and copied
     */
    private static boolean take(LocalInstance instance, PackLink.Blocked blocked, Path folder) {
        try {
            Path target = instance.directory().resolve(PackInstaller.safePath(blocked.target()));
            if (Files.isRegularFile(target) && matches(target, blocked.sha1())) return true;
            Path candidate = folder.resolve(blocked.fileName());
            if (!blocked.fileName().equals(candidate.getFileName().toString()) || !Files.isRegularFile(candidate)) return false;
            if (!matches(candidate, blocked.sha1())) {
                LOGGER.warn(blocked.fileName() + " in the downloads folder doesn't match the pack");
                return false;
            }
            Files.createDirectories(target.getParent());
            Files.copy(candidate, target, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            LOGGER.warn("Couldn't take over " + blocked.fileName() + ": " + e.getMessage());
            return false;
        }
    }

    /**
     * @param file a file
     * @param sha1 the expected SHA-1, {@code null} to accept any
     * @return {@code true} if the file matches
     * @throws IOException if the file can't be read
     */
    private static boolean matches(Path file, String sha1) throws IOException {
        return sha1 == null || sha1.equalsIgnoreCase(ContentCache.sha1(file));
    }
}

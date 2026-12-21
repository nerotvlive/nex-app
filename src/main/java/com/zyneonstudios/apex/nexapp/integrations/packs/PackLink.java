package com.zyneonstudios.apex.nexapp.integrations.packs;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.core.JacksonException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * The project an instance was installed from, kept in {@code .nex/pack.json} in its game directory. It names the
 * files the pack brought, so an update can replace them and keep what the user added.
 *
 * @param source        {@code modrinth} or {@code curseforge}
 * @param projectId     the project
 * @param versionId     the installed version (Modrinth) or file (CurseForge)
 * @param versionNumber the installed version as people read it
 * @param title         the name of the project
 * @param url           the page of the project
 * @param iconUrl       the icon of the project, {@code null} without one
 * @param installed     when the version was installed, in milliseconds
 * @param files         the paths of the files the pack brought, relative to the game directory, with {@code /}
 * @param blocked       files the platform doesn't let apps download; the user has to download them
 */
public record PackLink(String source, String projectId, String versionId, String versionNumber, String title, String url,
                       String iconUrl, long installed, List<String> files, List<Blocked> blocked) {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("PackLink");

    /**
     * A file the user has to download by hand.
     *
     * @param fileName    the file name
     * @param projectName the name of its project
     * @param url         the page to download it from
     * @param target      where it goes, relative to the game directory, with {@code /}
     * @param sha1        the expected SHA-1, {@code null} if unknown
     */
    public record Blocked(String fileName, String projectName, String url, String target, String sha1) {
    }

    /**
     * @param directory a game directory
     * @return the file of the link
     */
    public static Path file(Path directory) {
        return directory.resolve(".nex").resolve("pack.json");
    }

    /**
     * @param directory a game directory
     * @return the link, {@code null} if the instance isn't linked or the file is broken
     */
    public static PackLink read(Path directory) {
        Path file = file(directory);
        if (!Files.isRegularFile(file)) return null;
        try {
            return Json.mapper().readValue(file.toFile(), PackLink.class);
        } catch (JacksonException | IllegalArgumentException e) {
            LOGGER.warn("The pack link of " + directory.getFileName() + " is broken: " + e.getMessage());
            return null;
        }
    }

    /**
     * @param directory a game directory
     * @throws IOException if the file can't be written
     */
    public void write(Path directory) throws IOException {
        Path file = file(directory);
        Files.createDirectories(file.getParent());
        Path temporary = file.resolveSibling("pack.json.tmp");
        try {
            Json.mapper().writeValue(temporary.toFile(), this);
        } catch (JacksonException e) {
            throw new IOException("Couldn't write the pack link", e);
        }
        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * @param remaining the files that still have to be downloaded by hand
     * @return a copy with those blocked files
     */
    public PackLink withBlocked(List<Blocked> remaining) {
        return new PackLink(source, projectId, versionId, versionNumber, title, url, iconUrl, installed, files, List.copyOf(remaining));
    }
}

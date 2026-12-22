package com.zyneonstudios.apex.nexapp.integrations.packs;

import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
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
 * @param update        the newest version found by the last check, {@code null} before a check or if it is installed
 * @param updateMode    how new versions are installed: {@value #MODE_START} (before the next start, the default),
 *                      {@value #MODE_ASK} (ask before the start) or {@value #MODE_BACKGROUND} (right away in the
 *                      background); {@code null} for the default
 */
public record PackLink(String source, String projectId, String versionId, String versionNumber, String title, String url,
                       String iconUrl, long installed, List<String> files, List<Blocked> blocked, Update update,
                       String updateMode) {

    /** Updates are installed before the next start. */
    public static final String MODE_START = "start";

    /** The user is asked before the start and can skip the update. */
    public static final String MODE_ASK = "ask";

    /** Updates are installed in the background as soon as they are found. */
    public static final String MODE_BACKGROUND = "background";

    /**
     * A newer version of the pack.
     *
     * @param versionId     the version (Modrinth) or file (CurseForge)
     * @param versionNumber the version as people read it
     * @param checked       when it was found, in milliseconds
     */
    public record Update(String versionId, String versionNumber, long checked) {
    }

    /**
     * @return how new versions are installed, {@value #MODE_START} if nothing was chosen
     */
    public String mode() {
        if (MODE_ASK.equals(updateMode) || MODE_BACKGROUND.equals(updateMode)) return updateMode;
        return MODE_START;
    }

    /**
     * @param found the newest version, {@code null} if the installed one is the newest
     * @return a copy with that update
     */
    public PackLink withUpdate(Update found) {
        return new PackLink(source, projectId, versionId, versionNumber, title, url, iconUrl, installed, files, blocked, found, updateMode);
    }

    /**
     * @param mode how new versions are installed
     * @return a copy with that mode
     */
    public PackLink withMode(String mode) {
        return new PackLink(source, projectId, versionId, versionNumber, title, url, iconUrl, installed, files, blocked, update, mode);
    }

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
        return directory.resolve(LocalInstances.DATA_FOLDER).resolve("pack.json");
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
        LocalInstances.dataFolder(directory);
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
        return new PackLink(source, projectId, versionId, versionNumber, title, url, iconUrl, installed, files, List.copyOf(remaining), update, updateMode);
    }
}

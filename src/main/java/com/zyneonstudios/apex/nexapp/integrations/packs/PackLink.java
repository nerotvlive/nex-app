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
import java.util.Map;

/**
 * The project an instance was installed from, kept in {@code .nex/pack.json} in its game directory. It names the
 * files the pack brought, so an update can replace them and keep what the user added.
 *
 * @param source        {@code modrinth}, {@code curseforge} or {@code nex}
 * @param projectId     the project
 * @param versionId     the installed version (Modrinth, NEX) or file (CurseForge)
 * @param versionNumber the installed version as people read it
 * @param title         the name of the project
 * @param url           the page of the project
 * @param iconUrl       the icon of the project, {@code null} without one
 * @param installed     when the version was installed, in milliseconds
 * @param files         the paths of the files the pack brought, relative to the game directory, with {@code /}
 * @param blocked       files the platform doesn't let apps download; the user has to download them
 * @param update        the newest version for the installed Minecraft version and loader found by the last check,
 *                      {@code null} before a check or if it is installed
 * @param updateMode    how new versions are installed: {@value #MODE_START} (before the next start, the default),
 *                      {@value #MODE_ASK} (ask before the start) or {@value #MODE_BACKGROUND} (right away in the
 *                      background); {@code null} for the default
 * @param projects      the project of each file the pack brought ({@code modrinth:<id>} or {@code curseforge:<id>}), by
 *                      path; {@code null} in links of older versions
 * @param removed       the projects (or, without a known project, the paths) of pack files the user deleted; an update
 *                      doesn't bring them back unless the instance setting {@code restoreRemovedPackFiles} is on
 * @param upgrade       the newest version for a newer Minecraft version found by the last check; it is only installed
 *                      when the user asks for it, {@code null} if there is none
 */
public record PackLink(String source, String projectId, String versionId, String versionNumber, String title, String url,
                       String iconUrl, long installed, List<String> files, List<Blocked> blocked, Update update,
                       String updateMode, Map<String, String> projects, List<String> removed, Update upgrade) {

    /**
     * A link without a found upgrade, see the canonical constructor.
     *
     * @param source        the platform
     * @param projectId     the project
     * @param versionId     the installed version
     * @param versionNumber the installed version as people read it
     * @param title         the name of the project
     * @param url           the page of the project
     * @param iconUrl       the icon of the project
     * @param installed     when the version was installed, in milliseconds
     * @param files         the files the pack brought
     * @param blocked       files the user has to download
     * @param update        the found update
     * @param updateMode    how new versions are installed
     * @param projects      the project of each file the pack brought
     * @param removed       the pack files the user deleted
     */
    public PackLink(String source, String projectId, String versionId, String versionNumber, String title, String url,
                    String iconUrl, long installed, List<String> files, List<Blocked> blocked, Update update,
                    String updateMode, Map<String, String> projects, List<String> removed) {
        this(source, projectId, versionId, versionNumber, title, url, iconUrl, installed, files, blocked, update, updateMode, projects, removed, null);
    }

    /** Updates are installed before the next start. */
    public static final String MODE_START = "start";

    /** The user is asked before the start and can skip the update. */
    public static final String MODE_ASK = "ask";

    /** Updates are installed in the background as soon as they are found. */
    public static final String MODE_BACKGROUND = "background";

    /**
     * A newer version of the pack.
     *
     * @param versionId        the version (Modrinth, NEX) or file (CurseForge)
     * @param versionNumber    the version as people read it
     * @param checked          when it was found, in milliseconds
     * @param minecraftVersion the Minecraft version of the found version, {@code null} if it is the installed one
     */
    public record Update(String versionId, String versionNumber, long checked, String minecraftVersion) {

        /**
         * A version for the installed Minecraft version.
         *
         * @param versionId     the version (Modrinth, NEX) or file (CurseForge)
         * @param versionNumber the version as people read it
         * @param checked       when it was found, in milliseconds
         */
        public Update(String versionId, String versionNumber, long checked) {
            this(versionId, versionNumber, checked, null);
        }
    }

    /**
     * @return how new versions are installed, {@value #MODE_START} if nothing was chosen
     */
    public String mode() {
        if (MODE_ASK.equals(updateMode) || MODE_BACKGROUND.equals(updateMode)) return updateMode;
        return MODE_START;
    }

    /**
     * @param path a file the pack brought
     * @return its project, the path itself if the project isn't known
     */
    public String projectOf(String path) {
        String project = projects == null ? null : projects.get(path);
        return project == null ? path : project;
    }

    /**
     * @return the projects or paths of pack files the user deleted, empty if none
     */
    public List<String> removedFiles() {
        return removed == null ? List.of() : removed;
    }

    /**
     * @param found    the newest version for the installed Minecraft version, {@code null} if the installed one is
     *                 the newest
     * @param upgraded the newest version for a newer Minecraft version, {@code null} if there is none
     * @return a copy with that update and upgrade
     */
    public PackLink withUpdate(Update found, Update upgraded) {
        return new PackLink(source, projectId, versionId, versionNumber, title, url, iconUrl, installed, files, blocked, found, updateMode, projects, removed, upgraded);
    }

    /**
     * @param mode how new versions are installed
     * @return a copy with that mode
     */
    public PackLink withMode(String mode) {
        return new PackLink(source, projectId, versionId, versionNumber, title, url, iconUrl, installed, files, blocked, update, mode, projects, removed, upgrade);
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
        return new PackLink(source, projectId, versionId, versionNumber, title, url, iconUrl, installed, files, List.copyOf(remaining), update, updateMode, projects, removed, upgrade);
    }
}

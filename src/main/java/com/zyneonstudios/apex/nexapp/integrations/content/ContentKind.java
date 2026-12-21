package com.zyneonstudios.apex.nexapp.integrations.content;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * A kind of content that lives as files in a folder of the game directory.
 */
public enum ContentKind {

    /** Mods in {@code mods}, jar files. */
    MODS("mods", "mods", "mod", 6, true),

    /** Resource packs in {@code resourcepacks}, zip files or folders. */
    RESOURCEPACKS("resourcepacks", "resourcepacks", "resourcepack", 12, false),

    /** Shader packs in {@code shaderpacks}, zip files or folders. */
    SHADERS("shaders", "shaderpacks", "shader", 6552, false);

    /** The suffix of a file that is switched off. */
    public static final String DISABLED_SUFFIX = ".disabled";

    /** The name the frontend uses. */
    private final String id;

    /** The folder in the game directory. */
    private final String folder;

    /** The project type of Modrinth. */
    private final String modrinthType;

    /** The class id of CurseForge. */
    private final int curseforgeClass;

    /** {@code true} if the mod loader matters for the versions. */
    private final boolean loaderBound;

    /**
     * @param id              the name the frontend uses
     * @param folder          the folder in the game directory
     * @param modrinthType    the project type of Modrinth
     * @param curseforgeClass the class id of CurseForge
     * @param loaderBound     {@code true} if the mod loader matters for the versions
     */
    ContentKind(String id, String folder, String modrinthType, int curseforgeClass, boolean loaderBound) {
        this.id = id;
        this.folder = folder;
        this.modrinthType = modrinthType;
        this.curseforgeClass = curseforgeClass;
        this.loaderBound = loaderBound;
    }

    /**
     * @param id the name the frontend uses
     * @return the kind, {@code null} if there is none with that name
     */
    public static ContentKind of(String id) {
        if (id == null) return null;
        String value = id.toLowerCase(Locale.ROOT);
        for (ContentKind kind : values()) {
            if (kind.id.equals(value)) {
                return kind;
            }
        }
        return null;
    }

    /**
     * @return the name the frontend uses
     */
    public String id() {
        return id;
    }

    /**
     * @return the folder in the game directory
     */
    public String folder() {
        return folder;
    }

    /**
     * @return the project type of Modrinth
     */
    public String modrinthType() {
        return modrinthType;
    }

    /**
     * @return the class id of CurseForge
     */
    public int curseforgeClass() {
        return curseforgeClass;
    }

    /**
     * @return {@code true} if versions have to fit the mod loader of the instance
     */
    public boolean loaderBound() {
        return loaderBound;
    }

    /**
     * @param file a file or folder in the folder of this kind
     * @return {@code true} if it is content of this kind, switched on or off
     */
    public boolean accepts(Path file) {
        String name = baseName(file.getFileName().toString()).toLowerCase(Locale.ROOT);
        if (name.startsWith(".")) return false;
        if (this == MODS) {
            return name.endsWith(".jar") && Files.isRegularFile(file);
        }
        if (Files.isDirectory(file)) {
            return !file.getFileName().toString().endsWith(DISABLED_SUFFIX);
        }
        return name.endsWith(".zip") && Files.isRegularFile(file);
    }

    /**
     * @param fileName a file name, switched on or off
     * @return the name without {@link #DISABLED_SUFFIX}
     */
    public static String baseName(String fileName) {
        if (fileName.endsWith(DISABLED_SUFFIX)) {
            return fileName.substring(0, fileName.length() - DISABLED_SUFFIX.length());
        }
        return fileName;
    }
}

package com.zyneonstudios.apex.nexapp.minecraft;

import java.nio.file.Path;
import java.util.Objects;

/**
 * The layout of the shared Minecraft directory. It uses the same structure as the official launcher, so versions,
 * libraries and assets are shared between all games.
 *
 * @param root the shared directory
 */
public record MinecraftPaths(Path root) {

    /**
     * @param root the shared directory, made absolute
     */
    public MinecraftPaths {
        root = Objects.requireNonNull(root, "root").toAbsolutePath().normalize();
    }

    /**
     * @return the directory of all version files and client jars
     */
    public Path versions() {
        return root.resolve("versions");
    }

    /**
     * @return the Maven style library directory
     */
    public Path libraries() {
        return root.resolve("libraries");
    }

    /**
     * @return the asset directory with indexes and objects
     */
    public Path assets() {
        return root.resolve("assets");
    }

    /**
     * @return the directory the Java runtimes are installed to
     */
    public Path runtimes() {
        return root.resolve("runtimes");
    }

    /**
     * @param id the version id
     * @return the directory of the version
     */
    public Path versionDirectory(String id) {
        return versions().resolve(id);
    }

    /**
     * @param id the version id
     * @return the version file
     */
    public Path versionJson(String id) {
        return versionDirectory(id).resolve(id + ".json");
    }

    /**
     * @param id the version id
     * @return the client jar of the version
     */
    public Path versionJar(String id) {
        return versionDirectory(id).resolve(id + ".jar");
    }

    /**
     * @param id the version id
     * @return the directory the native libraries are extracted to
     */
    public Path nativesDirectory(String id) {
        return versionDirectory(id).resolve("natives");
    }

    /**
     * @param artifact a Maven artifact
     * @return where the artifact is stored in the library directory
     */
    public Path library(MavenArtifact artifact) {
        return libraries().resolve(artifact.path());
    }
}

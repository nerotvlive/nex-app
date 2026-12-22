package com.zyneonstudios.apex.nexapp.minecraft;

import tools.jackson.databind.JsonNode;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * A file of a library entry in a version file: the jar for the class path or an archive with native libraries.
 *
 * @param path      the local file
 * @param relative  the path inside the library directory, with forward slashes
 * @param url       where it is downloaded from, {@code null} if it is created by an installer
 * @param sha1      the expected checksum or {@code null}
 * @param size      the expected size or a negative value
 * @param natives   {@code true} if the file contains native libraries that are extracted before the launch
 * @param flatten   {@code true} if only the native libraries are extracted, without their directories (LWJGL 3)
 * @param exclude   path prefixes that are not extracted
 */
record Library(Path path, String relative, String url, String sha1, long size, boolean natives, boolean flatten, List<String> exclude) {

    private static final String MOJANG_LIBRARIES = "https://libraries.minecraft.net/";

    /**
     * @return the download of this file, {@code null} if there is no URL
     */
    Downloader.Download download() {
        return url == null ? null : new Downloader.Download(url, path, sha1, size);
    }

    /**
     * Collects the files of a library entry for this system.
     *
     * @param paths the shared Minecraft directory
     * @param entry the library entry, its rules must already be checked
     * @return the class path jar first, then the natives, both only if they apply
     */
    static List<Library> of(MinecraftPaths paths, JsonNode entry) {
        List<Library> files = new ArrayList<>(2);
        String name = Nodes.text(entry, "name");
        if (name == null) return files;
        MavenArtifact artifact;
        try {
            artifact = MavenArtifact.parse(name);
        } catch (IllegalArgumentException e) {
            return files;
        }
        JsonNode downloads = entry.path("downloads");
        JsonNode artifactDownload = downloads.get("artifact");
        boolean lwjglNatives = artifact.classifier() != null && artifact.classifier().startsWith("natives-");
        if (artifactDownload != null && artifactDownload.isObject()) {
            files.add(fromDownload(paths, artifactDownload, artifact, false));
        } else if (!entry.has("natives")) {
            files.add(fromMaven(paths, entry, artifact, false));
        }
        if (lwjglNatives && !files.isEmpty()) {
            String wanted = "natives-" + Platform.nativesOsName() + Platform.nativesArchSuffix();
            if (artifact.classifier().equals(wanted)) {
                Library jar = files.getFirst();
                files.add(new Library(jar.path, jar.relative, jar.url, jar.sha1, jar.size, true, true, exclusions(entry)));
            }
        }
        JsonNode natives = entry.get("natives");
        if (natives != null && natives.isObject()) {
            String classifier = Nodes.text(natives, Platform.osName());
            if (classifier != null) {
                classifier = classifier.replace("${arch}", Platform.bitness());
                JsonNode classified = downloads.path("classifiers").get(classifier);
                MavenArtifact nativeArtifact = artifact.withClassifier(classifier);
                Library file = classified != null && classified.isObject() ? fromDownload(paths, classified, nativeArtifact, true) : fromMaven(paths, entry, nativeArtifact, true);
                files.add(new Library(file.path, file.relative, file.url, file.sha1, file.size, true, false, exclusions(entry)));
            }
        }
        return files;
    }

    /**
     * @param paths    the shared Minecraft directory
     * @param download the download entry of the version file
     * @param artifact the Maven coordinates
     * @param natives  {@code true} for a native library
     * @return the library
     */
    private static Library fromDownload(MinecraftPaths paths, JsonNode download, MavenArtifact artifact, boolean natives) {
        String relative = Nodes.text(download, "path");
        if (relative == null) relative = artifact.path();
        return new Library(paths.libraries().resolve(relative), relative, Nodes.text(download, "url"), Nodes.text(download, "sha1"), Nodes.number(download, "size", -1), natives, false, List.of());
    }

    /**
     * @param paths    the shared Minecraft directory
     * @param entry    the library entry with a Maven repository
     * @param artifact the Maven coordinates
     * @param natives  {@code true} for a native library
     * @return the library
     */
    private static Library fromMaven(MinecraftPaths paths, JsonNode entry, MavenArtifact artifact, boolean natives) {
        String base = Nodes.text(entry, "url");
        if (base == null) base = MOJANG_LIBRARIES;
        base = base.replace("http://files.minecraftforge.net/maven/", "https://maven.minecraftforge.net/")
                .replace("https://files.minecraftforge.net/maven/", "https://maven.minecraftforge.net/");
        if (!base.endsWith("/")) base += "/";
        String relative = artifact.path();
        return new Library(paths.libraries().resolve(relative), relative, base + relative, natives ? null : Nodes.text(entry, "sha1"), natives ? -1 : Nodes.number(entry, "size", -1), natives, false, List.of());
    }

    /**
     * @param entry the library entry
     * @return the paths not to extract from a native library
     */
    private static List<String> exclusions(JsonNode entry) {
        List<String> exclude = new ArrayList<>();
        exclude.add("META-INF/");
        for (JsonNode value : Nodes.array(entry.path("extract"), "exclude")) {
            if (value.isString()) exclude.add(value.stringValue());
        }
        return List.copyOf(exclude);
    }
}

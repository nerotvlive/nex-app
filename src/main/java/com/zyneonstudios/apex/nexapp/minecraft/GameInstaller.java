package com.zyneonstudios.apex.nexapp.minecraft;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Installs a version with everything it needs: the version files of its chain, the client jar, libraries, assets,
 * the logging configuration and the Java runtime.
 */
final class GameInstaller {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Minecraft");
    /** Where the asset objects are downloaded from. */
    private static final String RESOURCES = "https://resources.download.minecraft.net/";

    /** The shared Minecraft directory. */
    private final MinecraftPaths paths;
    /** Java runtimes shared by the installer and launcher. */
    final JavaRuntimes runtimes;
    /** The version manifest, {@code null} until it is loaded. */
    private VersionManifest manifest;

    /**
     * @param paths the shared Minecraft directory
     * @param runtimes the runtime resolver used for installs and launches
     */
    GameInstaller(MinecraftPaths paths, JavaRuntimes runtimes) {
        this.paths = paths;
        this.runtimes = runtimes;
    }

    /**
     * @return the shared Minecraft directory
     */
    MinecraftPaths paths() {
        return paths;
    }

    /**
     * @param refresh {@code true} to download the manifest again
     * @return the version manifest, loaded once per installer unless refreshed
     * @throws IOException if it can't be loaded
     */
    synchronized VersionManifest manifest(boolean refresh) throws IOException {
        if (manifest == null || refresh) manifest = VersionManifest.load(paths);
        return manifest;
    }

    /**
     * Installs a version and every version it inherits from. Missing vanilla version files are downloaded from Mojang.
     *
     * @param id       the version id
     * @param listener receives the progress
     * @return the installed version
     * @throws IOException if something can't be downloaded
     */
    ResolvedVersion install(String id, InstallListener listener) throws IOException {
        listener.onStep("Preparing " + id);
        String current = id;
        while (current != null) {
            JsonNode node = versionFile(current);
            current = Nodes.text(node, "inheritsFrom");
        }
        ResolvedVersion version = ResolvedVersion.load(paths, id);
        installClient(version, listener);
        installLibraries(version, listener);
        installAssets(version, listener);
        installLogging(version);
        runtimes.ensure(version.javaMajor(), version.needsX64Java(), listener);
        LOGGER.info("Installed Minecraft version " + id);
        return version;
    }

    /**
     * @param id a version id
     * @return its version file, downloaded if it is missing or changed
     * @throws IOException if it can't be loaded
     */
    private JsonNode versionFile(String id) throws IOException {
        Path file = paths.versionJson(id);
        GameVersion known = null;
        if (Files.isRegularFile(file)) {
            try {
                known = manifest(false).find(id).orElse(null);
            } catch (IOException e) {
                return Nodes.read(file);
            }
            if (known == null || Downloader.isValid(file, known.sha1(), -1)) return Nodes.read(file);
        }
        if (known == null) known = manifest(false).find(id).orElse(null);
        if (known == null) known = manifest(true).find(id).orElse(null);
        if (known == null || known.url() == null) throw new GameInstallException("Unknown Minecraft version " + id);
        Downloader.download(new Downloader.Download(known.url(), file, known.sha1(), -1), false);
        return Nodes.read(file);
    }

    /**
     * @param version the version
     * @param listener gets the progress
     * @throws IOException if the client jar can't be downloaded
     */
    private void installClient(ResolvedVersion version, InstallListener listener) throws IOException {
        String jarId = version.jarId();
        JsonNode node = version.node(jarId);
        if (node == null) node = Nodes.read(paths.versionJson(jarId));
        JsonNode client = node.path("downloads").get("client");
        Path jar = paths.versionJar(jarId);
        if (client == null || !client.isObject()) {
            if (!Files.isRegularFile(jar)) throw new GameInstallException("Version " + jarId + " has no client download");
            return;
        }
        listener.onStep("Downloading Minecraft " + jarId);
        Downloader.download(new Downloader.Download(Nodes.text(client, "url"), jar, Nodes.text(client, "sha1"), Nodes.number(client, "size", -1)), false);
    }

    /**
     * @param version  the version
     * @param listener gets the progress
     * @throws IOException if a library can't be downloaded
     */
    private void installLibraries(ResolvedVersion version, InstallListener listener) throws IOException {
        listener.onStep("Downloading libraries");
        List<Downloader.Download> downloads = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (Library library : version.libraries(paths)) {
            Downloader.Download download = library.download();
            if (download != null) downloads.add(download);
            else if (!Files.isRegularFile(library.path())) missing.add(library.relative());
        }
        Downloader.downloadAll(downloads, listener, false);
        if (!missing.isEmpty()) throw new GameInstallException("Libraries without download are missing: " + String.join(", ", missing));
    }

    /**
     * @param version  the version
     * @param listener gets the progress
     * @throws IOException if an asset can't be downloaded
     */
    private void installAssets(ResolvedVersion version, InstallListener listener) throws IOException {
        JsonNode reference = version.assetIndex();
        String url = Nodes.text(reference, "url");
        if (url == null) return;
        String id = version.assetsId();
        Path indexFile = paths.assets().resolve("indexes").resolve(id + ".json");
        Downloader.download(new Downloader.Download(url, indexFile, Nodes.text(reference, "sha1"), Nodes.number(reference, "size", -1)), false);
        JsonNode index = Nodes.read(indexFile);
        listener.onStep("Downloading assets");
        List<Downloader.Download> downloads = new ArrayList<>();
        JsonNode objects = index.path("objects");
        for (Map.Entry<String, JsonNode> object : objects.properties()) {
            String hash = Nodes.text(object.getValue(), "hash");
            if (hash == null || hash.length() < 2) continue;
            String prefix = hash.substring(0, 2);
            downloads.add(new Downloader.Download(RESOURCES + prefix + "/" + hash, objectFile(hash), hash, Nodes.number(object.getValue(), "size", -1)));
        }
        Downloader.downloadAll(downloads, listener, true);
        if (Nodes.flag(index, "virtual")) {
            Path virtual = paths.assets().resolve("virtual").resolve(id);
            copyAssets(objects, virtual);
        }
    }

    /**
     * @param hash the SHA-1 checksum of an asset
     * @return where the asset object is stored
     */
    Path objectFile(String hash) {
        return paths.assets().resolve("objects").resolve(hash.substring(0, 2)).resolve(hash);
    }

    /**
     * Copies asset objects to their real names, which versions before 1.7 load assets from.
     *
     * @param objects the objects of the asset index
     * @param target  the directory to copy to
     * @throws IOException if a file can't be copied
     */
    void copyAssets(JsonNode objects, Path target) throws IOException {
        Path root = target.toAbsolutePath().normalize();
        for (Map.Entry<String, JsonNode> object : objects.properties()) {
            String hash = Nodes.text(object.getValue(), "hash");
            if (hash == null || hash.length() < 2) continue;
            Path file = root.resolve(object.getKey()).normalize();
            if (!file.startsWith(root)) continue;
            Path source = objectFile(hash);
            if (!Files.isRegularFile(source)) continue;
            if (Files.isRegularFile(file) && Files.size(file) == Files.size(source)) continue;
            Files.createDirectories(file.getParent());
            Files.copy(source, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * @param version the version
     * @throws IOException if the logging configuration can't be downloaded
     */
    private void installLogging(ResolvedVersion version) throws IOException {
        Path file = loggingFile(version);
        if (file == null) return;
        JsonNode download = version.logging().path("file");
        Downloader.download(new Downloader.Download(Nodes.text(download, "url"), file, Nodes.text(download, "sha1"), Nodes.number(download, "size", -1)), false);
    }

    /**
     * @param version a version
     * @return the log4j configuration of the version or {@code null} if it has none
     */
    Path loggingFile(ResolvedVersion version) {
        JsonNode logging = version.logging();
        if (logging == null) return null;
        JsonNode download = logging.path("file");
        String id = Nodes.text(download, "id");
        if (id == null || Nodes.text(download, "url") == null || id.contains("/") || id.contains("\\")) return null;
        return paths.assets().resolve("log_configs").resolve(id);
    }
}

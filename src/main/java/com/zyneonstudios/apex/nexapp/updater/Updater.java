package com.zyneonstudios.apex.nexapp.updater;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.downloads.DownloadManager;
import com.zyneonstudios.apex.nexapp.downloads.ResumableDownload;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Http;
import com.zyneonstudios.apex.nexapp.utils.Json;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Checks for and installs NEX App updates.
 * <p>
 * The updater works for every kind of installation. Where an update can't be installed automatically, it opens the
 * download in the browser instead, and where there is nothing to update (a development build or a missing download
 * for this platform), it simply reports that no update is available. None of its methods throw.
 * <p>
 * The update metadata is loaded in the background and cached for {@link #CACHE_TIME} milliseconds, so asking for
 * the update state never blocks the caller on the network.
 */
public final class Updater {

    private static final Logger LOGGER = Logger.get("Updater");
    private static final Path LINUX_PACKAGE_DIRECTORY = Path.of("/opt/nex-app");
    private static final Path DPKG_FILE_LIST = Path.of("/var/lib/dpkg/info/nex-app.list");

    /** Location of the update metadata, fixed so a launch argument cannot point the updater elsewhere. */
    private static final String METADATA_URL = "https://zyneonapex.github.io/nex-repository/data/application/updater.json";
    /** How long fetched metadata is reused, in milliseconds. */
    public static final long CACHE_TIME = 5 * 60 * 1000;
    /** The channel used when the configured one doesn't exist. */
    public static final String DEFAULT_CHANNEL = "stable";

    /** How the running NEX App was installed. */
    public enum Installation {
        /** A native installation created by jpackage (installer, app bundle, AppImage, ...). */
        NATIVE,
        /** A plain executable jar. */
        JAR,
        /** Started from an IDE or the Gradle build, there is nothing to update. */
        DEVELOPMENT
    }

    private final String configuredChannel;
    private final String currentBuild;
    private final Installation installation;
    private final Path executable;
    private final Object lock = new Object();

    private volatile ObjectNode metadata;
    private volatile String channel;
    private volatile String latestBuild;
    /** Prevents duplicate installer downloads from different windows. */
    private final AtomicBoolean installing = new AtomicBoolean();
    private volatile String downloadUrl;
    private volatile CompletableFuture<Void> refresh;
    private long lastFetch;

    /**
     * Creates an updater for the running installation.
     *
     * @param channel      the update channel from the settings
     * @param currentBuild the build number of the running version
     */
    public Updater(String channel, String currentBuild) {
        this.configuredChannel = channel == null || channel.isBlank() ? DEFAULT_CHANNEL : channel;
        this.channel = this.configuredChannel;
        this.currentBuild = currentBuild;
        this.latestBuild = currentBuild;
        Path nativeExecutable = nativeExecutable();
        Path jar = runningJar();
        if (nativeExecutable != null) {
            this.installation = Installation.NATIVE;
            this.executable = nativeExecutable;
        } else if (jar != null) {
            this.installation = Installation.JAR;
            this.executable = jar;
        } else {
            this.installation = Installation.DEVELOPMENT;
            this.executable = null;
        }
    }

    private static Path nativeExecutable() {
        String appImage = System.getenv("APPIMAGE");
        if (appImage != null && !appImage.isBlank()) return Path.of(appImage);
        String appPath = System.getProperty("jpackage.app-path");
        return appPath == null || appPath.isBlank() ? null : Path.of(appPath);
    }

    private static Path runningJar() {
        try {
            Path location = Path.of(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return Files.isRegularFile(location) && location.toString().toLowerCase(Locale.ROOT).endsWith(".jar") ? location : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Loads the update metadata in the background, unless it was loaded within the last {@link #CACHE_TIME}
     * milliseconds. Concurrent calls share the same request.
     *
     * @return a future that completes when the metadata is up to date, it never completes exceptionally
     */
    public CompletableFuture<Void> refresh() {
        synchronized (lock) {
            if (refresh != null && !refresh.isDone()) return refresh;
            if (metadata != null && System.currentTimeMillis() - lastFetch < CACHE_TIME) return CompletableFuture.completedFuture(null);
            refresh = CompletableFuture.runAsync(this::fetch, runnable -> Thread.ofPlatform().daemon().name("nex-updater").start(runnable));
            return refresh;
        }
    }

    private void fetch() {
        ObjectNode fetched = Http.getJson(METADATA_URL);
        synchronized (lock) {
            lastFetch = System.currentTimeMillis();
            if (fetched == null) return;
            metadata = fetched;
            channel = fetched.has(configuredChannel) ? configuredChannel : DEFAULT_CHANNEL;
            String latest = fetched.path(channel).path("latest").asString(null);
            latestBuild = isNewer(latest, currentBuild) ? latest : currentBuild;
            downloadUrl = findDownload(fetched, latestBuild);
        }
    }

    private String findDownload(ObjectNode metadata, String build) {
        JsonNode version = findVersion(metadata, build);
        if (version == null) return null;
        for (String key : downloadKeys()) {
            JsonNode url = version.get(key);
            if (url != null && url.isString() && !url.asString().isBlank()) return url.asString();
        }
        return null;
    }

    private static JsonNode findVersion(ObjectNode metadata, String build) {
        JsonNode versions = metadata.get("versions");
        if (versions == null || build == null) return null;
        if (versions.isObject()) return versions.get(build);
        if (versions.isArray()) {
            for (JsonNode entry : versions) {
                if (build.equals(entry.path("version").asString(null))) return entry;
            }
        }
        return null;
    }

    /**
     * Lists the keys of the version entry that may hold a download for this installation, best match first.
     * Native installations prefer their own architecture and fall back to amd64, which runs emulated on arm64
     * Windows and macOS.
     *
     * @return the download keys
     */
    public List<String> downloadKeys() {
        if (installation == Installation.DEVELOPMENT) return List.of();
        if (installation == Installation.JAR) return List.of("jar");
        String arch = architecture();
        List<String> types = switch (OperatingSystem.current()) {
            case WINDOWS -> List.of("exe", "msi");
            case MACOS -> List.of("dmg");
            case LINUX -> List.of(linuxPackageType());
            case OTHER -> List.of();
        };
        List<String> keys = new ArrayList<>();
        for (String type : types) {
            keys.add(type + "-" + arch);
            if (!arch.equals("amd64") && !OperatingSystem.isLinux()) keys.add(type + "-amd64");
        }
        return keys;
    }

    private String linuxPackageType() {
        if (System.getenv("APPIMAGE") != null) return "appimage";
        if (System.getenv("FLATPAK_ID") != null) return "flatpak";
        if (executable != null && executable.startsWith(LINUX_PACKAGE_DIRECTORY)) return Files.exists(DPKG_FILE_LIST) ? "deb" : "rpm";
        return "tar";
    }

    private static String architecture() {
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        if (arch.contains("aarch64") || arch.contains("arm64")) return "arm64";
        if (arch.contains("64")) return "amd64";
        return arch;
    }

    private static boolean isNewer(String candidate, String current) {
        try {
            return candidate != null && Long.parseLong(candidate) > Long.parseLong(current);
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * @return {@code true} if a newer build with a download for this installation is known
     */
    public boolean updateAvailable() {
        return downloadUrl != null && isNewer(latestBuild, currentBuild);
    }

    /**
     * Installs the latest update. Windows installers are downloaded and started silently, after which NEX App
     * quits. The installer installs into the folder of the current installation and starts NEX App again when it is
     * done. On every other installation the download is opened in the browser. Does nothing if no update is
     * available. Blocks while downloading, so call it from a background thread.
     */
    public void update() {
        String url;
        String build;
        synchronized (lock) {
            if (!updateAvailable()) return;
            url = downloadUrl;
            build = latestBuild;
        }
        if (installation == Installation.NATIVE && OperatingSystem.isWindows()) {
            if (!installing.compareAndSet(false, true)) return;
            install(DownloadManager.INSTANCE.enqueue("update", build), url);
            return;
        }
        OperatingSystem.openAsync(url);
    }

    /** Resumes only a newer native Windows build, resolving the installer from official metadata again. */
    public boolean restore(DownloadManager.Job job) {
        String build = job.saved().version();
        if (installation != Installation.NATIVE || !OperatingSystem.isWindows() || !build.matches("[0-9]+")
                || !isNewer(build, currentBuild) || !installing.compareAndSet(false, true)) {
            return false;
        }
        Thread.ofVirtual().name("nex-update").start(() -> install(job, null));
        return true;
    }

    /** Reads the release workflow's checksum for this installer. Older releases may omit the manifest. */
    private static String installerChecksum(URI installer, DownloadManager.Job job) throws IOException {
        if (!"https".equalsIgnoreCase(installer.getScheme()) || !"github.com".equalsIgnoreCase(installer.getHost())
                || !installer.getPath().contains("/releases/download/")) {
            return null;
        }
        String name = installer.getPath().substring(installer.getPath().lastIndexOf('/') + 1);
        String manifest;
        try {
            manifest = ResumableDownload.text(installer.resolve("SHA256SUMS.txt").toString(), job);
        } catch (ResumableDownload.ResponseError e) {
            if (e.status() == 404) return null;
            throw e;
        }
        for (String line : manifest.lines().toList()) {
            if (line.length() == 66 + name.length() && line.substring(64).equals("  " + name)
                    && line.substring(0, 64).matches("[a-fA-F0-9]{64}")) {
                return line.substring(0, 64);
            }
        }
        throw new IOException("Missing installer checksum in release manifest");
    }

    /** Finishes the requested update through the standard passive installer after a complete transfer. */
    private void install(DownloadManager.Job job, String initialUrl) {
        String build = job.saved().version();
        try {
            Path installer = job.execute(() -> {
                String url = initialUrl;
                if (url == null) {
                    JsonNode index = Json.mapper().readTree(ResumableDownload.text(METADATA_URL, job));
                    if (index instanceof ObjectNode object) url = findDownload(object, build);
                    if (url == null) throw new IOException("No installer available for build " + build);
                }
                if (!build.matches("[A-Za-z0-9._-]{1,64}")) throw new IOException("Invalid build " + build);
                URI source = URI.create(url);
                String checksum = installerChecksum(source, job);
                if (initialUrl == null && checksum == null) job.discardPartial();
                String extension = source.getPath().toLowerCase(Locale.ROOT).endsWith(".msi") ? ".msi" : ".exe";
                Path target = Main.getAppDirectory().resolve("temp").resolve("update-" + build + extension);
                return ResumableDownload.download(url, target, checksum, -1, job);
            });
            ProcessBuilder process = installer.toString().endsWith(".msi")
                    ? new ProcessBuilder("msiexec.exe", "/i", installer.toString(), "/passive", "/norestart")
                    : new ProcessBuilder(installer.toString(), "/passive", "/norestart");
            process.start();
            Main.stop(0);
        } catch (DownloadManager.Cancelled e) {
            LOGGER.info("Update download cancelled");
        } catch (Exception e) {
            LOGGER.warn("Failed to install the update: " + e.getMessage());
            if (initialUrl != null) OperatingSystem.openAsync(initialUrl);
        } finally {
            installing.set(false);
        }
    }

    /**
     * @return how the running NEX App was installed
     */
    public Installation getInstallation() {
        return installation;
    }

    /**
     * @return the executable or jar of the running installation, {@code null} for development builds
     */
    public Path getExecutablePath() {
        return executable;
    }

    /**
     * @return the update channel in use, falls back to {@link #DEFAULT_CHANNEL} if the configured one doesn't exist
     */
    public String getUpdateChannel() {
        return channel;
    }

    /**
     * @return the build number of the running version
     */
    public String getCurrentBuild() {
        return currentBuild;
    }

    /**
     * @return the newest known build number, the current one until the metadata was loaded
     */
    public String getLatestBuild() {
        return latestBuild;
    }

    /**
     * @return the download of the latest build for this installation or {@code null} if there is none
     */
    public String getLatestDownloadUrl() {
        return downloadUrl;
    }

    /**
     * @return the last loaded update metadata or {@code null} if it wasn't loaded (yet)
     */
    public ObjectNode getMetaData() {
        return metadata;
    }
}

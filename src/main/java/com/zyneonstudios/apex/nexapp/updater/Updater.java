package com.zyneonstudios.apex.nexapp.updater;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Http;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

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

    /** Location of the update metadata. */
    public static final String METADATA_URL = Main.getUpdateMetaUrl();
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
     * Installs the latest update. On Windows the installer is downloaded and NEX App quits. A small script then
     * waits until NEX App has ended, so no file is locked anymore, installs the update silently into the current
     * install folder and starts NEX App again. On every other installation the download is opened in the browser. Does nothing if no update is
     * available. Blocks while downloading, so call it from a background thread.
     */
    public void update() {
        String url = downloadUrl;
        if (!updateAvailable() || url == null) return;
        if (installation == Installation.NATIVE && OperatingSystem.isWindows()) {
            try {
                String extension = url.toLowerCase(Locale.ROOT).contains(".msi") ? ".msi" : ".exe";
                Path installer = Http.download(url, Main.getAppDirectory().resolve("temp").resolve("update-" + latestBuild + extension));
                startWindowsUpdate(installer, extension.equals(".msi"));
                Main.stop(0);
            } catch (Exception e) {
                LOGGER.warn("Failed to install the update, opening the download instead: " + e.getMessage());
                OperatingSystem.openAsync(url);
            }
            return;
        }
        OperatingSystem.openAsync(url);
    }

    private void startWindowsUpdate(Path installer, boolean msi) throws IOException {
        Path script = installer.resolveSibling("update-" + latestBuild + ".cmd");
        Path log = installer.resolveSibling("update-" + latestBuild + ".log");
        String pid = Long.toString(ProcessHandle.current().pid());
        String install = (msi ? "msiexec.exe /i " : "") + quote(installer)
                + " /passive /norestart INSTALLDIR=" + quote(executable.getParent()) + " /l*v " + quote(log);
        List<String> lines = List.of(
                "@echo off",
                "chcp 65001 > nul",
                "set tries=0",
                ":wait",
                "tasklist /fi \"PID eq " + pid + "\" /nh | find \"" + pid + "\" > nul",
                "if not errorlevel 1 if %tries% lss 120 (set /a tries+=1 & ping -n 2 127.0.0.1 > nul & goto wait)",
                install,
                "start \"\" " + quote(executable),
                "del " + quote(installer),
                "(goto) 2> nul & del \"%~f0\""
        );
        Files.writeString(script, String.join("\r\n", lines) + "\r\n", StandardCharsets.UTF_8);
        new ProcessBuilder("cmd.exe", "/d", "/c", script.getFileName().toString())
                .directory(script.getParent().toFile())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
    }

    private static String quote(Path path) {
        return "\"" + path.toString().replace("%", "%%") + "\"";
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

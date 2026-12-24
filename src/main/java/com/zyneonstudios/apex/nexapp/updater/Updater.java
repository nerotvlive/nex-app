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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;

/**
 * Checks for, downloads and installs NEX App updates.
 * <p>
 * The update metadata is loaded in the background and cached for {@link #CACHE_TIME} milliseconds, so asking for the
 * update state never blocks the caller on the network. Outside the development mode it is checked again every
 * {@link #CHECK_INTERVAL} milliseconds and whenever a window of the app gets the focus ({@link #checkOnFocus()}, at
 * most once per {@link #CACHE_TIME}), so an update released while the app runs shows up too; listeners hear about
 * every change of the update state.
 * <p>
 * How an update is installed depends on the package the app comes from ({@link UpdatePackage}). Where NEX App can
 * install it itself, the update is downloaded into {@code <app>/updates/<build>} as soon as it is known, as a group of
 * the {@link DownloadManager} that steps back behind downloads the user starts. It is only installed when the user
 * asks for it with {@link #update()}. Where it can't (a Flatpak, or when installing fails), the download opens in the
 * browser. None of the methods throw.
 */
public final class Updater {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Updater");

    /** The folder deb and rpm packages install to. */
    private static final Path LINUX_PACKAGE_DIRECTORY = Path.of("/opt/nex-app");

    /** The file list dpkg keeps for an installed {@code .deb}, it tells a deb from an rpm installation. */
    private static final Path DPKG_FILE_LIST = Path.of("/var/lib/dpkg/info/nex-app.list");

    /** Location of the update metadata, fixed so a launch argument cannot point the updater elsewhere. */
    private static final String METADATA_URL = "https://zyneonapex.github.io/nex-repository/data/application/updater.json";

    /** The file next to a downloaded update with its name and checksum. */
    private static final String PREPARED_FILE = "download.json";

    /** The kind of download groups of updates in the {@link DownloadManager}. */
    public static final String DOWNLOAD_KIND = DownloadManager.BACKGROUND_KIND;

    /** How long fetched metadata is reused, in milliseconds. */
    public static final long CACHE_TIME = 5 * 60 * 1000;

    /** How often the metadata is checked again while the app runs, in milliseconds. */
    public static final long CHECK_INTERVAL = 15 * 60 * 1000;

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

    /** Where the latest update stands, the interface shows it. */
    public enum State {
        /** No update is available. */
        NONE,
        /** An update is available but not downloaded yet. */
        AVAILABLE,
        /** The update is being downloaded. */
        DOWNLOADING,
        /** The update is downloaded and installs right away. */
        READY,
        /** The update is being installed. */
        INSTALLING
    }

    /**
     * A downloaded update, ready to install.
     *
     * @param build    the build number
     * @param file     the downloaded package
     * @param checksum its SHA-256 checksum as hex
     * @param verified {@code true} if the checksum comes from the release, not only from the download itself
     */
    record Prepared(String build, Path file, String checksum, boolean verified) {
    }

    /** The configured update channel. */
    private final String configuredChannel;

    /** The build number of the running version. */
    private final String currentBuild;

    /** How the running NEX App was installed. */
    private final Installation installation;

    /** The launcher or jar of the running installation, {@code null} for development builds. */
    private final Path executable;

    /** The package the running NEX App comes from. */
    private final UpdatePackage updatePackage;

    /** The folder downloaded updates and the restart script are kept in. */
    private final Path updatesDirectory;

    /** Guards the metadata and the download state. */
    private final Object lock = new Object();

    /** Told whenever the update state changes. */
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    /** Builds whose background download the user cancelled in this session, they aren't downloaded again by themselves. */
    private final Set<String> declined = new HashSet<>();

    /** The last loaded metadata, {@code null} until loaded. */
    private volatile ObjectNode metadata;

    /** The channel in use. */
    private volatile String channel;

    /** The newest known build, the current one until the metadata was loaded. */
    private volatile String latestBuild;

    /** The download of {@link #latestBuild} for this installation, {@code null} if there is none. */
    private volatile String downloadUrl;

    /** The running metadata request, shared by concurrent callers. */
    private volatile CompletableFuture<Void> refresh;

    /** When the metadata was last loaded, in milliseconds. */
    private long lastFetch;

    /** The downloaded update, {@code null} if none is ready. */
    private Prepared prepared;

    /** The running download group of an update, {@code null} if none runs. */
    private DownloadManager.Job activeJob;

    /** The build {@link #activeJob} downloads. */
    private String activeBuild;

    /** {@code true} if the update is installed as soon as its download is done, because the user asked for it. */
    private boolean installWhenReady;

    /** {@code true} while an update is being installed. */
    private boolean installing;

    /** {@code true} once {@link #start()} ran. */
    private boolean started;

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
        this.updatePackage = UpdatePackage.detect(installation, OperatingSystem.current(), executable,
                System.getenv("APPIMAGE"), System.getenv("FLATPAK_ID"), LINUX_PACKAGE_DIRECTORY, Files.exists(DPKG_FILE_LIST));
        this.updatesDirectory = Main.getAppDirectory().resolve("updates");
    }

    /**
     * @return the launcher of a native installation: the AppImage file or the jpackage launcher, {@code null} otherwise
     */
    private static Path nativeExecutable() {
        String appImage = System.getenv("APPIMAGE");
        if (appImage != null && !appImage.isBlank()) return Path.of(appImage);
        String appPath = System.getProperty("jpackage.app-path");
        return appPath == null || appPath.isBlank() ? null : Path.of(appPath);
    }

    /**
     * @return the jar the app runs from, {@code null} if it doesn't run from a jar
     */
    private static Path runningJar() {
        try {
            Path location = Path.of(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return Files.isRegularFile(location) && location.toString().toLowerCase(Locale.ROOT).endsWith(".jar") ? location : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Loads the metadata, removes downloads of updates that are installed by now and, outside the development mode,
     * checks again every {@link #CHECK_INTERVAL} milliseconds. Only the first call has an effect.
     */
    public void start() {
        synchronized (lock) {
            if (started) return;
            started = true;
        }
        Thread.ofPlatform().daemon().name("nex-update-cleanup").start(this::removeOldDownloads);
        refresh();
        if (Main.isDev() || installation == Installation.DEVELOPMENT) return;
        Thread.ofPlatform().daemon().name("nex-update-checks").start(() -> {
            while (true) {
                try {
                    Thread.sleep(CHECK_INTERVAL);
                } catch (InterruptedException e) {
                    return;
                }
                refresh();
            }
        });
    }

    /**
     * Checks again because a window of the app got the focus, so an update shows up soon after the user comes back.
     * Like the regular checks this only happens after {@link #start()} and outside the development mode, and
     * {@link #refresh()} skips it while the metadata is younger than {@link #CACHE_TIME}.
     */
    public void checkOnFocus() {
        synchronized (lock) {
            if (!started) return;
        }
        if (Main.isDev() || installation == Installation.DEVELOPMENT) return;
        refresh();
    }

    /**
     * Adds a listener that is told whenever the update state changes: a new build, a download that starts or finishes,
     * an installation that starts or fails.
     *
     * @param listener the listener, called on a background thread
     */
    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    /**
     * Tells the listeners that the update state changed.
     */
    private void changed() {
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException e) {
                LOGGER.warn("An update listener failed: " + e.getMessage());
            }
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

    /**
     * Loads the metadata, tells the listeners if the latest build or its download changed and starts downloading a new
     * update in the background.
     */
    private void fetch() {
        ObjectNode fetched = Http.getJson(METADATA_URL);
        boolean changed;
        synchronized (lock) {
            lastFetch = System.currentTimeMillis();
            if (fetched == null) return;
            String previousBuild = latestBuild;
            String previousUrl = downloadUrl;
            metadata = fetched;
            channel = fetched.has(configuredChannel) ? configuredChannel : DEFAULT_CHANNEL;
            String latest = fetched.path(channel).path("latest").asString(null);
            latestBuild = isNewer(latest, currentBuild) ? latest : currentBuild;
            downloadUrl = findDownload(fetched, latestBuild);
            changed = !latestBuild.equals(previousBuild) || !Objects.equals(downloadUrl, previousUrl);
        }
        if (changed) changed();
        prefetch();
    }

    /**
     * Downloads the latest update in the background if this installation installs updates itself, outside the
     * development mode. An update downloaded in an earlier session is reused if its checksum still matches.
     */
    private void prefetch() {
        if (Main.isDev() || !updatePackage.automatic()) return;
        String build;
        String url;
        synchronized (lock) {
            if (!updateAvailable()) return;
            build = latestBuild;
            url = downloadUrl;
            if (prepared != null && prepared.build().equals(build)) return;
            if (activeJob != null && build.equals(activeBuild)) return;
        }
        Prepared earlier = readPrepared(build);
        synchronized (lock) {
            if (earlier != null) {
                prepared = earlier;
            } else if (declined.contains(build)) {
                return;
            }
        }
        if (earlier != null) {
            changed();
            return;
        }
        download(build, url, false);
    }

    /**
     * @return {@code true} if a newer build with a download for this installation is known
     */
    public boolean updateAvailable() {
        return downloadUrl != null && isNewer(latestBuild, currentBuild);
    }

    /**
     * @return where the latest update stands
     */
    public State getState() {
        synchronized (lock) {
            if (installing) return State.INSTALLING;
            if (!updateAvailable()) return State.NONE;
            if (prepared != null && prepared.build().equals(latestBuild)) return State.READY;
            if (activeJob != null && latestBuild.equals(activeBuild)) return State.DOWNLOADING;
            return State.AVAILABLE;
        }
    }

    /**
     * @return {@code true} if the user started the update while it was still downloading, it then installs as soon as
     * the download is done
     */
    public boolean isInstallQueued() {
        synchronized (lock) {
            return installWhenReady && activeJob != null;
        }
    }

    /**
     * Installs the latest update, on a click of the user. A downloaded update installs right away, otherwise it is
     * downloaded first (a running background download moves to the top of the queue) and installed when it is done.
     * Where NEX App can't install updates itself, or installing fails, the download opens in the browser. Does
     * nothing if no update is available. May block while installing, so call it from a background thread.
     */
    public void update() {
        String url;
        String build;
        boolean ready;
        synchronized (lock) {
            if (!updateAvailable() || installing) return;
            url = downloadUrl;
            build = latestBuild;
            ready = prepared != null && prepared.build().equals(build);
        }
        if (!updatePackage.automatic()) {
            OperatingSystem.openAsync(url);
            return;
        }
        if (ready) {
            install(url);
        } else {
            download(build, url, true);
        }
    }

    /**
     * Continues a download of an update the queue saved before the app quit. It only downloads, the user installs it.
     *
     * @param job the saved download group
     * @return {@code true} if the group continues, {@code false} if it isn't a newer build for this installation
     */
    public boolean restore(DownloadManager.Job job) {
        String build = job.saved().version();
        if (!updatePackage.automatic() || !build.matches("[0-9]+") || !isNewer(build, currentBuild)) return false;
        synchronized (lock) {
            if (activeJob != null) return false;
            activeJob = job;
            activeBuild = build;
            installWhenReady = false;
        }
        Thread.ofVirtual().name("nex-update").start(() -> transfer(job, build, null));
        changed();
        return true;
    }

    /**
     * Starts downloading an update, or joins the running download of the same build. A running download of another
     * build is cancelled.
     *
     * @param build   the build
     * @param url     its download
     * @param install {@code true} to install the update as soon as it is downloaded
     */
    private void download(String build, String url, boolean install) {
        DownloadManager.Job job;
        DownloadManager.Job replaced;
        synchronized (lock) {
            if (activeJob != null && build.equals(activeBuild)) {
                if (install) {
                    installWhenReady = true;
                    DownloadManager.INSTANCE.change(activeJob.saved().id(), DownloadManager.Action.PROMOTE, null);
                }
                return;
            }
            replaced = activeJob;
            job = DownloadManager.INSTANCE.enqueue(DOWNLOAD_KIND, build);
            activeJob = job;
            activeBuild = build;
            installWhenReady = install;
            if (install) DownloadManager.INSTANCE.change(job.saved().id(), DownloadManager.Action.PROMOTE, null);
        }
        if (replaced != null) DownloadManager.INSTANCE.change(replaced.saved().id(), DownloadManager.Action.CANCEL, null);
        Thread.ofVirtual().name("nex-update").start(() -> transfer(job, build, url));
        changed();
    }

    /**
     * Downloads an update inside its download group and keeps it as {@link #prepared}. Installs it afterwards if the
     * user asked for it meanwhile.
     *
     * @param job        the download group
     * @param build      the build
     * @param initialUrl the download, {@code null} to look it up in the metadata again (a restored group)
     */
    private void transfer(DownloadManager.Job job, String build, String initialUrl) {
        String fallbackUrl = initialUrl;
        try {
            Prepared result = job.execute(() -> fetchUpdate(job, build, initialUrl));
            boolean install;
            synchronized (lock) {
                if (activeJob == job) activeJob = null;
                prepared = result;
                install = installWhenReady && result.build().equals(latestBuild);
                installWhenReady = false;
                fallbackUrl = downloadUrl;
            }
            removeOtherDownloads(build);
            changed();
            if (install) install(fallbackUrl);
        } catch (DownloadManager.Cancelled e) {
            LOGGER.info("Update download cancelled");
            synchronized (lock) {
                declined.add(build);
                if (activeJob == job) {
                    activeJob = null;
                    installWhenReady = false;
                }
            }
            changed();
        } catch (Exception e) {
            LOGGER.warn("Failed to download the update: " + e.getMessage());
            boolean open;
            synchronized (lock) {
                open = activeJob == job && installWhenReady;
                if (activeJob == job) {
                    activeJob = null;
                    installWhenReady = false;
                }
            }
            if (open && fallbackUrl != null) OperatingSystem.openAsync(fallbackUrl);
            changed();
        }
    }

    /**
     * Downloads the package of a build into {@code <app>/updates/<build>} and writes its checksum next to it.
     *
     * @param job        the download group
     * @param build      the build
     * @param initialUrl the download, {@code null} to look it up in the metadata again
     * @return the downloaded update
     * @throws IOException if the download fails or doesn't match the checksum of the release
     */
    private Prepared fetchUpdate(DownloadManager.Job job, String build, String initialUrl) throws IOException {
        String url = initialUrl;
        if (url == null) {
            JsonNode index = Json.mapper().readTree(ResumableDownload.text(METADATA_URL, job));
            if (index instanceof ObjectNode object) url = findDownload(object, build);
            if (url == null) throw new IOException("No download available for build " + build);
        }
        if (!build.matches("[0-9]{1,32}")) throw new IOException("Invalid build " + build);
        URI source = URI.create(url);
        String checksum = releaseChecksum(source, job);
        if (initialUrl == null && checksum == null) job.discardPartial();
        Path target = updatesDirectory.resolve(build).resolve(fileName(source));
        ResumableDownload.download(url, target, checksum, -1, job);
        Prepared result = new Prepared(build, target, ResumableDownload.sha256(target), checksum != null);
        writePrepared(result);
        return result;
    }

    /**
     * Installs the downloaded update. On success NEX App quits, the new version starts by itself. If the user declined
     * the password prompt nothing happens; if installing fails, the download opens in the browser.
     *
     * @param fallbackUrl the download to open in the browser if installing fails
     */
    private void install(String fallbackUrl) {
        Prepared update;
        synchronized (lock) {
            if (installing || prepared == null) return;
            installing = true;
            update = prepared;
        }
        changed();
        UpdateInstaller.Outcome outcome = null;
        try {
            outcome = new UpdateInstaller(updatePackage, executable, updatesDirectory, Main.restartArguments())
                    .install(update.file(), update.checksum(), update.verified(), update.build());
            switch (outcome) {
                case QUIT -> LOGGER.info("Installing update " + update.build() + ", NEX App quits now");
                case DECLINED -> LOGGER.info("The update was not installed, the password prompt was dismissed");
                case HANDED_OVER -> LOGGER.info("The update was handed to the system for installation");
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to install the update: " + e.getMessage());
            if (fallbackUrl != null) OperatingSystem.openAsync(fallbackUrl);
        } finally {
            if (outcome != UpdateInstaller.Outcome.QUIT) {
                synchronized (lock) {
                    installing = false;
                }
                changed();
            }
        }
        if (outcome == UpdateInstaller.Outcome.QUIT) Main.stop(0);
    }

    /**
     * Reads the checksum of a release download from the {@code SHA256SUMS.txt} of its GitHub release. Older releases
     * may not have one.
     *
     * @param download the download
     * @param job      the download group
     * @return the checksum as hex, {@code null} if the download isn't a GitHub release asset or the release has no list
     * @throws IOException if the list can't be loaded or doesn't contain the download
     */
    private static String releaseChecksum(URI download, DownloadManager.Job job) throws IOException {
        if (!"https".equalsIgnoreCase(download.getScheme()) || !"github.com".equalsIgnoreCase(download.getHost())
                || !download.getPath().contains("/releases/download/")) {
            return null;
        }
        String name = download.getPath().substring(download.getPath().lastIndexOf('/') + 1);
        String manifest;
        try {
            manifest = ResumableDownload.text(download.resolve("SHA256SUMS.txt").toString(), job);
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
        throw new IOException("Missing checksum in the release manifest");
    }

    /**
     * @param download the download
     * @return the file name of the download, or a neutral name if it contains unexpected characters
     */
    static String fileName(URI download) {
        String path = download.getPath();
        String name = path == null ? "" : path.substring(path.lastIndexOf('/') + 1);
        return validFileName(name) ? name : "update.bin";
    }

    /**
     * @param name a file name
     * @return {@code true} if it only has letters, digits, dots, dashes and underscores and doesn't start with a dot
     */
    private static boolean validFileName(String name) {
        return name.matches("[A-Za-z0-9._-]{1,128}") && !name.startsWith(".");
    }

    /**
     * Writes the name and checksum of a downloaded update next to it.
     *
     * @param update the downloaded update
     * @throws IOException if the file can't be written
     */
    private void writePrepared(Prepared update) throws IOException {
        ObjectNode node = Json.mapper().createObjectNode();
        node.put("file", update.file().getFileName().toString());
        node.put("sha256", update.checksum());
        node.put("verified", update.verified());
        Files.writeString(update.file().resolveSibling(PREPARED_FILE), Json.mapper().writeValueAsString(node));
    }

    /**
     * Finds an update downloaded in an earlier session.
     *
     * @param build the build
     * @return the update, {@code null} if there is none or its file doesn't match its checksum any more
     */
    private Prepared readPrepared(String build) {
        Path directory = updatesDirectory.resolve(build);
        try {
            if (!Files.isRegularFile(directory.resolve(PREPARED_FILE))) return null;
            JsonNode node = Json.mapper().readTree(Files.readString(directory.resolve(PREPARED_FILE)));
            String name = node.path("file").asString("");
            String checksum = node.path("sha256").asString("");
            if (!validFileName(name) || !checksum.matches("[a-fA-F0-9]{64}")) return null;
            Path file = directory.resolve(name);
            if (!Files.isRegularFile(file) || !checksum.equalsIgnoreCase(ResumableDownload.sha256(file))) return null;
            return new Prepared(build, file, checksum, node.path("verified").asBoolean(false));
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Deletes the downloads of builds that aren't newer than the running one, they are installed or outdated, and the
     * restart script. Its log stays until the next restart.
     */
    private void removeOldDownloads() {
        if (!Files.isDirectory(updatesDirectory)) return;
        try (Stream<Path> entries = Files.list(updatesDirectory)) {
            for (Path entry : entries.toList()) {
                if (Files.isDirectory(entry) && isNewer(entry.getFileName().toString(), currentBuild)) continue;
                if (entry.getFileName().toString().equals(Relauncher.LOG_FILE)) continue;
                UpdateInstaller.deleteRecursively(entry);
            }
        } catch (IOException e) {
            LOGGER.warn("Could not clean up old updates: " + e.getMessage());
        }
    }

    /**
     * Deletes the downloads of other builds once a build is downloaded, only the newest one is kept.
     *
     * @param build the downloaded build
     */
    private void removeOtherDownloads(String build) {
        try (Stream<Path> entries = Files.list(updatesDirectory)) {
            for (Path entry : entries.toList()) {
                String name = entry.getFileName().toString();
                if (Files.isDirectory(entry) && name.matches("[0-9]+") && !name.equals(build)) {
                    UpdateInstaller.deleteRecursively(entry);
                }
            }
        } catch (IOException e) {
            LOGGER.warn("Could not remove older updates: " + e.getMessage());
        }
    }

    /**
     * @param metadata the update metadata
     * @param build    a build
     * @return the download of that build for this installation, {@code null} if there is none
     */
    private String findDownload(ObjectNode metadata, String build) {
        JsonNode version = findVersion(metadata, build);
        if (version == null) return null;
        for (String key : downloadKeys()) {
            JsonNode url = version.get(key);
            if (url != null && url.isString() && !url.asString().isBlank()) return url.asString();
        }
        return null;
    }

    /**
     * @param metadata the update metadata
     * @param build    a build
     * @return the entry of that build, {@code null} if there is none
     */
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
        return downloadKeys(updatePackage, architecture(), OperatingSystem.isLinux());
    }

    /**
     * @param updatePackage the package of the installation
     * @param arch          the architecture in the download keys, {@code amd64} or {@code arm64}
     * @param linux         {@code true} on Linux, where amd64 packages don't run on arm64
     * @return the download keys, best match first
     */
    static List<String> downloadKeys(UpdatePackage updatePackage, String arch, boolean linux) {
        if (updatePackage == UpdatePackage.NONE) return List.of();
        if (updatePackage == UpdatePackage.JAR) return List.of("jar");
        List<String> types = updatePackage == UpdatePackage.WINDOWS_INSTALLER ? List.of("exe", "msi") : List.of(updatePackage.type());
        List<String> keys = new ArrayList<>();
        for (String type : types) {
            keys.add(type + "-" + arch);
            if (!arch.equals("amd64") && !linux) keys.add(type + "-amd64");
        }
        return keys;
    }

    /**
     * @return the architecture in the download keys: {@code amd64} or {@code arm64}
     */
    private static String architecture() {
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        if (arch.contains("aarch64") || arch.contains("arm64")) return "arm64";
        if (arch.contains("64")) return "amd64";
        return arch;
    }

    /**
     * @param candidate a build number
     * @param current   another build number
     * @return {@code true} if {@code candidate} is a higher number than {@code current}
     */
    private static boolean isNewer(String candidate, String current) {
        try {
            return candidate != null && Long.parseLong(candidate) > Long.parseLong(current);
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * @return how the running NEX App was installed
     */
    public Installation getInstallation() {
        return installation;
    }

    /**
     * @return the package the running NEX App comes from, it decides how updates are installed
     */
    public UpdatePackage getUpdatePackage() {
        return updatePackage;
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

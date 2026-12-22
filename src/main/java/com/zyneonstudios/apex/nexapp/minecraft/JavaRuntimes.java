package com.zyneonstudios.apex.nexapp.minecraft;

import com.zyneonstudios.apex.nexapp.downloads.DownloadManager;
import com.zyneonstudios.apex.nexapp.downloads.ResumableDownload;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.io.BufferedReader;
import java.nio.file.DirectoryStream;

/**
 * Installs Azul Zulu Java runtimes into the shared Minecraft directory, one per Java major version and architecture
 * ({@code runtimes/zulu-<major>-<arch>}).
 * <p>
 * The build is looked up in the Azul metadata API for the operating system and architecture of this computer
 * ({@link Platform#javaOs()}, {@link Platform#javaArch(boolean)}), preferring a JRE over a JDK. The installation is split
 * into package lookup, a download through {@link Downloader} with a SHA-256 check, and publication of the extracted runtime.
 */
public final class JavaRuntimes {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Java");
    /** How deep the {@code java} executable is searched inside a runtime. */
    private static final int SEARCH_DEPTH = 6;
    /** The Azul metadata API. */
    private static final String AZUL_API = "https://api.azul.com/metadata/v1/zulu/packages/";

    /**
     * A Java build to download.
     *
     * @param name   the file name of the archive
     * @param url    the download URL
     * @param sha256 the required SHA-256 checksum
     * @param size   the size in bytes as the API reports it, only informational (it can be off by a few bytes), the
     *               SHA-256 checksum is what counts
     */
    record JavaPackage(String name, String url, String sha256, long size) {
    }

    /** Shared Minecraft layout. */
    private final MinecraftPaths paths;
    /** User-selected executable for each major version and architecture. */
    private final Function<Slot, String> customPath;

    /** Cached managed binaries, checked again before each use. Guarded by this manager. */
    private final Map<Slot, Path> executables = new HashMap<>();
    /** Executables of active games and loader processors. Guarded by this manager. */
    private final Map<Process, Path> processes = new HashMap<>();

    /** A runtime target. Older Minecraft versions can require x64 on ARM.
     * @param major Java feature version
     * @param x64 whether to use the emulated x64 build
     */
    public record Slot(int major, boolean x64) {
        /** {@return the architecture identifier used in settings and directory names} */
        public String arch() {
            return Platform.javaArchDirectory(x64);
        }

        /** {@return the settings key for this executable} */
        public String setting() {
            return "settings.java.paths." + major + "." + arch();
        }
    }

    /** Runtime targets available for manual management on this machine. */
    public static final List<Slot> SUPPORTED = Stream.of(8, 11, 17, 21, 25)
            .flatMap(major -> Platform.canEmulateX64() ? Stream.of(new Slot(major, false), new Slot(major, true))
                    : Stream.of(new Slot(major, false))).toList();

    /**
     * Uses the same layout and path preferences for installers and game launches.
     *
     * @param paths      the shared Minecraft directory
     * @param customPath gives the executable the user chose for a slot, {@code null} for none
     */
    JavaRuntimes(MinecraftPaths paths, Function<Slot, String> customPath) {
        this.paths = paths;
        this.customPath = customPath;
    }

    /**
     * Returns the directory owned by NEX for this slot.
     *
     * @param slot the version and architecture
     * @return its directory
     */
    private Path directory(Slot slot) {
        return paths.runtimes().resolve("zulu-" + slot.major() + "-" + slot.arch());
    }

    /**
     * {@return the installed executable, or null if the managed runtime is missing}
     *
     * @param slot the version and architecture
     * @throws IOException if the directory can't be read
     */
    public synchronized Path managed(Slot slot) throws IOException {
        Path cached = executables.get(slot);
        if (cached != null && isUsable(cached)) return cached;
        Path java = find(directory(slot));
        if (java == null) executables.remove(slot);
        else executables.put(slot, java);
        return java;
    }

    /**
     * Starts a Java process and protects its managed runtime until it exits.
     *
     * @param builder the process to start
     * @param java    the executable it uses
     * @return the process
     * @throws IOException if it can't be started
     */
    synchronized Process start(ProcessBuilder builder, Path java) throws IOException {
        Process process = builder.start();
        Path executable = java.toAbsolutePath().normalize();
        if (executable.startsWith(paths.runtimes())) {
            processes.put(process, executable);
            process.onExit().thenRun(() -> {
                synchronized (this) {
                    processes.remove(process);
                }
            });
        }
        return process;
    }

    /**
     * {@return whether a running game or installer uses this managed runtime}
     *
     * @param slot the version and architecture
     */
    public synchronized boolean inUse(Slot slot) {
        Path directory = directory(slot);
        return processes.entrySet().stream().anyMatch(entry -> entry.getKey().isAlive() && entry.getValue().startsWith(directory));
    }

    /**
     * Requires a regular managed directory and leaves a running JVM's files intact.
     *
     * @param slot the version and architecture
     * @throws IOException if it isn't a regular directory or is in use
     */
    private void checkWritable(Slot slot) throws IOException {
        if (inUse(slot)) throw new IOException("Java runtime is in use");
        Path runtimes = paths.runtimes();
        if (!runtimes.toRealPath().equals(paths.root().toRealPath().resolve(runtimes.getFileName()))) {
            throw new IOException("The managed runtime directory is a link");
        }
        Path directory = directory(slot);
        if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)
                && !directory.toRealPath().equals(runtimes.toRealPath().resolve(directory.getFileName()))) {
            throw new IOException("The managed Java installation is a link");
        }
    }

    /**
     * Returns the configured executable, even when its installation has moved.
     *
     * @param slot the version and architecture
     * @return the path the user chose, {@code null} if none
     */
    public String configured(Slot slot) {
        return customPath.apply(slot);
    }

    /**
     * Verifies the selected Java executable against its installation's release metadata.
     * @param slot required version and architecture
     * @param selected file chosen by the user
     * @return the canonical console executable, also suitable for installer processors
     * @throws IOException if the runtime is missing, incompatible or unreadable
     */
    public static Path validate(Slot slot, Path selected) throws IOException {
        Path java = selected.toRealPath();
        if (OperatingSystem.isWindows() && java.getFileName().toString().equalsIgnoreCase("javaw.exe")) {
            java = java.resolveSibling("java.exe").toRealPath();
        }
        String name = OperatingSystem.isWindows() ? "java.exe" : "java";
        Path bin = java.getParent();
        if (!java.getFileName().toString().equalsIgnoreCase(name) || !isUsable(java)
                || bin == null || !bin.endsWith("bin") || bin.getParent() == null) {
            throw new IOException("Select the Java executable in the runtime's bin directory");
        }
        Path release = bin.getParent().resolve("release");
        if (!Files.isRegularFile(release) && bin.getParent().endsWith("jre")) {
            release = bin.getParent().resolveSibling("release");
        }
        Properties info = new Properties();
        try (BufferedReader reader = Files.newBufferedReader(release)) {
            info.load(reader);
        }
        String version = info.getProperty("JAVA_VERSION", "").replace("\"", "").replaceFirst("^1\\.", "");
        String arch = switch (info.getProperty("OS_ARCH", "").replace("\"", "")) {
            case "amd64", "x86_64", "x64" -> "x64";
            case "arm64", "aarch64" -> "aarch64";
            case "i386", "i486", "i586", "i686", "x86" -> "x86";
            default -> "";
        };
        if (!version.split("[._+\\-]", 2)[0].equals(Integer.toString(slot.major())) || !arch.equals(slot.arch())) {
            throw new IOException("Java version or architecture does not match");
        }
        return java;
    }

    /**
     * Returns a still usable custom executable, or null to use the managed installation.
     *
     * @param slot the version and architecture
     * @return the executable, {@code null} for the managed one
     */
    public Path custom(Slot slot) {
        String path = configured(slot);
        if (path == null) return null;
        try {
            return validate(slot, Path.of(path));
        } catch (IOException | IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Resolves the preferred executable and automatically installs the required managed runtime if missing.
     *
     * @param major    the Java version
     * @param x64      {@code true} for x64 on an ARM system
     * @param listener gets the progress
     * @return the executable
     * @throws IOException if it can't be installed
     */
    Path ensure(int major, boolean x64, InstallListener listener) throws IOException {
        Slot slot = new Slot(major, x64);
        Path java = custom(slot);
        if (java != null) return java;
        return download(slot, false, listener);
    }

    /**
     * Installs a verified Azul distribution into the managed runtime directory.
     * @param slot required version and architecture
     * @param replace whether to replace an existing managed distribution
     * @param listener receives the installation step and archive size
     * @return the installed Java executable
     * @throws IOException if the download, archive verification or installation fails
     */
    public Path download(Slot slot, boolean replace, InstallListener listener) throws IOException {
        Path directory = directory(slot);
        if (!replace) {
            Path existing = managed(slot);
            if (existing != null) return existing;
        }
        listener.onStep("Installing Java " + slot.major());
        JavaPackage build = findPackage(slot.major(), Platform.javaArch(slot.x64()));
        LOGGER.info("Installing " + build.name());
        Files.createDirectories(paths.runtimes());
        checkWritable(slot);
        listener.onProgress(0, Math.max(0, build.size()));
        DownloadManager.Job job = DownloadManager.current();
        boolean manual = job != null && "java".equals(job.saved().kind());
        Path staged = manual ? job.partial() : null;
        Path temp = staged == null ? Files.createTempDirectory(paths.runtimes(), ".install-")
                : paths.runtimes().resolve(".install-" + job.saved().id());
        try {
            Path archive = staged == null ? temp.resolve(build.name()) : staged;
            if (manual) {
                ResumableDownload.download(build.url(), archive, build.sha256(), build.size(), job);
            } else {
                Downloader.downloadMissing(new Downloader.Download(build.url(), archive, null, -1), Downloader.planFile(build.size()));
                if (!build.sha256().equalsIgnoreCase(ResumableDownload.sha256(archive))) {
                    throw new GameInstallException("Incorrect SHA-256 for Java " + slot.major());
                }
            }
            if (staged != null) {
                if (Files.exists(temp, LinkOption.NOFOLLOW_LINKS)) deleteTree(temp);
                Files.createDirectory(temp);
            }
            Path content = temp.resolve("content");
            Archives.extract(archive, build.name(), content);
            makeExecutable(content);
            Path java = find(content);
            if (java == null) throw new GameInstallException("The Java download contains no java executable");
            if (job != null) job.checkpoint();
            synchronized (this) {
                Path existing = managed(slot);
                if (!replace && existing != null) return existing;
                checkWritable(slot);
                install(content, directory);
                Path installed = directory.resolve(content.relativize(java));
                executables.put(slot, installed);
                listener.onProgress(Math.max(0, build.size()), Math.max(0, build.size()));
                return installed;
            }
        } finally {
            if (Files.exists(temp, LinkOption.NOFOLLOW_LINKS)) deleteRecursively(temp);
        }
    }

    /**
     * Removes the managed copy and keeps any separately configured installation.
     * @param slot version and architecture to remove
     * @throws IOException if the runtime is in use or its directory cannot be removed
     */
    public synchronized void remove(Slot slot) throws IOException {
        Path directory = directory(slot);
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) return;
        checkWritable(slot);
        Path removed = directory.resolveSibling(".removed-" + UUID.randomUUID());
        Files.move(directory, removed, StandardCopyOption.ATOMIC_MOVE);
        executables.remove(slot);
        deleteTree(removed);
    }

    /**
     * Looks up the newest Azul Zulu build of a Java version for this operating system, a JRE if there is one, otherwise
     * a JDK.
     *
     * @param major the Java major version
     * @param arch  the Azul architecture, see {@link Platform#javaArch(boolean)}
     * @return the build
     * @throws IOException if the API can't be reached or there is no build
     */
    static JavaPackage findPackage(int major, String arch) throws IOException {
        IOException failure = null;
        for (String type : new String[]{"jre", "jdk"}) {
            Map<String, String> query = new LinkedHashMap<>();
            query.put("java_version", String.valueOf(major));
            query.put("os", Platform.javaOs());
            query.put("arch", arch);
            query.put("archive_type", OperatingSystem.isWindows() ? "zip" : "tar.gz");
            query.put("java_package_type", type);
            query.put("javafx_bundled", "false");
            query.put("crac_supported", "false");
            query.put("latest", "true");
            query.put("release_status", "ga");
            query.put("availability_types", "CA");
            query.put("page", "1");
            query.put("page_size", "1");
            try {
                JsonNode list = Downloader.json(AZUL_API + "?" + encode(query));
                JsonNode first = list != null && list.isArray() && !list.isEmpty() ? list.get(0) : null;
                if (first == null || !first.hasNonNull("download_url") || !first.hasNonNull("package_uuid")) continue;
                JsonNode details = Downloader.json(AZUL_API + first.get("package_uuid").asString());
                String sha256 = details != null && details.hasNonNull("sha256_hash") ? details.get("sha256_hash").asString() : null;
                long size = details != null && details.hasNonNull("size") ? details.get("size").asLong() : -1;
                String name = first.hasNonNull("name") ? first.get("name").asString() : "java-" + major + (OperatingSystem.isWindows() ? ".zip" : ".tar.gz");
                if (sha256 == null || !sha256.matches("[0-9A-Fa-f]{64}")) throw new IOException("Missing Azul package checksum");
                if (!name.matches("[A-Za-z0-9._-]+")) name = "java-" + major + (OperatingSystem.isWindows() ? ".zip" : ".tar.gz");
                return new JavaPackage(name, first.get("download_url").asString(), sha256, size);
            } catch (IOException e) {
                if (DownloadManager.current() != null) throw e;
                failure = e;
            } catch (RuntimeException e) {
                failure = new IOException(e.getMessage(), e);
            }
        }
        throw new GameInstallException("No Azul Zulu build of Java " + major + " for " + Platform.javaOs() + " " + arch, failure);
    }

    /**
     * Publishes a verified runtime, restoring the previous tree if the rename fails.
     *
     * @param content   the verified runtime
     * @param directory where it belongs
     * @throws IOException if it can't be moved there
     */
    private static void install(Path content, Path directory) throws IOException {
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            Files.move(content, directory, StandardCopyOption.ATOMIC_MOVE);
            return;
        }
        Path previous = directory.resolveSibling(".previous-" + UUID.randomUUID());
        Files.move(directory, previous, StandardCopyOption.ATOMIC_MOVE);
        try {
            Files.move(content, directory, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(previous, directory, StandardCopyOption.ATOMIC_MOVE);
            throw e;
        }
        deleteRecursively(previous);
    }

    /**
     * @param java the {@code java} executable
     * @return {@code javaw.exe} next to it on Windows, which starts without a console window, otherwise the same file
     */
    static Path windowless(Path java) {
        if (!OperatingSystem.isWindows()) return java;
        Path javaw = java.resolveSibling("javaw.exe");
        return Files.isRegularFile(javaw) ? javaw : java;
    }

    /**
     * @param query the query parameters
     * @return the encoded query string
     */
    private static String encode(Map<String, String> query) {
        return query.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    /**
     * Deletes a directory with everything inside, failures are only logged.
     *
     * @param directory the directory
     */
    private static void deleteRecursively(Path directory) {
        try {
            deleteTree(directory);
        } catch (IOException e) {
            LOGGER.warn("Failed to delete " + directory + ": " + e.getMessage());
        }
    }

    /**
     * Deletes a private installation tree without descending into symbolic links or directory junctions.
     *
     * @param path the tree
     * @throws IOException if something can't be deleted
     */
    private static void deleteTree(Path path) throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attributes.isDirectory() && !attributes.isOther()
                && path.toRealPath().equals(path.getParent().toRealPath().resolve(path.getFileName()))) {
            try (DirectoryStream<Path> children = Files.newDirectoryStream(path)) {
                for (Path child : children) deleteTree(child);
            }
        }
        Files.delete(path);
    }

    /**
     * @param directory a runtime directory
     * @return the usable {@code java} executable closest to the top, {@code null} if there is none
     * @throws IOException if the directory can't be read
     */
    private static Path find(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) return null;
        String name = OperatingSystem.isWindows() ? "java.exe" : "java";
        try (Stream<Path> files = Files.walk(directory, SEARCH_DEPTH)) {
            return files.filter(file -> file.getFileName().toString().equals(name))
                    .filter(file -> file.getParent() != null && file.getParent().getFileName().toString().equals("bin"))
                    .filter(JavaRuntimes::isUsable)
                    .min(Comparator.comparingInt(Path::getNameCount))
                    .orElse(null);
        }
    }

    /**
     * @param file a file
     * @return {@code true} if it is a non-empty file that can be executed
     */
    private static boolean isUsable(Path file) {
        try {
            return Files.isRegularFile(file) && Files.size(file) > 0 && (OperatingSystem.isWindows() || Files.isExecutable(file));
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Sets the execute permission on the binaries of a runtime ({@code bin/*}, {@code jspawnhelper}, {@code jexec}).
     * Nothing to do on Windows.
     *
     * @param directory the runtime
     * @throws IOException if the runtime can't be read
     */
    private static void makeExecutable(Path directory) throws IOException {
        if (OperatingSystem.isWindows()) return;
        Set<PosixFilePermission> execute = EnumSet.of(PosixFilePermission.OWNER_EXECUTE, PosixFilePermission.GROUP_EXECUTE, PosixFilePermission.OTHERS_EXECUTE);
        try (Stream<Path> files = Files.walk(directory)) {
            for (Path file : (Iterable<Path>) files::iterator) {
                if (!Files.isRegularFile(file)) continue;
                boolean binary = file.getParent() != null && file.getParent().getFileName().toString().equals("bin");
                String name = file.getFileName().toString();
                if (!binary && !name.equals("jspawnhelper") && !name.equals("jexec")) continue;
                try {
                    Set<PosixFilePermission> permissions = new HashSet<>(Files.getPosixFilePermissions(file));
                    permissions.addAll(execute);
                    Files.setPosixFilePermissions(file, permissions);
                } catch (UnsupportedOperationException | IOException e) {
                    LOGGER.warn("Failed to make " + file + " executable: " + e.getMessage());
                }
            }
        }
    }
}

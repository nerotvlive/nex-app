package com.zyneonstudios.apex.nexapp.minecraft;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Installs Azul Zulu Java runtimes into the shared Minecraft directory, one per Java major version and architecture
 * ({@code runtimes/zulu-<major>-<arch>}).
 * <p>
 * The build is looked up in the Azul metadata API for the operating system and architecture of this computer
 * ({@link Platform#javaOs()}, {@link Platform#javaArch(boolean)}), preferring a JRE over a JDK. The installation is split
 * into three steps that a download manager can take over later: {@link #findPackage(int, String)} (what to get),
 * the download through {@link Downloader} with a SHA-256 check, and {@link #install(Path, Path)} (extract, make
 * executable, move into place).
 */
final class JavaRuntimes {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Minecraft");
    /** How deep the {@code java} executable is searched inside a runtime. */
    private static final int SEARCH_DEPTH = 6;
    /** The Azul metadata API. */
    private static final String AZUL_API = "https://api.azul.com/metadata/v1/zulu/packages/";

    /**
     * A Java build to download.
     *
     * @param name   the file name of the archive
     * @param url    the download URL
     * @param sha256 the SHA-256 checksum or {@code null} if unknown
     * @param size   the size in bytes as the API reports it, only informational (it can be off by a few bytes), the
     *               SHA-256 checksum is what counts
     */
    record JavaPackage(String name, String url, String sha256, long size) {
    }

    /** Not instantiable. */
    private JavaRuntimes() {
    }

    /**
     * Returns the Java executable for a major version and installs it first if needed.
     *
     * @param paths    the shared Minecraft directory
     * @param major    the Java major version
     * @param x64      {@code true} to install the x64 build on an ARM system
     * @param listener receives the steps
     * @return the {@code java} executable
     * @throws IOException if no build exists or the installation fails
     */
    static synchronized Path ensure(MinecraftPaths paths, int major, boolean x64, InstallListener listener) throws IOException {
        String arch = Platform.javaArch(x64);
        Path directory = paths.runtimes().resolve("zulu-" + major + "-" + Platform.javaArchDirectory(x64));
        Path java = find(directory);
        if (java != null) return java;
        listener.onStep("Installing Java " + major);
        JavaPackage build = findPackage(major, arch);
        LOGGER.info("Installing " + build.name());
        Files.createDirectories(paths.runtimes());
        Path temp = Files.createTempDirectory(paths.runtimes(), directory.getFileName() + "-");
        try {
            Path archive = temp.resolve(build.name());
            Downloader.download(new Downloader.Download(build.url(), archive, null, -1), false);
            if (build.sha256() != null && !build.sha256().equalsIgnoreCase(sha256(archive))) {
                throw new GameInstallException("The Java " + major + " download is damaged (checksum mismatch)");
            }
            Path content = temp.resolve("content");
            Archives.extract(archive, content);
            Files.deleteIfExists(archive);
            Path existing = find(directory);
            if (existing != null) return existing;
            install(content, directory);
        } catch (RuntimeException e) {
            throw new GameInstallException("Failed to install Java " + major + ": " + e.getMessage(), e);
        } catch (IOException e) {
            java = find(directory);
            if (java != null) return java;
            throw e;
        } finally {
            deleteRecursively(temp);
        }
        java = find(directory);
        if (java == null) throw new GameInstallException("The Java " + major + " installation contains no java executable");
        return java;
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
                if (!name.matches("[A-Za-z0-9._-]+")) name = "java-" + major + (OperatingSystem.isWindows() ? ".zip" : ".tar.gz");
                return new JavaPackage(name, first.get("download_url").asString(), sha256, size);
            } catch (IOException e) {
                failure = e;
            } catch (RuntimeException e) {
                failure = new IOException(e.getMessage(), e);
            }
        }
        throw new GameInstallException("No Azul Zulu build of Java " + major + " for " + Platform.javaOs() + " " + arch, failure);
    }

    /**
     * Makes an extracted runtime executable and moves it into its final directory.
     *
     * @param content   the extracted archive
     * @param directory the final runtime directory
     * @throws IOException if the content has no {@code java} executable or can't be moved
     */
    static void install(Path content, Path directory) throws IOException {
        makeExecutable(content);
        if (find(content) == null) throw new GameInstallException("The Java download contains no java executable");
        deleteRecursively(directory);
        Files.move(content, directory, StandardCopyOption.ATOMIC_MOVE);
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
     * @param file a file
     * @return its SHA-256 checksum as lower case hex text
     * @throws IOException if the file can't be read
     */
    private static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[65536];
            int read;
            while ((read = in.read(buffer)) > 0) digest.update(buffer, 0, read);
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /**
     * Deletes a directory with everything inside, failures are only logged.
     *
     * @param directory the directory
     */
    private static void deleteRecursively(Path directory) {
        if (!Files.exists(directory)) return;
        try (Stream<Path> files = Files.walk(directory)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
        } catch (IOException e) {
            LOGGER.warn("Failed to delete " + directory + ": " + e.getMessage());
        }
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

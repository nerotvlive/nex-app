package com.zyneonstudios.apex.nexapp.minecraft;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import fr.flowarg.azuljavadownloader.AzulJavaArch;
import fr.flowarg.azuljavadownloader.AzulJavaBuildInfo;
import fr.flowarg.azuljavadownloader.AzulJavaDownloader;
import fr.flowarg.azuljavadownloader.AzulJavaType;
import fr.flowarg.azuljavadownloader.RequestedJavaInfo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Installs Azul Zulu Java runtimes into the shared Minecraft directory, one per Java major version and architecture.
 */
final class JavaRuntimes {

    private static final Logger LOGGER = Logger.get("Minecraft");
    private static final int SEARCH_DEPTH = 6;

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
        AzulJavaArch arch = Platform.azulArch(x64);
        Path directory = paths.runtimes().resolve("zulu-" + major + "-" + arch.getArch());
        Path java = find(directory);
        if (java != null) return java;
        listener.onStep("Installing Java " + major);
        LOGGER.info("Installing Azul Zulu " + major + " (" + arch.getArch() + ")");
        AzulJavaDownloader downloader = new AzulJavaDownloader();
        AzulJavaBuildInfo build = buildInfo(downloader, major, arch);
        Files.createDirectories(paths.runtimes());
        Path temp = Files.createTempDirectory(paths.runtimes(), directory.getFileName() + "-");
        try {
            downloader.downloadAndInstall(build, temp);
            Files.deleteIfExists(temp.resolve(build.getName()));
            makeExecutable(temp);
            if (find(temp) == null) throw new GameInstallException("The Java " + major + " download contains no java executable");
            Path existing = find(directory);
            if (existing != null) return existing;
            deleteRecursively(directory);
            Files.move(temp, directory, StandardCopyOption.ATOMIC_MOVE);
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

    private static void deleteRecursively(Path directory) {
        if (!Files.exists(directory)) return;
        try (Stream<Path> files = Files.walk(directory)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
        } catch (IOException e) {
            LOGGER.warn("Failed to delete " + directory + ": " + e.getMessage());
        }
    }

    private static AzulJavaBuildInfo buildInfo(AzulJavaDownloader downloader, int major, AzulJavaArch arch) throws IOException {
        IOException failure = null;
        for (AzulJavaType type : AzulJavaType.values()) {
            try {
                return downloader.getBuildInfo(new RequestedJavaInfo(String.valueOf(major), type, Platform.azulOs(), arch));
            } catch (IOException e) {
                failure = e;
            } catch (RuntimeException e) {
                failure = new IOException(e.getMessage(), e);
            }
        }
        throw new GameInstallException("No Azul Zulu build of Java " + major + " for " + Platform.azulOs() + " " + arch, failure);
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

    private static boolean isUsable(Path file) {
        try {
            return Files.isRegularFile(file) && Files.size(file) > 0 && (OperatingSystem.isWindows() || Files.isExecutable(file));
        } catch (IOException e) {
            return false;
        }
    }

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

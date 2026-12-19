package com.zyneonstudios.apex.nexapp.updater;

import com.zyneonstudios.apex.nexapp.downloads.ResumableDownload;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Installs a downloaded update for the package the running NEX App comes from and starts the new version, see
 * {@link UpdatePackage}. Files that the running app still uses are replaced by {@link Relauncher} after it quit.
 */
final class UpdateInstaller {

    /** What an installation attempt led to. */
    enum Outcome {

        /** The update is installed or will be when the app quits, NEX App has to quit now. */
        QUIT,

        /** The user declined the password prompt, nothing changed. */
        DECLINED,

        /** The download was handed to the system (for example the software center), NEX App keeps running. */
        HANDED_OVER
    }

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Updater");

    /** The exit code of pkexec when the user dismissed the password prompt. */
    private static final int PKEXEC_DISMISSED = 126;

    /** The exit code of pkexec when the user is not allowed to run the command. */
    private static final int PKEXEC_NOT_AUTHORIZED = 127;

    /** How long {@code tar} and {@code hdiutil} may take, in minutes. */
    private static final long TOOL_TIMEOUT_MINUTES = 10;

    /** The package of the running installation. */
    private final UpdatePackage target;

    /** The launcher or jar of the running installation. */
    private final Path executable;

    /** The folder for downloads, scripts and extracted files of updates. */
    private final Path updates;

    /** The arguments the restarted app gets, see {@code Main.restartArguments()}. */
    private final List<String> restartArguments;

    /**
     * Creates an installer for the running installation.
     *
     * @param target           the package of the running installation
     * @param executable       its launcher or jar
     * @param updates          the folder for downloads, scripts and extracted files of updates
     * @param restartArguments the arguments the restarted app gets
     */
    UpdateInstaller(UpdatePackage target, Path executable, Path updates, List<String> restartArguments) {
        this.target = target;
        this.executable = executable;
        this.updates = updates;
        this.restartArguments = List.copyOf(restartArguments);
    }

    /**
     * Installs a downloaded update.
     *
     * @param download the downloaded package
     * @param checksum its SHA-256 checksum as hex, checked again right before anything runs with it
     * @param verified {@code true} if the checksum comes from the release, packages installed with root rights need it
     * @param build    the build number of the update
     * @return what happened, on {@link Outcome#QUIT} the caller has to quit NEX App
     * @throws IOException if the update can't be installed, the caller then offers the download in the browser
     */
    Outcome install(Path download, String checksum, boolean verified, String build) throws IOException {
        if (checksum == null || !checksum.equalsIgnoreCase(ResumableDownload.sha256(download))) {
            throw new IOException("The downloaded update doesn't match its checksum");
        }
        if (target.method() == UpdatePackage.Method.PACKAGE && !verified) {
            throw new IOException("Packages are only installed with root rights if the release lists their checksum");
        }
        return switch (target) {
            case WINDOWS_INSTALLER -> windowsInstaller(download);
            case DEB, RPM -> linuxPackage(download);
            case APPIMAGE -> appImage(download);
            case TAR -> tarArchive(download, build);
            case MAC_APP -> macApp(download, updates.resolve(build));
            case JAR -> jar(download);
            case FLATPAK, NONE -> throw new IOException("This installation can't install updates itself");
        };
    }

    /**
     * Starts the Windows installer silently. It installs into the folder of the current installation and starts NEX
     * App again when it is done.
     *
     * @param installer the installer
     * @return {@link Outcome#QUIT}
     * @throws IOException if the installer can't be started
     */
    private Outcome windowsInstaller(Path installer) throws IOException {
        ProcessBuilder process = installer.toString().toLowerCase(Locale.ROOT).endsWith(".msi")
                ? new ProcessBuilder("msiexec.exe", "/i", installer.toString(), "/passive", "/norestart")
                : new ProcessBuilder(installer.toString(), "/passive", "/norestart");
        process.start();
        return Outcome.QUIT;
    }

    /**
     * Installs a {@code .deb} or {@code .rpm} through the package manager with root rights, asked for with pkexec, and
     * starts the new version. Without pkexec the package is opened with the system, usually the software center.
     *
     * @param file the package
     * @return {@link Outcome#QUIT} after the installation, {@link Outcome#DECLINED} if the user dismissed the prompt,
     * {@link Outcome#HANDED_OVER} without pkexec
     * @throws IOException if the installation failed
     */
    private Outcome linuxPackage(Path file) throws IOException {
        Path pkexec = findCommand("pkexec");
        if (pkexec == null) {
            OperatingSystem.open(file.toString());
            return Outcome.HANDED_OVER;
        }
        List<String> command = new ArrayList<>();
        command.add(pkexec.toString());
        command.addAll(packageCommand(target, file, UpdateInstaller::findCommand));
        int exit = run(command, 0);
        if (exit == PKEXEC_DISMISSED || exit == PKEXEC_NOT_AUTHORIZED) return Outcome.DECLINED;
        if (exit != 0) throw new IOException("The package manager failed with exit code " + exit);
        relaunch(Relauncher.start(), launcher(executable));
        return Outcome.QUIT;
    }

    /**
     * Builds the command that installs a package, without pkexec in front. apt, dnf and zypper also install missing
     * dependencies; dpkg and rpm are the fallback if they are missing.
     *
     * @param target the package kind, {@link UpdatePackage#DEB} or {@link UpdatePackage#RPM}
     * @param file   the package file
     * @param finder looks up a program on the PATH, {@code null} if it is missing
     * @return the command
     * @throws IOException if no package manager is found
     */
    static List<String> packageCommand(UpdatePackage target, Path file, CommandFinder finder) throws IOException {
        String path = file.toAbsolutePath().toString();
        if (target == UpdatePackage.DEB) {
            Path apt = finder.find("apt-get");
            Path env = finder.find("env");
            if (apt != null && env != null) {
                return List.of(env.toString(), "DEBIAN_FRONTEND=noninteractive", apt.toString(), "install", "-y", path);
            }
            Path dpkg = finder.find("dpkg");
            if (dpkg != null) return List.of(dpkg.toString(), "-i", path);
        } else if (target == UpdatePackage.RPM) {
            Path dnf = finder.find("dnf");
            if (dnf != null) return List.of(dnf.toString(), "install", "-y", path);
            Path zypper = finder.find("zypper");
            if (zypper != null) return List.of(zypper.toString(), "--non-interactive", "install", "--allow-unsigned-rpm", path);
            Path rpm = finder.find("rpm");
            if (rpm != null) return List.of(rpm.toString(), "-U", "--replacepkgs", path);
        }
        throw new IOException("No package manager found for " + target);
    }

    /**
     * Replaces the running AppImage with the new one and starts it. The running app keeps working with the old file
     * until it quits, because the new one is moved over it in one step.
     *
     * @param download the new AppImage
     * @return {@link Outcome#QUIT}
     * @throws IOException if the folder of the AppImage isn't writable
     */
    private Outcome appImage(Path download) throws IOException {
        Path directory = executable.toAbsolutePath().getParent();
        Path staged = directory.resolve("." + executable.getFileName() + ".nex-update");
        Files.copy(download, staged, StandardCopyOption.REPLACE_EXISTING);
        try {
            if (!staged.toFile().setExecutable(true, false)) throw new IOException("Can't make the new AppImage executable");
            Files.move(staged, executable, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.deleteIfExists(staged);
            throw e;
        }
        relaunch(Relauncher.start(), launcher(executable));
        return Outcome.QUIT;
    }

    /**
     * Extracts the new {@code .tar.gz} next to the installed folder and swaps the folders after the app quit.
     *
     * @param archive the archive
     * @param build   the build number of the update
     * @return {@link Outcome#QUIT}
     * @throws IOException if the archive can't be extracted or has no launcher
     */
    private Outcome tarArchive(Path archive, String build) throws IOException {
        Path root = executable.toAbsolutePath().getParent().getParent();
        Path staging = root.getParent().resolve(".nex-app-update-" + build);
        deleteRecursively(staging);
        Files.createDirectories(staging);
        int exit = run(List.of("tar", "-xzf", archive.toAbsolutePath().toString(), "-C", staging.toString()), TOOL_TIMEOUT_MINUTES);
        if (exit != 0) throw new IOException("tar failed with exit code " + exit);
        Path extracted = singleChild(staging);
        Path launcher = extracted.resolve(root.relativize(executable.toAbsolutePath()));
        if (!Files.isRegularFile(launcher)) throw new IOException("The archive has no launcher at " + root.relativize(executable));
        relaunch(Relauncher.swap(extracted, root), launcher(executable));
        return Outcome.QUIT;
    }

    /**
     * Copies the app bundle out of the {@code .dmg} next to the installed one and swaps the bundles after the app quit.
     * If the bundle can't be replaced (started from the disk image, moved by macOS to a random place, or in a folder
     * without write access), the disk image is opened instead so the user can drag the app over.
     *
     * @param image    the disk image
     * @param scratch  the folder of this update, the disk image is mounted inside
     * @return {@link Outcome#QUIT}, or {@link Outcome#HANDED_OVER} if the disk image was opened
     * @throws IOException if the disk image can't be read
     */
    private Outcome macApp(Path image, Path scratch) throws IOException {
        Path bundle = macBundle(executable);
        if (bundle == null || !replaceableBundle(bundle)) {
            OperatingSystem.open(image.toString());
            return Outcome.HANDED_OVER;
        }
        Path mount = scratch.resolve("mount");
        Path staging = bundle.getParent().resolve(".nex-update-" + scratch.getFileName());
        deleteRecursively(staging);
        Files.createDirectories(mount);
        Files.createDirectories(staging);
        int attach = run(List.of("hdiutil", "attach", "-nobrowse", "-readonly", "-noautoopen", "-mountpoint", mount.toString(),
                image.toAbsolutePath().toString()), TOOL_TIMEOUT_MINUTES);
        if (attach != 0) throw new IOException("hdiutil attach failed with exit code " + attach);
        Path copy = staging.resolve(bundle.getFileName());
        try {
            Path app;
            try (Stream<Path> entries = Files.list(mount)) {
                app = entries.filter(entry -> entry.getFileName().toString().endsWith(".app")).findFirst()
                        .orElseThrow(() -> new IOException("The disk image has no app"));
            }
            int ditto = run(List.of("ditto", app.toString(), copy.toString()), TOOL_TIMEOUT_MINUTES);
            if (ditto != 0) throw new IOException("ditto failed with exit code " + ditto);
        } finally {
            run(List.of("hdiutil", "detach", mount.toString(), "-quiet"), TOOL_TIMEOUT_MINUTES);
        }
        List<String> open = new ArrayList<>(List.of("open", "-n", bundle.toString()));
        if (!restartArguments.isEmpty()) {
            open.add("--args");
            open.addAll(restartArguments);
        }
        relaunch(Relauncher.swap(copy, bundle), open);
        return Outcome.QUIT;
    }

    /**
     * Puts the new jar next to the running one under its release name, deletes the old jar after the app quit and
     * starts the new one with the same Java and Java options.
     *
     * @param download the new jar
     * @return {@link Outcome#QUIT}
     * @throws IOException if the folder of the jar isn't writable
     */
    private Outcome jar(Path download) throws IOException {
        Path running = executable.toAbsolutePath();
        Path directory = running.getParent();
        Path next = directory.resolve(download.getFileName().toString());
        List<String> operation;
        if (next.equals(running)) {
            if (OperatingSystem.isWindows()) throw new IOException("A jar of the same name can't be replaced while it runs on Windows");
            Path staged = directory.resolve("." + next.getFileName() + ".nex-update");
            Files.copy(download, staged, StandardCopyOption.REPLACE_EXISTING);
            operation = Relauncher.swap(staged, running);
        } else {
            Files.copy(download, next, StandardCopyOption.REPLACE_EXISTING);
            operation = Relauncher.remove(running);
        }
        String java = ProcessHandle.current().info().command().orElse(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        List<String> command = new ArrayList<>();
        command.add(java);
        for (String option : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
            if (!option.startsWith("-agentlib:") && !option.startsWith("-javaagent:")) command.add(option);
        }
        command.add("-jar");
        command.add(next.toString());
        command.addAll(restartArguments);
        relaunch(operation, command);
        return Outcome.QUIT;
    }

    /**
     * @param launcher the launcher of a native installation
     * @return the command that starts it with the restart arguments
     */
    private List<String> launcher(Path launcher) {
        List<String> command = new ArrayList<>();
        command.add(launcher.toAbsolutePath().toString());
        command.addAll(restartArguments);
        return command;
    }

    /**
     * Starts the {@link Relauncher} for the running process.
     *
     * @param operation what the script does before it starts the app
     * @param command   the command that starts the new version
     * @throws IOException if the script can't be started
     */
    private void relaunch(List<String> operation, List<String> command) throws IOException {
        Relauncher.launch(updates, ProcessHandle.current().pid(), operation, command);
    }

    /**
     * @param executable the launcher inside an app bundle, {@code .../NEX App.app/Contents/MacOS/NEX App}
     * @return the app bundle, {@code null} if the launcher isn't inside one
     */
    static Path macBundle(Path executable) {
        Path macos = executable.toAbsolutePath().getParent();
        Path contents = macos == null ? null : macos.getParent();
        Path bundle = contents == null ? null : contents.getParent();
        if (bundle == null || !bundle.getFileName().toString().endsWith(".app")) return null;
        return bundle;
    }

    /**
     * @param bundle the installed app bundle
     * @return {@code false} if the bundle runs from a disk image, was moved to a random place by macOS (App
     * Translocation) or lies in a folder without write access
     */
    static boolean replaceableBundle(Path bundle) {
        String path = bundle.toAbsolutePath().toString();
        if (path.startsWith("/Volumes/") || path.contains("/AppTranslocation/")) return false;
        Path parent = bundle.toAbsolutePath().getParent();
        return parent != null && Files.isWritable(parent) && Files.isWritable(bundle);
    }

    /**
     * @param directory a folder with exactly one entry
     * @return the entry
     * @throws IOException if the folder holds no entry or more than one
     */
    private static Path singleChild(Path directory) throws IOException {
        try (Stream<Path> entries = Files.list(directory)) {
            List<Path> children = entries.toList();
            if (children.size() != 1 || !Files.isDirectory(children.getFirst())) {
                throw new IOException("The archive doesn't contain exactly one folder");
            }
            return children.getFirst();
        }
    }

    /**
     * Deletes a file or folder with everything inside, if it exists.
     *
     * @param path the file or folder
     * @throws IOException if something can't be deleted
     */
    static void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return;
        try (Stream<Path> files = Files.walk(path)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
        }
    }

    /**
     * Runs a program and waits for it.
     *
     * @param command        the program and its arguments
     * @param timeoutMinutes how long to wait at most, 0 to wait without limit (for a password prompt)
     * @return the exit code
     * @throws IOException if the program can't be started, takes too long or the wait is interrupted
     */
    private static int run(List<String> command, long timeoutMinutes) throws IOException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        Thread.ofVirtual().start(() -> {
            try {
                process.getInputStream().transferTo(OutputStream.nullOutputStream());
            } catch (IOException ignored) {
            }
        });
        try {
            if (timeoutMinutes <= 0) return process.waitFor();
            if (!process.waitFor(timeoutMinutes, TimeUnit.MINUTES)) {
                process.destroyForcibly();
                throw new IOException(command.getFirst() + " took too long");
            }
            return process.exitValue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroy();
            throw new IOException("Interrupted while waiting for " + command.getFirst(), e);
        }
    }

    /**
     * Looks up a program on the PATH.
     *
     * @param name the program
     * @return its path, {@code null} if it isn't found
     */
    static Path findCommand(String name) {
        String path = System.getenv("PATH");
        if (path == null) return null;
        for (String directory : path.split(File.pathSeparator)) {
            if (directory.isBlank()) continue;
            Path candidate = Path.of(directory, name);
            if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) return candidate;
        }
        LOGGER.debug("Command not found: " + name);
        return null;
    }

    /** Looks up a program, replaceable in tests. */
    @FunctionalInterface
    interface CommandFinder {

        /**
         * @param name the program
         * @return its path, {@code null} if it is missing
         */
        Path find(String name);
    }
}

package com.zyneonstudios.apex.nexapp.shortcuts;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.app.NEXApp;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.updater.UpdatePackage;
import com.zyneonstudios.apex.nexapp.updater.Updater;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;

import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Creates and removes shortcuts that open the skin editor directly ({@code --skinEditor}): an entry in the start menu
 * and one on the desktop.
 *
 * <ul>
 *     <li>Windows: {@code .lnk} files in the start menu programs folder and on the desktop, written with the shell's
 *     own {@code WScript.Shell} object through PowerShell.</li>
 *     <li>Linux: a {@code .desktop} file in {@code ~/.local/share/applications} and one on the desktop of
 *     {@code xdg-user-dir}, marked as trusted where GNOME asks for it.</li>
 *     <li>macOS: a small app bundle in {@code ~/Applications} that starts NEX App with the skin editor, and a link to
 *     it on the desktop.</li>
 * </ul>
 * Shortcuts point to the running installation (launcher, AppImage or jar); Flatpak installations and development builds
 * can't have any, the app can't place files for them that outlive the sandbox or the build.
 */
public final class DesktopShortcuts {

    /** Where a shortcut is placed. */
    public enum Place {
        /** The start menu on Windows, the application menu on Linux, the applications folder on macOS. */
        START_MENU,
        /** The desktop. */
        DESKTOP
    }

    /** The logger of the shortcuts. */
    private static final Logger LOGGER = Logger.get("Shortcuts");

    /** The name of the shortcuts, a product name, so it isn't translated. */
    public static final String NAME = "NEX Skin Editor";

    /** The file name of the Linux shortcuts, without the extension. */
    private static final String LINUX_ID = "nex-app-skin-editor";

    /** The argument that opens the skin editor instead of the main window. */
    private static final String SKIN_EDITOR_ARGUMENT = "--skinEditor";

    /** How long PowerShell and the other helper programs may take, in seconds. */
    private static final long COMMAND_TIMEOUT_SECONDS = 30;

    /** The PowerShell script that writes a {@code .lnk} file: path, program, arguments, icon, working directory. */
    private static final String WINDOWS_SHORTCUT_SCRIPT = """
            $shell = New-Object -ComObject WScript.Shell
            $link = $shell.CreateShortcut($args[0])
            $link.TargetPath = $args[1]
            $link.Arguments = $args[2]
            $link.IconLocation = $args[3]
            $link.WorkingDirectory = $args[4]
            $link.Description = $args[5]
            $link.Save()
            """;

    /** The operating system. */
    private final OperatingSystem system;

    /** The home folder of the user. */
    private final Path home;

    /** The command that starts the skin editor, program first; empty if shortcuts aren't possible. */
    private final List<String> command;

    /** The folder for helper files like the icon of the Linux shortcuts. */
    private final Path dataDirectory;

    /** The desktop folder, found on first use. */
    private Path desktop;

    /**
     * @param system        the operating system
     * @param home          the home folder of the user
     * @param command       the command that starts the skin editor, program first; empty if shortcuts aren't possible
     * @param dataDirectory the folder for helper files
     */
    DesktopShortcuts(OperatingSystem system, Path home, List<String> command, Path dataDirectory) {
        this.system = system;
        this.home = home;
        this.command = List.copyOf(command);
        this.dataDirectory = dataDirectory;
    }

    /**
     * @return the shortcuts of the running installation
     */
    public static DesktopShortcuts forRunningApp() {
        return new DesktopShortcuts(OperatingSystem.current(), Path.of(System.getProperty("user.home")), launchCommand(),
                Main.getAppDirectory().resolve("data").resolve("shortcuts"));
    }

    /**
     * @return the command that starts the running installation with the skin editor, empty for development builds
     * and Flatpak
     */
    private static List<String> launchCommand() {
        NEXApp app = Main.getNEXApp();
        if (app == null) {
            return List.of();
        }
        Updater updater = app.getUpdater();
        Path executable = updater.getExecutablePath();
        if (executable == null || updater.getUpdatePackage() == UpdatePackage.FLATPAK) {
            return List.of();
        }
        List<String> command = new ArrayList<>();
        if (updater.getInstallation() == Updater.Installation.JAR) {
            command.add(javaProgram());
            for (String option : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
                if (!option.startsWith("-agentlib:") && !option.startsWith("-javaagent:")) {
                    command.add(option);
                }
            }
            command.add("-jar");
        }
        command.add(executable.toAbsolutePath().toString());
        command.add(SKIN_EDITOR_ARGUMENT);
        command.addAll(Main.restartArguments());
        return command;
    }

    /**
     * @return the Java program that runs this process; on Windows the one without a console window
     */
    private static String javaProgram() {
        String java = ProcessHandle.current().info().command()
                .orElse(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        if (OperatingSystem.isWindows()) {
            Path windowless = Path.of(java).resolveSibling("javaw.exe");
            if (Files.isRegularFile(windowless)) {
                return windowless.toString();
            }
        }
        return java;
    }

    /**
     * @return {@code true} if this installation can have shortcuts
     */
    public boolean supported() {
        return !command.isEmpty() && system != OperatingSystem.OTHER;
    }

    /**
     * @param place where the shortcut is
     * @return {@code true} if the shortcut exists
     */
    public boolean exists(Place place) {
        if (!supported()) {
            return false;
        }
        Path file = file(place);
        return file != null && (Files.exists(file, LinkOption.NOFOLLOW_LINKS));
    }

    /**
     * Creates a shortcut, an existing one is replaced, so it points to the current installation again.
     *
     * @param place where the shortcut goes
     * @throws IOException if this installation can't have shortcuts or the shortcut can't be written
     */
    public void create(Place place) throws IOException {
        if (!supported()) {
            throw new IOException("This installation can't have shortcuts");
        }
        Path file = file(place);
        if (file == null) {
            throw new IOException("There is no folder for this shortcut");
        }
        Files.createDirectories(file.getParent());
        switch (system) {
            case WINDOWS -> createWindowsShortcut(file);
            case LINUX -> createLinuxShortcut(file, place);
            case MACOS -> createMacShortcut(file, place);
            default -> throw new IOException("Shortcuts aren't supported on this system");
        }
        LOGGER.info("Created the " + place + " shortcut of the skin editor");
    }

    /**
     * Removes a shortcut.
     *
     * @param place where the shortcut is
     * @throws IOException if it can't be deleted
     */
    public void remove(Place place) throws IOException {
        Path file = file(place);
        if (file == null || !Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS)) {
            deleteTree(file);
        } else {
            Files.delete(file);
        }
        LOGGER.info("Removed the " + place + " shortcut of the skin editor");
    }

    /**
     * @param place where the shortcut is
     * @return the file of the shortcut, {@code null} if the folder isn't known
     */
    Path file(Place place) {
        return switch (system) {
            case WINDOWS -> place == Place.START_MENU
                    ? windowsPrograms().resolve(NAME + ".lnk")
                    : desktop().resolve(NAME + ".lnk");
            case LINUX -> place == Place.START_MENU
                    ? linuxApplications().resolve(LINUX_ID + ".desktop")
                    : desktop().resolve(LINUX_ID + ".desktop");
            case MACOS -> place == Place.START_MENU
                    ? home.resolve("Applications").resolve(NAME + ".app")
                    : desktop().resolve(NAME + ".app");
            default -> null;
        };
    }

    /**
     * @return the programs folder of the start menu of the user
     */
    private Path windowsPrograms() {
        String appData = System.getenv("APPDATA");
        Path roaming = appData == null || appData.isBlank() ? home.resolve("AppData").resolve("Roaming") : Path.of(appData);
        return roaming.resolve("Microsoft").resolve("Windows").resolve("Start Menu").resolve("Programs");
    }

    /**
     * @return the folder of the application menu entries of the user
     */
    private Path linuxApplications() {
        String dataHome = System.getenv("XDG_DATA_HOME");
        Path base = dataHome == null || dataHome.isBlank() ? home.resolve(".local").resolve("share") : Path.of(dataHome);
        return base.resolve("applications");
    }

    /**
     * @return the desktop folder of the user, asked from the system once ({@code Desktop} may be moved or translated)
     */
    private synchronized Path desktop() {
        if (desktop != null) {
            return desktop;
        }
        String found = switch (system) {
            case WINDOWS -> output(List.of("powershell.exe", "-NoProfile", "-NonInteractive", "-Command",
                    "[Environment]::GetFolderPath('Desktop')"));
            case LINUX -> output(List.of("xdg-user-dir", "DESKTOP"));
            default -> null;
        };
        desktop = found == null || found.isBlank() ? home.resolve("Desktop") : Path.of(found.strip());
        return desktop;
    }

    /**
     * Writes a Windows shortcut with PowerShell.
     *
     * @param file the {@code .lnk} file
     * @throws IOException if PowerShell fails
     */
    private void createWindowsShortcut(Path file) throws IOException {
        String program = command.getFirst();
        String arguments = windowsArguments(command.subList(1, command.size()));
        String lower = program.toLowerCase(Locale.ROOT);
        boolean ownLauncher = lower.endsWith(".exe") && !lower.endsWith("javaw.exe") && !lower.endsWith("java.exe");
        String icon = (ownLauncher ? program : extractIcon("icon.ico").toString()) + ",0";
        Path script = Files.createDirectories(dataDirectory).resolve("create-shortcut.ps1");
        Files.writeString(script, WINDOWS_SHORTCUT_SCRIPT, StandardCharsets.UTF_8);
        try {
            run(List.of("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-File",
                    script.toString(), file.toString(), program, arguments, icon,
                    Path.of(program).toAbsolutePath().getParent().toString(), NAME));
        } finally {
            Files.deleteIfExists(script);
        }
    }

    /**
     * Writes a Linux desktop entry. On the desktop it is made executable and, where GNOME asks for it, trusted.
     *
     * @param file  the {@code .desktop} file
     * @param place where it is
     * @throws IOException if the file can't be written
     */
    private void createLinuxShortcut(Path file, Place place) throws IOException {
        String entry = "[Desktop Entry]\n"
                + "Type=Application\n"
                + "Name=" + NAME + "\n"
                + "Comment=Minecraft skin editor of NEX App\n"
                + "Exec=" + desktopExec(command) + "\n"
                + "Icon=" + extractIcon("icon.png") + "\n"
                + "Terminal=false\n"
                + "Categories=Graphics;2DGraphics;\n";
        Files.writeString(file, entry, StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwxr-xr-x"));
        if (place == Place.DESKTOP) {
            try {
                run(List.of("gio", "set", file.toString(), "metadata::trusted", "true"));
            } catch (IOException e) {
                LOGGER.debug("Could not mark the desktop shortcut as trusted: " + e.getMessage());
            }
        }
    }

    /**
     * Creates the macOS app bundle in the applications folder, or links to it from the desktop.
     *
     * @param file  the bundle or the link on the desktop
     * @param place where it is
     * @throws IOException if the bundle or the link can't be written
     */
    private void createMacShortcut(Path file, Place place) throws IOException {
        Path bundle = file(Place.START_MENU);
        if (place == Place.DESKTOP) {
            if (!Files.isDirectory(bundle)) {
                createMacShortcut(bundle, Place.START_MENU);
            }
            Files.deleteIfExists(file);
            Files.createSymbolicLink(file, bundle);
            return;
        }
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            deleteTree(file);
        }
        Path contents = Files.createDirectories(file.resolve("Contents"));
        Path macos = Files.createDirectories(contents.resolve("MacOS"));
        Path resources = Files.createDirectories(contents.resolve("Resources"));
        Path launcher = macos.resolve("nex-skin-editor");
        Files.writeString(launcher, "#!/bin/sh\nexec " + shellCommand(command) + " \"$@\"\n", StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(launcher, PosixFilePermissions.fromString("rwxr-xr-x"));
        String iconEntry = "";
        Path icns = macIcon();
        if (icns != null) {
            Files.copy(icns, resources.resolve("icon.icns"), StandardCopyOption.REPLACE_EXISTING);
            iconEntry = "  <key>CFBundleIconFile</key><string>icon</string>\n";
        }
        Files.writeString(contents.resolve("Info.plist"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
                <plist version="1.0">
                <dict>
                  <key>CFBundleName</key><string>%s</string>
                  <key>CFBundleDisplayName</key><string>%s</string>
                  <key>CFBundleIdentifier</key><string>com.zyneonstudios.nexapp.skineditor</string>
                  <key>CFBundleExecutable</key><string>nex-skin-editor</string>
                  <key>CFBundlePackageType</key><string>APPL</string>
                  <key>CFBundleShortVersionString</key><string>1.0</string>
                %s</dict>
                </plist>
                """.formatted(NAME, NAME, iconEntry), StandardCharsets.UTF_8);
    }

    /**
     * @return the icon of the NEX App bundle this launcher is in, {@code null} if there is none
     */
    private Path macIcon() {
        Path program = Path.of(command.getFirst()).toAbsolutePath();
        Path contents = program.getParent() == null ? null : program.getParent().getParent();
        if (contents == null || !Files.isDirectory(contents.resolve("Resources"))) {
            return null;
        }
        try (Stream<Path> files = Files.list(contents.resolve("Resources"))) {
            return files.filter(path -> path.getFileName().toString().endsWith(".icns")).findFirst().orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Copies an icon of the app out of its resources, shortcuts need a file.
     *
     * @param name the name of the resource
     * @return the copied icon
     * @throws IOException if it can't be copied
     */
    private Path extractIcon(String name) throws IOException {
        Path target = Files.createDirectories(dataDirectory).resolve("skin-editor-" + name);
        try (InputStream icon = DesktopShortcuts.class.getResourceAsStream("/" + name)) {
            if (icon == null) {
                throw new IOException("The icon " + name + " is missing");
            }
            Files.copy(icon, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return target.toAbsolutePath();
    }

    /**
     * Quotes arguments for the {@code Arguments} of a Windows shortcut.
     *
     * @param arguments the arguments
     * @return the arguments as one line
     */
    static String windowsArguments(List<String> arguments) {
        List<String> quoted = new ArrayList<>();
        for (String argument : arguments) {
            if (!argument.isEmpty() && argument.chars().noneMatch(c -> c == ' ' || c == '\t' || c == '"')) {
                quoted.add(argument);
            } else {
                quoted.add("\"" + argument.replace("\\\"", "\\\\\"").replace("\"", "\\\"") + "\"");
            }
        }
        return String.join(" ", quoted);
    }

    /**
     * Quotes a command for the {@code Exec} key of a desktop entry.
     *
     * @param command the program and its arguments
     * @return the command as the desktop entry specification wants it
     */
    static String desktopExec(List<String> command) {
        List<String> quoted = new ArrayList<>();
        for (String argument : command) {
            String escaped = argument.replace("\\", "\\\\\\\\").replace("\"", "\\\\\"")
                    .replace("`", "\\\\`").replace("$", "\\\\$").replace("%", "%%");
            quoted.add("\"" + escaped + "\"");
        }
        return String.join(" ", quoted);
    }

    /**
     * Quotes a command for {@code /bin/sh}.
     *
     * @param command the program and its arguments
     * @return the command, each part in single quotes
     */
    static String shellCommand(List<String> command) {
        List<String> quoted = new ArrayList<>();
        for (String argument : command) {
            quoted.add("'" + argument.replace("'", "'\\''") + "'");
        }
        return String.join(" ", quoted);
    }

    /**
     * Runs a helper program and waits for it.
     *
     * @param command the program and its arguments
     * @throws IOException if it can't be started, takes too long or fails
     */
    private static void run(List<String> command) throws IOException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        try {
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException(command.getFirst() + " took too long");
            }
            if (process.exitValue() != 0) {
                throw new IOException(command.getFirst() + " failed: " + output.strip());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted", e);
        }
    }

    /**
     * @param command a helper program and its arguments
     * @return what it printed, {@code null} if it is missing or failed
     */
    private static String output(List<String> command) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS) || process.exitValue() != 0) {
                return null;
            }
            return output;
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /**
     * @param directory a folder to delete with everything in it, links are deleted, not followed
     * @throws IOException if a file can't be deleted
     */
    private static void deleteTree(Path directory) throws IOException {
        try (Stream<Path> files = Files.walk(directory)) {
            for (Path file : files.sorted((a, b) -> b.getNameCount() - a.getNameCount()).toList()) {
                Files.delete(file);
            }
        }
    }
}

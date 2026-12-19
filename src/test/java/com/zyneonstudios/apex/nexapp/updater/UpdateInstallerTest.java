package com.zyneonstudios.apex.nexapp.updater;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Checks the package manager and terminal commands of deb and rpm updates. */
class UpdateInstallerTest {

    /** A package file. */
    private static final Path FILE = Path.of("/tmp/update.pkg").toAbsolutePath();

    /** deb packages prefer apt-get and fall back to dpkg. */
    @Test
    void installsDebPackages() throws IOException {
        assertEquals(List.of("/usr/bin/env", "DEBIAN_FRONTEND=noninteractive", "/usr/bin/apt-get", "install", "-y", FILE.toString()),
                UpdateInstaller.packageCommand(UpdatePackage.DEB, FILE, finder("env", "apt-get", "dpkg")));
        assertEquals(List.of("/usr/bin/dpkg", "-i", FILE.toString()),
                UpdateInstaller.packageCommand(UpdatePackage.DEB, FILE, finder("env", "dpkg")));
    }

    /** rpm packages prefer dnf, then zypper, then rpm. */
    @Test
    void installsRpmPackages() throws IOException {
        assertEquals(List.of("/usr/bin/dnf", "install", "-y", FILE.toString()),
                UpdateInstaller.packageCommand(UpdatePackage.RPM, FILE, finder("dnf", "zypper", "rpm")));
        assertEquals(List.of("/usr/bin/zypper", "--non-interactive", "install", "--allow-unsigned-rpm", FILE.toString()),
                UpdateInstaller.packageCommand(UpdatePackage.RPM, FILE, finder("zypper", "rpm")));
        assertEquals(List.of("/usr/bin/rpm", "-U", "--replacepkgs", FILE.toString()),
                UpdateInstaller.packageCommand(UpdatePackage.RPM, FILE, finder("rpm")));
    }

    /** Without a package manager the update can't be installed. */
    @Test
    void failsWithoutPackageManager() {
        assertThrows(IOException.class, () -> UpdateInstaller.packageCommand(UpdatePackage.DEB, FILE, finder()));
        assertThrows(IOException.class, () -> UpdateInstaller.packageCommand(UpdatePackage.RPM, FILE, finder("apt-get")));
    }

    /** The first known terminal runs the program, with the option it needs to run a command. */
    @Test
    void findsTerminal() {
        List<String> program = List.of("/bin/sh", "install.sh", "install.status");
        assertEquals(List.of("/usr/bin/gnome-terminal", "--", "/bin/sh", "install.sh", "install.status"),
                UpdateInstaller.terminalCommand(finder("xterm", "gnome-terminal"), program));
        assertEquals(List.of("/usr/bin/xterm", "-e", "/bin/sh", "install.sh", "install.status"),
                UpdateInstaller.terminalCommand(finder("xterm"), program));
        assertEquals(List.of("/usr/bin/kitty", "/bin/sh", "install.sh", "install.status"),
                UpdateInstaller.terminalCommand(finder("kitty"), program));
        assertNull(UpdateInstaller.terminalCommand(finder(), program));
    }

    /**
     * @param programs the programs that exist
     * @return a finder that knows only these programs, all in {@code /usr/bin}
     */
    private static UpdateInstaller.CommandFinder finder(String... programs) {
        Set<String> known = Set.of(programs);
        return name -> known.contains(name) ? Path.of("/usr/bin", name) : null;
    }
}

package com.zyneonstudios.apex.nexapp.updater;

import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks how the package of an installation is detected. */
class UpdatePackageTest {

    /** The folder deb and rpm packages install to. */
    private static final Path OPT = Path.of("/opt/nex-app");

    /** The launcher of a deb or rpm installation. */
    private static final Path PACKAGED = Path.of("/opt/nex-app/bin/NEX App");

    /** Native Linux installations are told apart by AppImage, Flatpak, package folder and dpkg. */
    @Test
    void detectsLinuxPackages() {
        assertEquals(UpdatePackage.APPIMAGE, detect(PACKAGED, "/home/user/NEX.AppImage", null, true));
        assertEquals(UpdatePackage.FLATPAK, detect(PACKAGED, null, "com.zyneonstudios.nexapp", true));
        assertEquals(UpdatePackage.DEB, detect(PACKAGED, null, null, true));
        assertEquals(UpdatePackage.RPM, detect(PACKAGED, null, null, false));
        assertEquals(UpdatePackage.TAR, detect(Path.of("/home/user/nex-app/bin/NEX App"), "", "", false));
    }

    /** Windows, macOS, jars and development builds each have their own package. */
    @Test
    void detectsOtherInstallations() {
        Path executable = Path.of("app");
        assertEquals(UpdatePackage.WINDOWS_INSTALLER, UpdatePackage.detect(Updater.Installation.NATIVE, OperatingSystem.WINDOWS, executable, null, null, OPT, false));
        assertEquals(UpdatePackage.MAC_APP, UpdatePackage.detect(Updater.Installation.NATIVE, OperatingSystem.MACOS, executable, null, null, OPT, false));
        assertEquals(UpdatePackage.JAR, UpdatePackage.detect(Updater.Installation.JAR, OperatingSystem.LINUX, executable, null, null, OPT, false));
        assertEquals(UpdatePackage.NONE, UpdatePackage.detect(Updater.Installation.DEVELOPMENT, OperatingSystem.WINDOWS, null, null, null, OPT, false));
    }

    /** Flatpak and development builds are not updated by NEX App itself. */
    @Test
    void knowsWhichPackagesUpdateThemselves() {
        assertTrue(UpdatePackage.DEB.automatic());
        assertTrue(UpdatePackage.APPIMAGE.automatic());
        assertTrue(UpdatePackage.JAR.automatic());
        assertFalse(UpdatePackage.FLATPAK.automatic());
        assertFalse(UpdatePackage.NONE.automatic());
    }

    /**
     * @param executable the launcher
     * @param appImage   the {@code APPIMAGE} variable
     * @param flatpakId  the {@code FLATPAK_ID} variable
     * @param dpkg       {@code true} if dpkg knows the package
     * @return the detected package of a native Linux installation
     */
    private static UpdatePackage detect(Path executable, String appImage, String flatpakId, boolean dpkg) {
        return UpdatePackage.detect(Updater.Installation.NATIVE, OperatingSystem.LINUX, executable, appImage, flatpakId, OPT, dpkg);
    }
}

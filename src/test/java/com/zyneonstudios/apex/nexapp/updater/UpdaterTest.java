package com.zyneonstudios.apex.nexapp.updater;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Checks the download keys and file names of updates. */
class UpdaterTest {

    /** Native packages prefer their architecture, arm64 Windows and macOS fall back to amd64, Linux doesn't. */
    @Test
    void listsDownloadKeys() {
        assertEquals(List.of("exe-amd64", "msi-amd64"), Updater.downloadKeys(UpdatePackage.WINDOWS_INSTALLER, "amd64", false));
        assertEquals(List.of("exe-arm64", "exe-amd64", "msi-arm64", "msi-amd64"), Updater.downloadKeys(UpdatePackage.WINDOWS_INSTALLER, "arm64", false));
        assertEquals(List.of("dmg-arm64", "dmg-amd64"), Updater.downloadKeys(UpdatePackage.MAC_APP, "arm64", false));
        assertEquals(List.of("deb-arm64"), Updater.downloadKeys(UpdatePackage.DEB, "arm64", true));
        assertEquals(List.of("appimage-amd64"), Updater.downloadKeys(UpdatePackage.APPIMAGE, "amd64", true));
        assertEquals(List.of("flatpak-amd64"), Updater.downloadKeys(UpdatePackage.FLATPAK, "amd64", true));
        assertEquals(List.of("jar"), Updater.downloadKeys(UpdatePackage.JAR, "arm64", true));
        assertEquals(List.of(), Updater.downloadKeys(UpdatePackage.NONE, "amd64", false));
    }

    /** Downloads keep their release name unless it could escape the update folder. */
    @Test
    void namesDownloads() {
        assertEquals("NEX-App-2025.1-amd64.deb", Updater.fileName(URI.create("https://github.com/a/b/releases/download/v1/NEX-App-2025.1-amd64.deb")));
        assertEquals("update.bin", Updater.fileName(URI.create("https://example.com/files/.hidden")));
        assertEquals("update.bin", Updater.fileName(URI.create("https://example.com/files/a%20b.deb")));
        assertEquals("update.bin", Updater.fileName(URI.create("https://example.com/")));
    }
}

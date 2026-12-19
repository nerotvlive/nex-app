package com.zyneonstudios.apex.nexapp.updater;

import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;

import java.nio.file.Path;

/**
 * The kind of package the running NEX App was installed from. It decides which download of a release fits and how an
 * update is installed.
 */
public enum UpdatePackage {

    /** The Windows installer ({@code .exe}, older releases {@code .msi}), it installs and restarts the app itself. */
    WINDOWS_INSTALLER("exe", Method.INSTALLER),

    /** A {@code .deb} package, installed with root rights through the package manager. */
    DEB("deb", Method.PACKAGE),

    /** A {@code .rpm} package, installed with root rights through the package manager. */
    RPM("rpm", Method.PACKAGE),

    /** An AppImage, the file replaces itself. */
    APPIMAGE("appimage", Method.REPLACE),

    /** The extracted {@code .tar.gz} on Linux, its folder is replaced. */
    TAR("tar", Method.REPLACE),

    /** The app bundle on macOS, replaced from the {@code .dmg}. */
    MAC_APP("dmg", Method.REPLACE),

    /** The platform independent jar, replaced by the new jar. */
    JAR("jar", Method.REPLACE),

    /** A Flatpak, it has no automatic update yet: the download opens in the browser. */
    FLATPAK("flatpak", Method.FLATPAK),

    /** A development build or an unknown system, there is nothing to update. */
    NONE("", Method.NONE);

    /** How an update of a package is installed, the interface shows it to the user. */
    public enum Method {

        /** An installer runs and starts the new version itself. */
        INSTALLER,

        /** The package manager installs it with root rights, the system asks for the password. */
        PACKAGE,

        /** The app replaces its own files and starts again. */
        REPLACE,

        /** A Flatpak without automatic update, the download opens in the browser. */
        FLATPAK,

        /** Nothing to update. */
        NONE
    }

    /** The package type in the download keys of {@code updater.json}, for example {@code deb} in {@code deb-amd64}. */
    private final String type;

    /** How an update is installed. */
    private final Method method;

    /**
     * Creates a package kind.
     *
     * @param type   the package type in the download keys
     * @param method how an update is installed
     */
    UpdatePackage(String type, Method method) {
        this.type = type;
        this.method = method;
    }

    /**
     * @return the package type in the download keys of {@code updater.json}, empty for {@link #NONE}
     */
    public String type() {
        return type;
    }

    /**
     * @return how an update is installed
     */
    public Method method() {
        return method;
    }

    /**
     * @return {@code true} if NEX App downloads and installs updates of this package itself
     */
    public boolean automatic() {
        return method == Method.INSTALLER || method == Method.PACKAGE || method == Method.REPLACE;
    }

    /**
     * Finds out which package the running NEX App comes from.
     *
     * @param installation how NEX App was started
     * @param system       the operating system
     * @param executable   the launcher or jar of the installation, {@code null} for development builds
     * @param appImage     the value of {@code APPIMAGE}, {@code null} outside an AppImage
     * @param flatpakId    the value of {@code FLATPAK_ID}, {@code null} outside a Flatpak
     * @param linuxPackage the folder deb and rpm packages install to, for example {@code /opt/nex-app}
     * @param dpkgOwned    {@code true} if dpkg knows the installation, then it came from a {@code .deb}
     * @return the package
     */
    public static UpdatePackage detect(Updater.Installation installation, OperatingSystem system, Path executable,
                                       String appImage, String flatpakId, Path linuxPackage, boolean dpkgOwned) {
        return switch (installation) {
            case DEVELOPMENT -> NONE;
            case JAR -> JAR;
            case NATIVE -> switch (system) {
                case WINDOWS -> WINDOWS_INSTALLER;
                case MACOS -> MAC_APP;
                case LINUX -> {
                    if (appImage != null && !appImage.isBlank()) yield APPIMAGE;
                    if (flatpakId != null && !flatpakId.isBlank()) yield FLATPAK;
                    if (executable != null && executable.startsWith(linuxPackage)) yield dpkgOwned ? DEB : RPM;
                    yield TAR;
                }
                case OTHER -> NONE;
            };
        };
    }
}

package com.zyneonstudios.apex.nexapp.minecraft;

import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;

import java.util.Locale;

/**
 * Describes the running system the way version files, native libraries and Java downloads name it.
 */
final class Platform {

    /** The architecture of the JVM. */
    private static final String ARCH = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);

    /** Only static methods. */
    private Platform() {
    }

    /**
     * @return the system name used by the rules of version files: {@code windows}, {@code osx} or {@code linux}
     */
    static String osName() {
        return switch (OperatingSystem.current()) {
            case WINDOWS -> "windows";
            case MACOS -> "osx";
            default -> "linux";
        };
    }

    /**
     * @return the system name used by the classifiers of LWJGL 3 natives: {@code windows}, {@code macos} or {@code linux}
     */
    static String nativesOsName() {
        return OperatingSystem.isMacOS() ? "macos" : osName();
    }

    /**
     * @return {@code true} on 64 bit ARM
     */
    static boolean isArm64() {
        return ARCH.equals("aarch64") || ARCH.equals("arm64");
    }

    /**
     * @return {@code true} on 32 bit x86
     */
    static boolean isX86() {
        return ARCH.equals("x86") || ARCH.matches("i[3-6]86");
    }

    /**
     * @return the architecture used by the rules of version files
     */
    static String ruleArch() {
        return isX86() ? "x86" : isArm64() ? "arm64" : "x86_64";
    }

    /**
     * @return {@code 32} or {@code 64}, which replaces {@code ${arch}} in the native classifiers of old versions
     */
    static String bitness() {
        return isX86() ? "32" : "64";
    }

    /**
     * @return the suffix of the LWJGL 3 natives classifier for this architecture
     */
    static String nativesArchSuffix() {
        return isArm64() ? "-arm64" : isX86() ? "-x86" : "";
    }

    /**
     * @return the operating system name of the Azul metadata API, {@code linux-glibc} on Linux
     */
    static String javaOs() {
        return switch (OperatingSystem.current()) {
            case WINDOWS -> "windows";
            case MACOS -> "macos";
            default -> "linux-glibc";
        };
    }

    /**
     * @param x64 {@code true} for the x64 build on an ARM system (emulated)
     * @return the architecture name of the Azul metadata API
     */
    static String javaArch(boolean x64) {
        if (x64) return "x64";
        return isArm64() ? "aarch64" : isX86() ? "i686" : "x64";
    }

    /**
     * @param x64 {@code true} for the x64 build on an ARM system (emulated)
     * @return the architecture part of the runtime directory name, the same as in older versions
     */
    static String javaArchDirectory(boolean x64) {
        if (x64) return "x64";
        return isArm64() ? "aarch64" : isX86() ? "x86" : "x64";
    }

    /** @return {@code true} if x64 programs run here through emulation */
    static boolean canEmulateX64() {
        return isArm64() && (OperatingSystem.isWindows() || OperatingSystem.isMacOS());
    }
}

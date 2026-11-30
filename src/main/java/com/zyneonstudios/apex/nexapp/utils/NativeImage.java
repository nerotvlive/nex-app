package com.zyneonstudios.apex.nexapp.utils;

import java.nio.file.Path;

/**
 * Information about running as a GraalVM native image.
 * <p>
 * A native image is a closed world: classes can't be loaded at run time, so features like the module system are only
 * available on the JVM.
 */
public final class NativeImage {

    private NativeImage() {
    }

    /**
     * @return {@code true} if NEX App runs as a native executable built with GraalVM native-image
     */
    public static boolean isNative() {
        return "runtime".equals(System.getProperty("org.graalvm.nativeimage.imagecode"));
    }

    /**
     * @return the path of the running native executable, {@code null} on the JVM or if it is unknown
     */
    public static Path executable() {
        if (!isNative()) return null;
        return ProcessHandle.current().info().command().map(Path::of).orElse(null);
    }
}

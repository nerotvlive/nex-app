package com.zyneonstudios.apex.nexapp.window;

import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import static java.lang.foreign.ValueLayout.*;
import java.nio.file.*;
import java.util.List;

public class ScreenSize {

    static final Linker LINKER = Linker.nativeLinker();

    public static int[] mainScreenSize() throws Throwable {
        if (OperatingSystem.isWindows()) return windows();
        if (OperatingSystem.isMacOS()) return mac();
        if (System.getenv("DISPLAY") != null) {
            try { return x11(); } catch (Throwable ignored) { }
        }
        return drm();
    }

    static MethodHandle fn(SymbolLookup lib, String name, FunctionDescriptor fd) {
        return LINKER.downcallHandle(lib.find(name).orElseThrow(), fd);
    }

    static int[] windows() throws Throwable {
        var user32 = SymbolLookup.libraryLookup("user32", Arena.global());
        var gsm = fn(user32, "GetSystemMetrics", FunctionDescriptor.of(JAVA_INT, JAVA_INT));
        return new int[]{ (int) gsm.invoke(0), (int) gsm.invoke(1) };
    }

    static int[] mac() throws Throwable {
        var cg = SymbolLookup.libraryLookup(
            "/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics", Arena.global());
        var mainId = fn(cg, "CGMainDisplayID", FunctionDescriptor.of(JAVA_INT));
        var wide   = fn(cg, "CGDisplayPixelsWide", FunctionDescriptor.of(JAVA_LONG, JAVA_INT));
        var high   = fn(cg, "CGDisplayPixelsHigh", FunctionDescriptor.of(JAVA_LONG, JAVA_INT));
        int id = (int) mainId.invoke();
        return new int[]{ (int) (long) wide.invoke(id), (int) (long) high.invoke(id) };
    }

    static int[] x11() throws Throwable {
        var x = SymbolLookup.libraryLookup("libX11.so.6", Arena.global());
        var open   = fn(x, "XOpenDisplay",   FunctionDescriptor.of(ADDRESS, ADDRESS));
        var defScr = fn(x, "XDefaultScreen", FunctionDescriptor.of(JAVA_INT, ADDRESS));
        var width  = fn(x, "XDisplayWidth",  FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT));
        var height = fn(x, "XDisplayHeight", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT));
        var close  = fn(x, "XCloseDisplay",  FunctionDescriptor.of(JAVA_INT, ADDRESS));

        MemorySegment dpy = (MemorySegment) open.invoke(MemorySegment.NULL);
        if (dpy.equals(MemorySegment.NULL)) throw new IllegalStateException("Kein X-Display");
        try {
            int scr = (int) defScr.invoke(dpy);
            return new int[]{ (int) width.invoke(dpy, scr), (int) height.invoke(dpy, scr) };
        } finally {
            close.invoke(dpy);
        }
    }

    static int[] drm() throws Exception {
        int bestW = 0, bestH = 0;
        try (var dirs = Files.newDirectoryStream(Path.of("/sys/class/drm"), "card*-*")) {
            for (Path p : dirs) {
                Path status = p.resolve("status"), modes = p.resolve("modes");
                if (!Files.isReadable(status) || !Files.isReadable(modes)) continue;
                if (!Files.readString(status).trim().equals("connected")) continue;

                List<String> m = Files.readAllLines(modes);
                if (m.isEmpty()) continue;
                String[] wh = m.get(0).split("x");
                int w = Integer.parseInt(wh[0]);
                int h = Integer.parseInt(wh[1].replaceAll("\\D.*", "")); // "1080i" → 1080
                if ((long) w * h > (long) bestW * bestH) { bestW = w; bestH = h; }
            }
        }
        if (bestW == 0) throw new IllegalStateException("Kein Monitor gefunden");
        return new int[]{ bestW, bestH };
    }
}
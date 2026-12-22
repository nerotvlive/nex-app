package com.zyneonstudios.apex.nexapp.window;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SegmentAllocator;
import java.lang.foreign.StructLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/**
 * Reads and moves the mouse pointer of the operating system, for playful animations that hand the pointer back at
 * another place. Works on Windows (user32) and macOS (CoreGraphics); Wayland doesn't let apps move the pointer, there
 * every call reports that it isn't supported.
 */
final class NativePointer {

    /** The logger of the pointer access. */
    private static final Logger LOGGER = Logger.get("Pointer");
    /** The Windows {@code POINT} struct: two 32 bit integers. */
    private static final StructLayout POINT = MemoryLayout.structLayout(JAVA_INT.withName("x"), JAVA_INT.withName("y"));
    /** The macOS {@code CGPoint} struct: two doubles. */
    private static final StructLayout CG_POINT = MemoryLayout.structLayout(JAVA_DOUBLE.withName("x"), JAVA_DOUBLE.withName("y"));
    /** {@code DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2}: the calls use physical pixels on every monitor. */
    private static final long PER_MONITOR_AWARE_V2 = -4;

    /** The native functions, {@code null} where the system has none. */
    private static Functions functions;
    /** Whether {@link #functions} was looked up already. */
    private static boolean loaded;

    /**
     * The native functions of the current system.
     *
     * @param getCursor     reads the pointer position
     * @param setCursor     moves the pointer
     * @param dpiContext    switches the DPI awareness of the thread on Windows, {@code null} elsewhere
     * @param createEvent   creates an empty event to read the pointer position on macOS, {@code null} elsewhere
     * @param release       releases a Core Foundation object on macOS, {@code null} elsewhere
     * @param associate     reconnects mouse and pointer after moving it on macOS, {@code null} elsewhere
     */
    private record Functions(MethodHandle getCursor, MethodHandle setCursor, MethodHandle dpiContext, MethodHandle createEvent, MethodHandle release, MethodHandle associate) {
    }

    /** Not instantiable. */
    private NativePointer() {
    }

    /**
     * @return the native functions, looked up on first use, {@code null} if the system has none
     */
    private static synchronized Functions functions() {
        if (loaded) return functions;
        loaded = true;
        try {
            Linker linker = Linker.nativeLinker();
            Arena arena = Arena.global();
            if (OperatingSystem.isWindows()) {
                SymbolLookup user32 = SymbolLookup.libraryLookup("user32.dll", arena);
                functions = new Functions(
                        linker.downcallHandle(user32.find("GetCursorPos").orElseThrow(), FunctionDescriptor.of(JAVA_INT, ADDRESS)),
                        linker.downcallHandle(user32.find("SetCursorPos").orElseThrow(), FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT)),
                        user32.find("SetThreadDpiAwarenessContext").map(symbol -> linker.downcallHandle(symbol, FunctionDescriptor.of(ADDRESS, ADDRESS))).orElse(null),
                        null, null, null);
            } else if (OperatingSystem.isMacOS()) {
                SymbolLookup graphics = SymbolLookup.libraryLookup("/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics", arena);
                SymbolLookup foundation = SymbolLookup.libraryLookup("/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation", arena);
                functions = new Functions(
                        linker.downcallHandle(graphics.find("CGEventGetLocation").orElseThrow(), FunctionDescriptor.of(CG_POINT, ADDRESS)),
                        linker.downcallHandle(graphics.find("CGWarpMouseCursorPosition").orElseThrow(), FunctionDescriptor.of(JAVA_INT, CG_POINT)),
                        null,
                        linker.downcallHandle(graphics.find("CGEventCreate").orElseThrow(), FunctionDescriptor.of(ADDRESS, ADDRESS)),
                        linker.downcallHandle(foundation.find("CFRelease").orElseThrow(), FunctionDescriptor.ofVoid(ADDRESS)),
                        linker.downcallHandle(graphics.find("CGAssociateMouseAndMouseCursorPosition").orElseThrow(), FunctionDescriptor.of(JAVA_INT, JAVA_INT)));
            }
        } catch (Throwable e) {
            LOGGER.warn("Moving the mouse pointer is not available: " + e.getMessage());
            functions = null;
        }
        return functions;
    }

    /**
     * @return the pointer position as JSON {@code {"x":..,"y":..,"physical":..}}: physical pixels on Windows (the CSS
     * pixel ratio applies) and points on macOS, or {@code null} where it can't be read
     */
    static String position() {
        Functions calls = functions();
        if (calls == null) return "null";
        try (Arena arena = Arena.ofConfined()) {
            if (OperatingSystem.isWindows()) {
                MemorySegment previous = enterPerMonitor(calls);
                try {
                    MemorySegment point = arena.allocate(POINT);
                    if ((int) calls.getCursor().invokeExact(point) == 0) return "null";
                    return "{\"x\":" + point.get(JAVA_INT, 0) + ",\"y\":" + point.get(JAVA_INT, 4) + ",\"physical\":true}";
                } finally {
                    leave(calls, previous);
                }
            }
            MemorySegment event = (MemorySegment) calls.createEvent().invokeExact(MemorySegment.NULL);
            try {
                MemorySegment point = (MemorySegment) calls.getCursor().invokeExact((SegmentAllocator) arena, event);
                return "{\"x\":" + point.get(JAVA_DOUBLE, 0) + ",\"y\":" + point.get(JAVA_DOUBLE, 8) + ",\"physical\":false}";
            } finally {
                calls.release().invokeExact(event);
            }
        } catch (Throwable e) {
            LOGGER.debug("Could not read the mouse pointer: " + e.getMessage());
            return "null";
        }
    }

    /**
     * Moves the pointer.
     *
     * @param x the horizontal position, in the units of {@link #position()}
     * @param y the vertical position
     * @return {@code true} if the pointer was moved
     */
    static boolean move(double x, double y) {
        Functions calls = functions();
        if (calls == null) return false;
        try (Arena arena = Arena.ofConfined()) {
            if (OperatingSystem.isWindows()) {
                MemorySegment previous = enterPerMonitor(calls);
                try {
                    return (int) calls.setCursor().invokeExact((int) Math.round(x), (int) Math.round(y)) != 0;
                } finally {
                    leave(calls, previous);
                }
            }
            MemorySegment point = arena.allocate(CG_POINT);
            point.set(JAVA_DOUBLE, 0, x);
            point.set(JAVA_DOUBLE, 8, y);
            int result = (int) calls.setCursor().invokeExact(point);
            int associated = (int) calls.associate().invokeExact(1);
            return result == 0 && associated == 0;
        } catch (Throwable e) {
            LOGGER.debug("Could not move the mouse pointer: " + e.getMessage());
            return false;
        }
    }

    /**
     * Lets the current thread use physical pixels on every monitor.
     *
     * @return the previous DPI awareness context, {@code null} if it couldn't be changed
     * @param calls the native functions
     * @throws Throwable if a native call fails
     */
    private static MemorySegment enterPerMonitor(Functions calls) throws Throwable {
        if (calls.dpiContext() == null) return null;
        return (MemorySegment) calls.dpiContext().invokeExact(MemorySegment.ofAddress(PER_MONITOR_AWARE_V2));
    }

    /**
     * Restores the DPI awareness context of the thread.
     *
     * @param previous the context returned by {@link #enterPerMonitor(Functions)}
     * @param calls the native functions
     * @throws Throwable if a native call fails
     */
    private static void leave(Functions calls, MemorySegment previous) throws Throwable {
        if (calls.dpiContext() == null || previous == null || previous.address() == 0) return;
        MemorySegment restored = (MemorySegment) calls.dpiContext().invokeExact(previous);
        if (restored.address() == 0) LOGGER.debug("Could not restore the DPI awareness of the thread");
    }
}

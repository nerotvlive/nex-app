package com.zyneonstudios.apex.nexapp.window;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import io.avaje.webview.Webview;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.util.HexFormat;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import java.lang.reflect.Field;

/** Configures the embedded browser's default shortcuts before the first app page loads. */
final class BrowserShortcuts {
    /** Reports runtimes that cannot apply native WebView2 settings. */
    private static final Logger LOGGER = Logger.get("Window");

    /** Cancels browser actions while still delivering the events to app controls and the skin editor. */
    private static final String DOCUMENT_SCRIPT = """
            window.addEventListener('keydown', event => {
                if (event.isComposing || event.getModifierState('AltGraph')) return;
                const key = event.key.toLowerCase();
                const command = event.ctrlKey || event.metaKey;
                const browserKey = ['f3', 'f5', 'f7', 'f12', 'browserrefresh'].includes(key);
                const pageCommand = command && !event.altKey && ['r', 'f', 'p', '+', '=', '-', '0'].includes(key);
                const keypadZoom = command && !event.altKey && ['NumpadAdd', 'NumpadSubtract', 'Numpad0'].includes(event.code);
                const inspect = (event.ctrlKey && event.shiftKey && !event.altKey || event.metaKey && event.altKey)
                    && ['i', 'j', 'c'].includes(key);
                if (browserKey || pageCommand || keypadZoom || inspect || (event.metaKey && event.altKey && key === 'r'))
                    event.preventDefault();
            }, true);
            window.addEventListener('wheel', event => {
                if (event.ctrlKey || event.metaKey) event.preventDefault();
            }, {capture: true, passive: false});
            """;

    /** ICoreWebView2Settings3 IID fdb5ab74-af33-4854-84f0-0a631deb5eba in Windows GUID byte order. */
    private static final byte[] SETTINGS3_IID = HexFormat.of().parseHex("74abb5fd33af544884f00a631deb5eba");

    /** Utility class. */
    private BrowserShortcuts() {}

    /** Disables browser accelerators on the window's owning thread before navigating to the app. */
    static void disable(Webview view) {
        view.setInitScript(DOCUMENT_SCRIPT);
        if (!OperatingSystem.isWindows()) return;
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment core = corePointer(view);
            MemorySegment result = arena.allocate(ADDRESS);
            check((int) method(core, 3, ADDRESS).invokeExact(core, result), "get_Settings");
            MemorySegment settings = result.get(ADDRESS, 0);
            try {
                check((int) method(settings, 18, JAVA_INT).invokeExact(settings, 0), "put_IsZoomControlEnabled");
                MemorySegment iid = arena.allocate(SETTINGS3_IID.length, 4);
                iid.copyFrom(MemorySegment.ofArray(SETTINGS3_IID));
                check((int) method(settings, 0, ADDRESS, ADDRESS).invokeExact(settings, iid, result), "QueryInterface(Settings3)");
                MemorySegment settings3 = result.get(ADDRESS, 0);
                try {
                    check((int) method(settings3, 24, JAVA_INT).invokeExact(settings3, 0), "put_AreBrowserAcceleratorKeysEnabled");
                } finally {
                    release(settings3);
                }
            } finally {
                release(settings);
            }
        } catch (Throwable e) {
            if (e instanceof Error error) throw error;
            LOGGER.warn("Could not disable native WebView2 shortcuts: " + e);
        }
    }

    /** Borrows the ICoreWebView2 pointer from jauri-webview 0.34, which exposes only the HWND publicly. */
    private static MemorySegment corePointer(Webview view) throws ReflectiveOperationException {
        Field wrapper = view.getClass().getDeclaredField("webView2");
        wrapper.setAccessible(true);
        Field pointer = wrapper.getType().getDeclaredField("ptr");
        pointer.setAccessible(true);
        return (MemorySegment) pointer.get(wrapper.get(view));
    }

    /** Resolves a WebView2 COM method with the interface pointer as its first argument. */
    private static MethodHandle method(MemorySegment object, int slot, MemoryLayout... arguments) {
        MemorySegment table = object.reinterpret(ADDRESS.byteSize()).get(ADDRESS, 0);
        MemorySegment entry = table.reinterpret((slot + 1) * ADDRESS.byteSize()).getAtIndex(ADDRESS, slot);
        FunctionDescriptor signature = FunctionDescriptor.of(JAVA_INT, ADDRESS).appendArgumentLayouts(arguments);
        return Linker.nativeLinker().downcallHandle(entry, signature);
    }

    /** Releases one reference acquired by get_Settings or QueryInterface. */
    private static void release(MemorySegment object) throws Throwable {
        int _ = (int) method(object, 2).invokeExact(object);
    }

    /** Reports COM failures before dereferencing an output pointer. */
    private static void check(int status, String operation) {
        if (status < 0) throw new IllegalStateException("%s failed (HRESULT 0x%08x)".formatted(operation, status));
    }
}

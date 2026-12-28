package com.zyneonstudios.apex.nexapp.window;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/**
 * Tells the user on Windows that the Microsoft Edge WebView2 Runtime is missing, instead of quitting without a word:
 * a native message box ({@code MessageBoxW} of {@code user32}, no AWT) that offers to open the download page of
 * Microsoft in the browser ({@code ShellExecuteW} of {@code shell32}; the helper of the webview library didn't open it
 * while the app quits). Nothing is downloaded or installed by the app. Microsoft asks apps to check for the
 * runtime before they create a WebView2; it is part of Windows 11 and of nearly every Windows 10, but stripped down
 * systems, debloat tools, policies of schools and companies and the Windows Sandbox can lack it.
 */
final class MissingWebview {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Window");

    /** The download page of the WebView2 Runtime. */
    static final URI DOWNLOAD = URI.create("https://developer.microsoft.com/microsoft-edge/webview2/");

    /** {@code MB_YESNO}: the buttons Yes and No. */
    private static final int MB_YESNO = 0x4;

    /** {@code MB_ICONERROR}: the error icon. */
    private static final int MB_ICONERROR = 0x10;

    /** {@code MB_SETFOREGROUND}: the box comes to the front, there is no other window of the app. */
    private static final int MB_SETFOREGROUND = 0x10000;

    /** {@code IDYES}: the user chose Yes. */
    private static final int IDYES = 6;

    /** {@code SW_SHOWNORMAL}: the browser window is shown normally. */
    private static final int SW_SHOWNORMAL = 1;

    /**
     * How long the app waits after {@code ShellExecuteW} before it quits, in milliseconds: the shell may hand the
     * address to the browser on a thread of this process, which quitting at once would end.
     */
    private static final long OPEN_GRACE = 1_500;

    /** {@code COINIT_APARTMENTTHREADED | COINIT_DISABLE_OLE1DDE}, as Microsoft asks before {@code ShellExecuteW}. */
    private static final int COINIT = 0x2 | 0x4;

    /** {@code true} once the box was shown, every window that fails would show it otherwise. */
    private static final AtomicBoolean SHOWN = new AtomicBoolean();

    /**
     * A text of the message box.
     *
     * @param title   the title of the box
     * @param message the text of the box, a question that Yes answers with opening the download page
     */
    record Text(String title, String message) {
    }

    /** Not instantiable. */
    private MissingWebview() {
    }

    /**
     * @param error   what creating a window failed with
     * @param windows {@code true} on Windows
     * @return {@code true} if it failed because the WebView2 Runtime is missing
     */
    static boolean matches(Throwable error, boolean windows) {
        if (!windows) return false;
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof UnsatisfiedLinkError && String.valueOf(cause.getMessage()).contains("WebView2")) return true;
        }
        return false;
    }

    /**
     * @param locale the language of the system
     * @return the text of the box in that language (German, French), English otherwise
     */
    static Text text(Locale locale) {
        return switch (locale.getLanguage()) {
            case "de" -> new Text("NEX App kann nicht starten",
                    "NEX App braucht die Microsoft Edge WebView2 Runtime, um ihr Fenster anzuzeigen. Auf diesem PC ist sie nicht installiert.\n\n"
                            + "Möchtest du die Downloadseite von Microsoft öffnen? Installiere dort den „Evergreen Bootstrapper“ und starte NEX App danach neu.");
            case "fr" -> new Text("NEX App ne peut pas démarrer",
                    "NEX App a besoin de Microsoft Edge WebView2 Runtime pour afficher sa fenêtre, et il n’est pas installé sur ce PC.\n\n"
                            + "Voulez-vous ouvrir la page de téléchargement de Microsoft ? Installez-y « Evergreen Bootstrapper », puis relancez NEX App.");
            default -> new Text("NEX App can't start",
                    "NEX App needs the Microsoft Edge WebView2 Runtime to show its window, and it isn't installed on this PC.\n\n"
                            + "Do you want to open the download page of Microsoft? Install the \"Evergreen Bootstrapper\" there, then start NEX App again.");
        };
    }

    /**
     * Shows the message box once if creating a window failed because the WebView2 Runtime is missing, and opens the
     * download page if the user wants it. Errors are only logged, the app quits afterwards anyway.
     *
     * @param error what creating a window failed with
     */
    static void explainIfMissing(Throwable error) {
        if (!matches(error, OperatingSystem.isWindows()) || !SHOWN.compareAndSet(false, true)) return;
        LOGGER.error("The Microsoft Edge WebView2 Runtime is missing, asking to install it from " + DOWNLOAD);
        try {
            if (ask(text(Locale.getDefault())) && !open(DOWNLOAD)) LOGGER.error("Couldn't open " + DOWNLOAD);
        } catch (Throwable e) {
            LOGGER.error("Couldn't explain the missing WebView2 Runtime: " + e);
        }
    }

    /**
     * Opens an address in the default browser with {@code ShellExecuteW}, after COM was set up for the thread as
     * Microsoft asks (an already set up thread keeps its setup).
     *
     * @param address the address
     * @return {@code true} if Windows started opening it (a result above 32)
     * @throws Throwable if {@code shell32} or {@code ole32} can't be called
     */
    private static boolean open(URI address) throws Throwable {
        try (Arena arena = Arena.ofConfined()) {
            Linker linker = Linker.nativeLinker();
            SymbolLookup ole32 = SymbolLookup.libraryLookup("ole32.dll", arena);
            MethodHandle initialize = linker.downcallHandle(
                    ole32.find("CoInitializeEx").orElseThrow(() -> new UnsatisfiedLinkError("CoInitializeEx")),
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT));
            int com = (int) initialize.invokeExact(MemorySegment.NULL, COINIT);
            SymbolLookup shell32 = SymbolLookup.libraryLookup("shell32.dll", arena);
            MethodHandle execute = linker.downcallHandle(
                    shell32.find("ShellExecuteW").orElseThrow(() -> new UnsatisfiedLinkError("ShellExecuteW")),
                    FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_INT));
            MemorySegment verb = arena.allocateFrom("open", StandardCharsets.UTF_16LE);
            MemorySegment file = arena.allocateFrom(address.toString(), StandardCharsets.UTF_16LE);
            MemorySegment result = (MemorySegment) execute.invokeExact(MemorySegment.NULL, verb, file, MemorySegment.NULL, MemorySegment.NULL, SW_SHOWNORMAL);
            LOGGER.debug("CoInitializeEx answered " + com + ", ShellExecuteW " + result.address());
            if (result.address() <= 32) return false;
            Thread.sleep(OPEN_GRACE);
            return true;
        }
    }

    /**
     * Shows the native message box and waits for the answer.
     *
     * @param text the text
     * @return {@code true} if the user chose Yes
     * @throws Throwable if {@code user32} can't be called
     */
    private static boolean ask(Text text) throws Throwable {
        try (Arena arena = Arena.ofConfined()) {
            SymbolLookup user32 = SymbolLookup.libraryLookup("user32.dll", arena);
            MethodHandle messageBox = Linker.nativeLinker().downcallHandle(
                    user32.find("MessageBoxW").orElseThrow(() -> new UnsatisfiedLinkError("MessageBoxW")),
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, JAVA_INT));
            MemorySegment message = arena.allocateFrom(text.message(), StandardCharsets.UTF_16LE);
            MemorySegment title = arena.allocateFrom(text.title(), StandardCharsets.UTF_16LE);
            int answer = (int) messageBox.invokeExact(MemorySegment.NULL, message, title, MB_YESNO | MB_ICONERROR | MB_SETFOREGROUND);
            return answer == IDYES;
        }
    }
}

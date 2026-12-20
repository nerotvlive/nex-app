package com.zyneonstudios.apex.nexapp.shortcuts;

import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** Checks the skin editor shortcuts that can be checked on any system. */
class DesktopShortcutsTest {

    /** The home folder of the tests. */
    @TempDir
    Path home;

    /** The command a shortcut starts. */
    private static final List<String> COMMAND = List.of("/opt/nex app/bin/NEX App", "--skinEditor", "-p", "/home/a b/$x");

    /** Arguments are quoted for each kind of shortcut. */
    @Test
    void quotesCommands() {
        assertEquals("--skinEditor -p \"C:\\Users\\a b\"", DesktopShortcuts.windowsArguments(List.of("--skinEditor", "-p", "C:\\Users\\a b")));
        assertEquals("'/opt/nex app/x' 'it'\\''s'", DesktopShortcuts.shellCommand(List.of("/opt/nex app/x", "it's")));
        assertEquals("\"/opt/a b\" \"100%%\" \"\\\\$HOME\" \"\\\\\\\\\"", DesktopShortcuts.desktopExec(List.of("/opt/a b", "100%", "$HOME", "\\")));
    }

    /** Development builds and Flatpak have no command, they can't have shortcuts. */
    @Test
    void needsCommand() {
        DesktopShortcuts shortcuts = new DesktopShortcuts(OperatingSystem.LINUX, home, List.of(), home.resolve("data"));
        assertFalse(shortcuts.supported());
        assertFalse(shortcuts.exists(DesktopShortcuts.Place.START_MENU));
        assertThrows(IOException.class, () -> shortcuts.create(DesktopShortcuts.Place.START_MENU));
    }

    /**
     * Linux shortcuts are desktop entries in the application menu and on the desktop.
     *
     * @throws IOException if a shortcut can't be written
     */
    @Test
    void createsLinuxShortcuts() throws IOException {
        assumeFalse(OperatingSystem.isWindows());
        DesktopShortcuts shortcuts = new DesktopShortcuts(OperatingSystem.LINUX, home, COMMAND, home.resolve("data"));
        Path menu = shortcuts.file(DesktopShortcuts.Place.START_MENU);
        shortcuts.create(DesktopShortcuts.Place.START_MENU);
        assertTrue(shortcuts.exists(DesktopShortcuts.Place.START_MENU));
        String entry = Files.readString(menu);
        assertTrue(entry.contains("Exec=\"/opt/nex app/bin/NEX App\" \"--skinEditor\" \"-p\" \"/home/a b/\\\\$x\""), entry);
        assertTrue(entry.contains("Icon=" + home.resolve("data")));
        shortcuts.create(DesktopShortcuts.Place.DESKTOP);
        assertTrue(Files.isExecutable(shortcuts.file(DesktopShortcuts.Place.DESKTOP)));
        shortcuts.remove(DesktopShortcuts.Place.START_MENU);
        shortcuts.remove(DesktopShortcuts.Place.DESKTOP);
        assertFalse(shortcuts.exists(DesktopShortcuts.Place.START_MENU));
        assertFalse(shortcuts.exists(DesktopShortcuts.Place.DESKTOP));
    }

    /**
     * macOS shortcuts are an app bundle in the applications folder and a link to it on the desktop.
     *
     * @throws IOException if a shortcut can't be written
     */
    @Test
    void createsMacShortcuts() throws IOException {
        assumeFalse(OperatingSystem.isWindows());
        DesktopShortcuts shortcuts = new DesktopShortcuts(OperatingSystem.MACOS, home, COMMAND, home.resolve("data"));
        shortcuts.create(DesktopShortcuts.Place.DESKTOP);
        Path bundle = home.resolve("Applications").resolve(DesktopShortcuts.NAME + ".app");
        Path launcher = bundle.resolve("Contents/MacOS/nex-skin-editor");
        assertTrue(Files.isExecutable(launcher));
        assertTrue(Files.readString(launcher).contains("exec '/opt/nex app/bin/NEX App' '--skinEditor' '-p' '/home/a b/$x' \"$@\""));
        assertTrue(Files.readString(bundle.resolve("Contents/Info.plist")).contains("<string>nex-skin-editor</string>"));
        assertTrue(Files.isSymbolicLink(home.resolve("Desktop").resolve(DesktopShortcuts.NAME + ".app")));
        shortcuts.remove(DesktopShortcuts.Place.DESKTOP);
        assertTrue(Files.isDirectory(bundle));
        shortcuts.remove(DesktopShortcuts.Place.START_MENU);
        assertFalse(Files.exists(bundle));
    }
}

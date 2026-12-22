# Contributing to NEX App

NEX App is a desktop launcher for Minecraft: Java Edition. The skin library and editor also run in a browser.
We welcome bug reports, translations, documentation and code. If you have an idea and want to talk it through,
you can find us on [Discord](https://discord.com/invite/Q2AEWfesZW).

## Run the app locally

Install a Java 25 JDK and check the requirements for your operating system in the [README](README.md#requirements).
Gradle downloads Node.js and pnpm for builds. For live editing, the app also needs pnpm on your PATH.
Once `pnpm --version` works in your terminal, run the following command from the repository root.

```sh
./gradlew dev
```

The commands in this guide use `./gradlew`; on Windows, run `gradlew.bat` instead (`.\gradlew.bat` in PowerShell).
`./gradlew dev` starts the Vite development server, shows its log in the
Gradle output with a `[vite]` prefix, waits until it answers on port 5278 and then starts the desktop app in
development mode (`-v -d`). With the app open, edits to Vue components appear as you save them. When the app closes,
the build stops Vite again. If a Vite server already answers on port 5278, for example after you cancelled a run
in your IDE, the next `./gradlew dev` reuses it and stops it afterwards when the build started it. A server you started
yourself is left running. `./gradlew startVite` and `./gradlew stopVite` run just that part.

For backend work, run `./gradlew devWatch` instead. It starts Vite the same way, runs the app, and watches
`src/main/java`. After a change it compiles all sources into `build/dev-classes` and restarts the app, which takes a few
seconds; Vite keeps running and the window reopens at its last position. If the compilation fails, the error appears
with a `[javac]` prefix and the running app stays as it is. The app's own output has the prefix `[app]`. Closing the
app ends `devWatch` and stops Vite. Only Java sources are watched, so changes to resources need a restart. Without a
restart, the debugger's "Reload Changed Classes" in your IDE also works for small changes to method bodies.

You can also run `Main` from your IDE with the program arguments `-v -d` while Vite runs in a terminal.

In development mode the context menu has a **Development** submenu with the web inspector (F12) and a **Debug overlay**.
The overlay sits in the bottom right corner and shows, with the time since the page loaded: how the page was loaded (a
`reload` there means the whole UI restarted), route changes with their duration, IPC calls with duration and status,
network requests, tasks over 50 ms, errors and log entries. The head shows frames per second, JavaScript memory and
the number of elements. Sources can be filtered by clicking their chips; the entries can be paused, copied and cleared.
Add your own lines anywhere with `debugLog('source', 'message')` from `scripts/debug.ts`; outside development mode the
call does nothing.

The development mode can also be switched while the app runs, in Settings → Tools & experiments. Every window restarts
to take it over. The switch isn't saved: the next start uses the start arguments again.
`-d` enables browser shortcuts such as F5 to reload and Ctrl/Cmd + Plus or Minus to zoom, `-v` loads the interface
from `http://localhost:5278`. The page loaded this way gets the full IPC bridge, so only use it with a Vite server you
started yourself. To run next to an installed NEX App, give your build its own data directory with
`-p <dir>`. Every application directory has its own single instance. `--help` lists all options.

You can work on the interface or skin editor without service credentials. To try Microsoft sign-in, set
`nexapp.microsoft.clientid` in the `gradle.properties` of your Gradle user home (`~/.gradle`, on Windows
`%USERPROFILE%\.gradle`). CurseForge search uses
`curseforge.token`, and Discord Rich Presence in development uses `nexapp.discord.appdevid`. Keep credentials
and signing files out of the repository.

## Find your way around

The desktop window displays a Vue interface. It calls Java for tasks such as signing in and starting Minecraft
through an IPC bridge of the native webview, without a web server in between. The same Vue code also powers the standalone website, where the skin library uses
browser storage. In the desktop app, skins are saved as files.

| If you're working on… | Start here |
| --- | --- |
| A screen, setting or dialog | [Pages](src/frontend/src/pages) and [shared components](src/frontend/src/components/shared) |
| The look of the app or a translation | [Styles and themes](src/frontend/src/assets/zyneon/css) and [English, German and French text](src/frontend/src/assets/zyneon/locales) |
| The skin editor | [Editor controls](src/frontend/src/components/skineditor) and [drawing, layers and file formats](src/frontend/src/assets/zyneon/scripts/skineditor) |
| Mods, worlds, servers, resource packs and shaders of an instance | [Content UI](src/frontend/src/components/shared/library/content), [content backend](src/main/java/com/zyneonstudios/apex/nexapp/integrations/content) and the [Modrinth client](src/main/java/com/zyneonstudios/apex/nexapp/integrations/modrinth/ModrinthApi.java) |
| Installing modpacks and content from Modrinth and CurseForge | [Install UI](src/frontend/src/components/shared/install) and the [pack backend](src/main/java/com/zyneonstudios/apex/nexapp/integrations/packs) |
| Importing and exporting modpack files, instances of other launchers | [`PackExporter`/`PackInstaller`](src/main/java/com/zyneonstudios/apex/nexapp/integrations/packs), [launcher imports](src/main/java/com/zyneonstudios/apex/nexapp/integrations/imports) (Modrinth App via `sqlite-jdbc`), [`instanceMenu.ts`](src/frontend/src/assets/zyneon/scripts/instanceMenu.ts) |
| Game output, crash reports and failures in the library | [`GameLogs`/`GameProblem`](src/main/java/com/zyneonstudios/apex/nexapp/integrations/zyndex/instance), [`GameLogCommands`](src/main/java/com/zyneonstudios/apex/nexapp/ipc/commands/GameLogCommands.java), [library console](src/frontend/src/components/shared/library/console) |
| Page parameters in the address | [`query.ts`](src/frontend/src/assets/zyneon/scripts/query.ts) (`takeQuery`, `KEPT_PARAMS`) |
| Searching mods, modpacks and more | [Search UI](src/frontend/src/components/shared/search), [sources, filters and merging](src/frontend/src/assets/zyneon/scripts/search) and the [CurseForge client](src/main/java/com/zyneonstudios/apex/nexapp/integrations/curseforge/CurseforgeApi.java) |
| Installing or launching Minecraft | [MinecraftLauncher](src/main/java/com/zyneonstudios/apex/nexapp/minecraft/MinecraftLauncher.java) |
| Content indexes, mods and packs | [MemoryZyndex](src/main/java/com/zyneonstudios/apex/nexapp/integrations/zyndex/local/MemoryZyndex.java) and the [resource model](src/main/java/com/zyneonstudios/apex/nexapp/integrations/zyndex/resource) |
| What Discord shows | [`DiscordPresence`](src/main/java/com/zyneonstudios/apex/nexapp/integrations/discord/DiscordPresence.java) and [`discord.ts`](src/frontend/src/assets/zyneon/scripts/discord.ts) |
| First start and setup | [`SetupPage`](src/frontend/src/pages/SetupPage.vue) and its [steps](src/frontend/src/components/shared/setup) |
| Accounts, desktop windows or the local API | [Sign-in and accounts](src/main/java/com/zyneonstudios/apex/nexapp/auth), [window integration](src/main/java/com/zyneonstudios/apex/nexapp/window) and [IPC commands](src/main/java/com/zyneonstudios/apex/nexapp/ipc/commands) |

The Minecraft library keeps versions, assets, libraries and Java runtimes under `minecraft/` in the app data directory.
Pass the instance's game directory to the launcher so worlds, mods and settings stay together across all supported versions.
For changes specific to those clients, see the [legacy patches](src/main/java/com/zyneonstudios/apex/nexapp/minecraft/LegacyPatches.java).

To test the download queue, start a Java install from Settings, pause it and reopen the app. The card should
keep its place and resume from the saved bytes when the server supports ranges. Java installs and app updates
keep pending jobs and partial files in the hidden `.downloads/` folder next to `data/`. A failed card lets you retry or cancel while
the next queued download runs. App updates download in the background and always queue behind the downloads you start. [Download manager](src/main/java/com/zyneonstudios/apex/nexapp/downloads)

## Working on a change

For interface changes, look for a similar screen first. Reusing the existing cards, dialogs and `zyn-*` styles
keeps controls consistent across themes. For hover hints use `v-tooltip` instead of `title`. Put new labels in all three locale files. A theme can change colours and
rounding. Scale, transparency, shadows, animations and the native window frame are personal choices.

If a button needs a Minecraft account or access to local files, use `hasBackend()` to check whether the page
is running inside the app. Call the backend with `ipcInvoke(command, payload)`; it only works in the app's own
windows, so no website or other program can reach the commands. New commands are registered in Java with
`IpcRouter.register()`; a failed command rejects with an `IpcError` that carries an HTTP-like status. For file
exports, use the existing save dialog so the user chooses where the file goes.
[Frontend IPC helper](src/frontend/src/assets/zyneon/scripts/api.ts) · [IPC router](src/main/java/com/zyneonstudios/apex/nexapp/ipc/IpcRouter.java)

We write code and documentation in English. In Java, use Javadoc, the project logger and Jackson 3 for JSON.
Native platform code uses Java's Foreign Function & Memory API. In TypeScript, document exports in
`assets/zyneon/scripts` with TSDoc and add a short comment for each component prop. Keep CRLF line endings
and discuss new pnpm dependencies with the maintainers first.

## Check your work and open a pull request

Run `./gradlew build` from the repository root. It builds the Java app and runs the frontend type check and
production build. For a quicker check while editing Vue, run `pnpm run build` in `src/frontend`. You can run
the frontend tests there with `pnpm run test`.

In your pull request, describe what changes for the user and how you tried it. A screenshot helps with visual
changes. For a bug report, include your operating system, app version and the shortest steps that reproduce
the problem. For a game launch issue, include the Minecraft version and loader as well.

## Building packages

Use `./gradlew fatJar` for the runnable JAR, which works on every system. `./gradlew buildDistribution` builds the
native packages, always for the system it runs on, because jpackage can't build for other systems. Formats whose
tools are missing are skipped. The [release workflow](.github/workflows/release.yml) shows how the project builds
the packages of every system.

| System | Packages | Needs |
| --- | --- | --- |
| Windows | Installer (`.exe`) and portable `.zip` | WiX Toolset 3 on the PATH |
| macOS | `.dmg` and `.pkg` | — |
| Linux | `.deb`, `.rpm`, `.tar.gz`, AppImage and Flatpak | `dpkg-deb` and `fakeroot`, `rpmbuild`, `appimagetool`, `flatpak-builder` for the respective format |

The Windows launcher and installer are signed with Jsign when `cert.pfx` and `sign.cert.password` are available;
without them they are built unsigned. The other systems' packages are not signed by the build.

The package sources live in [src/main/packaging](src/main/packaging). The [Windows installer](src/main/packaging/windows)
consists of WiX sources and two images you can replace: `nex-installer-dialog.bmp` (493 × 312 px, start and finish
page) and `nex-installer-banner.bmp` (493 × 58 px, the other pages), both 24-bit BMP. The
[Linux templates](src/main/packaging/linux) hold the desktop entry, the `.deb` scripts and the `.rpm` spec; Gradle
fills in placeholders such as `@APP_PACKAGE@` when it builds the packages.

If you change how a package installs or updates the app, test an update from an older version on that system.
Outside the development mode, the app checks for a newer build every 30 minutes and downloads it into `updates/`
in the app data directory. It is only installed when the user starts the update. How it is installed depends on the
package:

| Package | Update |
| --- | --- |
| Windows installer | Starts the installer with `/passive /norestart` and exits; the installer relaunches the app through `explorer.exe` so it runs with the user's usual permissions. |
| `.deb`, `.rpm` | Installs the package with the system package manager and asks for the password with `pkexec`. If that isn't possible (no `pkexec` or no authentication agent, as under WSL), a terminal window asks with `sudo`. |
| AppImage | Replaces the AppImage file and starts it again. |
| `.tar.gz` | Extracts the archive next to the installed folder and swaps the folders after the app quit. |
| macOS app | Copies the app out of the `.dmg` and swaps the bundles after the app quit. If the app runs from the disk image or a folder it can't write to, the `.dmg` opens instead. |
| `.jar` | Puts the new jar next to the old one, removes the old one after the app quit and starts the new one with the same Java. |
| Flatpak | No automatic update yet; the download page opens in the browser. |

If an update can't be installed, the download page opens in the browser. The restart step and its log
(`restart.log`) live in `updates/` as well; the log stays until the next update, so look there first when the app
doesn't start again after an update. [Updater](src/main/java/com/zyneonstudios/apex/nexapp/updater)

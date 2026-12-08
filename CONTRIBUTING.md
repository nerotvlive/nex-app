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

In Windows PowerShell, use `.\gradlew.bat dev`. This starts the desktop app and the Vite development server.
With the app open, edits to Vue components appear as you save them. Launching the desktop app with
`--dev` enables browser shortcuts such as F5 to reload and Ctrl/Cmd + Plus or Minus to zoom.

You can work on the interface or skin editor without service credentials. To try Microsoft sign-in, set
`nexapp.microsoft.clientid` in your user-level `~/.gradle/gradle.properties`. CurseForge search uses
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
| Installing or launching Minecraft | [MinecraftLauncher](src/main/java/com/zyneonstudios/apex/nexapp/minecraft/MinecraftLauncher.java) |
| Content indexes, mods and packs | Use [MemoryZyndex](src/main/java/com/zyneonstudios/apex/nexapp/integrations/zyndex/local/MemoryZyndex.java) for a temporary index. [LocalZyndex](src/main/java/com/zyneonstudios/apex/nexapp/integrations/zyndex/local/LocalZyndex.java) saves edits to a JSON file. |
| Accounts, desktop windows or the local API | [Sign-in and accounts](src/main/java/com/zyneonstudios/apex/nexapp/auth), [window integration](src/main/java/com/zyneonstudios/apex/nexapp/window) and [IPC commands](src/main/java/com/zyneonstudios/apex/nexapp/ipc/commands) |

The Minecraft library keeps versions, assets, libraries and Java runtimes under `minecraft/` in the app data directory.
Pass the instance's game directory to the launcher so worlds, mods and settings stay together across all supported versions.
For changes specific to those clients, see the [legacy patches](src/main/java/com/zyneonstudios/apex/nexapp/minecraft/LegacyPatches.java).

To test the download queue, start a Java install from Settings, pause it and reopen the app. The card should
keep its place and resume from the saved bytes when the server supports ranges. Java installs and native Windows
updates keep pending jobs and partial files in the hidden `.downloads/` folder next to `data/`. A failed card lets you retry or cancel while
the next queued download runs. [Download manager](src/main/java/com/zyneonstudios/apex/nexapp/downloads)

## Working on a change

For interface changes, look for a similar screen first. Reusing the existing cards, dialogs and `zyn-*` styles
keeps controls consistent across themes. Put new labels in all three locale files. A theme can change colours and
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

Use `./gradlew fatJar` for a runnable JAR or `./gradlew buildDistribution` for native packages on your
operating system. Windows installers require WiX. On Linux, Gradle builds the formats for which tools such as
`rpmbuild`, `appimagetool` or `flatpak-builder` are installed. The [release workflow](.github/workflows/release.yml)
shows how the project builds packages for each platform.

If you change the Windows installer, test an update from an older installation. Existing versions start the
installer with `/passive /norestart` and exit. After installation, the installer relaunches the app through
`explorer.exe` so it runs with the user's usual permissions. [Windows installer sources](src/main/packaging/windows)

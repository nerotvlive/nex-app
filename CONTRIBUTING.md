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
With the app open, edits to Vue components appear as you save them.

You can work on the interface or skin editor without service credentials. To try Microsoft sign-in, set
`nexapp.microsoft.clientid` in your user-level `~/.gradle/gradle.properties`. CurseForge search uses
`curseforge.token`, and Discord Rich Presence in development uses `nexapp.discord.appdevid`. Keep credentials
and signing files out of the repository.

## Find your way around

The desktop window displays a Vue interface. Java runs a local Spring Boot server for tasks such as signing in
and starting Minecraft. The same Vue code also powers the standalone website, where the skin library uses
browser storage. In the desktop app, skins are saved as files.

| If you're working on… | Start here |
| --- | --- |
| A screen, setting or dialog | [Pages](src/frontend/src/pages) and [shared components](src/frontend/src/components/shared) |
| The look of the app or a translation | [Styles and themes](src/frontend/src/assets/zyneon/css) and [English, German and French text](src/frontend/src/assets/zyneon/locales) |
| The skin editor | [Editor controls](src/frontend/src/components/skineditor) and [drawing, layers and file formats](src/frontend/src/assets/zyneon/scripts/skineditor) |
| Installing or launching Minecraft | [MinecraftLauncher](src/main/java/com/zyneonstudios/apex/nexapp/minecraft/MinecraftLauncher.java) |
| Content indexes, mods and packs | Use [MemoryZyndex](src/main/java/com/zyneonstudios/apex/nexapp/integrations/zyndex/local/MemoryZyndex.java) for a temporary index. [LocalZyndex](src/main/java/com/zyneonstudios/apex/nexapp/integrations/zyndex/local/LocalZyndex.java) saves edits to a JSON file. |
| Accounts, desktop windows or the local API | [Sign-in and accounts](src/main/java/com/zyneonstudios/apex/nexapp/auth), [window integration](src/main/java/com/zyneonstudios/apex/nexapp/window) and [API controllers](src/main/java/com/zyneonstudios/apex/nexapp/server/controller) |

To try a launcher change, open **Settings → Tools & Experiments**, pick a loader and Minecraft version, then
install or launch the game. You can use this tool while the game library is under development. The launcher
keeps versions, assets, libraries and Java runtimes together under `minecraft/` in the app data directory. Each test game keeps its worlds, mods and settings directly in
`minecraft-test/<version id>` under the app data directory. Older clients use the same directory layout.
For changes specific to those clients, see the [legacy patches](src/main/java/com/zyneonstudios/apex/nexapp/minecraft/LegacyPatches.java).

In **Settings → Java**, install, reinstall or remove a NEX-managed runtime for Java 8, 11, 17, 21 or 25.
Click an executable path to open its folder in your file manager.
You can also select the Java executable from an existing installation. The launcher checks its major version
and architecture. It uses the managed runtime if the custom executable is unavailable and downloads a missing
runtime when a game needs it. On ARM systems that support x64 emulation, older games can use a separate x64 runtime.

The desktop **Downloads** page groups the files for a Minecraft installation into one card. Manual Java downloads and
native Windows updates appear in the same queue. Pause keeps the first card in place. Drag another card onto the header
to run it next, or use its **Download now** button. The chart keeps its last readings while downloads are paused or finished.
While a download runs, the title bar shows its progress and the number of active and waiting groups.
Cards show the downloaded payload and its size. Minecraft adds missing files as it resolves each installation stage.
The header shows the current and peak network and disk write rates for the session. Disk writes include both the downloaded archive and the files extracted from it.
Completed groups appear below the queue and can be dismissed individually during the session. The gear opens the display unit and shared bandwidth limit.

## Working on a change

For interface changes, look for a similar screen first. Reusing the existing cards, dialogs and `zyn-*` styles
keeps controls consistent across themes. Put new labels in all three locale files. A theme can change colours and
rounding. Scale, transparency, shadows, animations and the native window frame are personal choices.

If a button needs a Minecraft account or access to local files, use `hasBackend()` to check whether the page
is running inside the app. For local API calls, `apiFetch()` supplies the secret that identifies the current
app session. The Java server only accepts requests from this computer and checks where they came from. When
adding an endpoint that changes data, use POST. For file exports, use the existing save dialog so the user
chooses where the file goes. [Frontend API helpers](src/frontend/src/assets/zyneon/scripts/api.ts) · [Local API filters](src/main/java/com/zyneonstudios/apex/nexapp/server/config)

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

Use `./gradlew bootJar` for a runnable JAR or `./gradlew buildDistribution` for native packages on your
operating system. Windows installers require WiX. On Linux, Gradle builds the formats for which tools such as
`rpmbuild`, `appimagetool` or `flatpak-builder` are installed. The [release workflow](.github/workflows/release.yml)
shows how the project builds packages for each platform.

If you change the Windows installer, test an update from an older installation. Existing versions start the
installer with `/passive /norestart` and exit. After installation, the installer relaunches the app through
`explorer.exe` so it runs with the user's usual permissions. [Windows installer sources](src/main/packaging/windows)

# Contributing to NEX App

Thanks for your interest in NEX App! This document explains how the project is built and how its parts work
together, so you can find your way around before opening a pull request. If something here is outdated or unclear,
please tell us in an issue or on [our Discord server](https://discord.com/invite/Q2AEWfesZW).

## Overview

NEX App is a desktop application with two halves in one repository:

| Part     | Location        | Technology                                                                    |
|----------|-----------------|-------------------------------------------------------------------------------|
| Backend  | `src/main/java` | Java 25, Spring Boot, a native webview (jauri-webview, FFM), Jackson 3         |
| Frontend | `src/frontend`  | Vue 3, TypeScript, Vite, Tailwind CSS 4, vue-i18n, pnpm                       |

The backend starts a small local HTTP server (default `http://localhost:8274`), serves the built frontend from it and
opens native webview windows that show the frontend. The frontend talks to the backend through the REST API under
`/api` and through JavaScript *bindings*, global functions the window provides (for example `window.closeWindow()`).

The same frontend also runs as a website (the web version, including the dashboard, skin library, skin editor, settings and downloads) without any backend. The web version
never connects to a local app.

## Getting started

Requirements: a Java 25 JDK. Node.js and pnpm are downloaded by Gradle.

```bash
./gradlew dev          # starts the Vite dev server and the app in development mode (-v -d)
./gradlew bootJar      # builds the runnable jar
./gradlew buildDistribution   # builds the native packages of your operating system with jpackage
./gradlew javadoc      # builds the JavaDoc
```

`buildDistribution` needs these tools. On Linux it skips the packages whose tools are missing:

| System  | Packages                     | Tools                                                                    |
|---------|------------------------------|--------------------------------------------------------------------------|
| Windows | `.exe`, `.zip`               | WiX Toolset (signing needs `cert.pfx` and `sign.cert.password`)          |
| macOS   | `.dmg`, `.pkg`               | nothing extra                                                            |
| Linux   | `.deb`                       | `dpkg-deb`, `fakeroot`                                                   |
| Linux   | `.rpm`                       | `rpmbuild` (package `rpm` on Debian and Ubuntu, `rpm-build` on Fedora)   |
| Linux   | AppImage                     | `appimagetool`                                                           |
| Linux   | Flatpak                      | `flatpak-builder` with Flathub set up                                    |
| Linux   | `.tar.gz`                    | nothing                                                                  |

The `.deb` and `.rpm` packages install the menu entry as `nex-app.desktop`, because Wayland matches the window to the
menu entry by this name. Both get it from `prepareLinuxResources`: the `.deb` through generated `postinst` and
`prerm` scripts, the `.rpm` through a generated spec file. Keep both in sync when you change one of them.

The Windows installer lets the user choose the install folder and can start the app from its last page. Both come
from `src/main/packaging/windows`, which contains copies of the WiX files of jpackage (JDK 25) with a few additions,
each marked with "NEX App". The chosen folder is stored in the registry, so later installers and the updater install
into the same folder. When you update the JDK, compare these files with the new jpackage versions.

The Windows updater starts the installer with `/passive` and quits. Older versions of the app do exactly the same, so
keep the installer working this way. After such a silent install the installer starts the app again (through
`explorer.exe`, so it doesn't run with admin rights).

Releases are built by the GitHub workflow `release.yml` for all platforms at once, see the comment at its top.

Some features need secrets that are not part of the repository. Put them into your `~/.gradle/gradle.properties`;
without them the app still builds, the features are just disabled:

| Property                    | Used for                                      |
|-----------------------------|-----------------------------------------------|
| `nexapp.microsoft.clientid` | Microsoft sign in (an Azure application id)   |
| `nexapp.discord.appid`      | Discord Rich Presence                         |
| `nexapp.discord.appdevid`   | Discord Rich Presence in development mode     |
| `curseforge.token`          | CurseForge API                                |
| `nexapp.apexconnect.domain` | Apex Connect server (`https://<domain>`), off without it |

Apex Connect is optional for building. The real client (`src/apexconnect/java`) is only compiled when the protocol
package `com.zyneonstudios.apex:apex-connect-protocol` is reachable: either put `ApexConnectUsername` (your GitHub
name) and `ApexConnectPassword` (a token with `read:packages`, GitHub Packages needs one even for public packages) into
`~/.gradle/gradle.properties`, or set `nexapp.apexconnect.mavenLocal=true` after
`./gradlew :protocol:publishToMavenLocal` in the Apex Connect repository. Otherwise the no-op client in
`src/apexstub/java` is used and Apex Connect is simply off.

### Command line options

| Option                    | Meaning                                                                            |
|---------------------------|------------------------------------------------------------------------------------|
| `-d`, `--dev`             | Development mode, for example debug logging                                        |
| `-v`, `--vite`            | Load the frontend from the Vite dev server (`http://localhost:5278`)               |
| `-p`, `--port <port>`     | Port of the local server (default 8274)                                            |
| `-nF`, `--nativeFrame`    | Use the window frame of the operating system instead of the own title bar          |
| `-se`, `--skineditor`     | Open the skin editor instead of the main window                                    |
| `-uM`, `--updateMeta <url>` | Use another update metadata URL                                                  |
| `--apex-url <url>`        | Use another Apex Connect server for development (`http` only for `localhost`)      |
| skin files (`.png`, `.nexskin`) | Open them in the skin editor                                                 |

## Backend

All code lives in `com.zyneonstudios.apex.nexapp`:

| Package                  | Content                                                                                   |
|--------------------------|-------------------------------------------------------------------------------------------|
| `Main`                   | Entry point: arguments, single instance check, Spring server, first window                |
| `app`                    | `NEXApp`, the running application: setup, data, accounts, notifications                   |
| `auth`                   | Microsoft sign in, accounts and the secret stores of the operating systems (FFM)          |
| `window`                 | Windows (`WebviewWindow`), their bindings and the skin editor bridge                      |
| `connect`                | Apex Connect client (`src/apexconnect/java`, no-op stub in `src/apexstub/java`)           |
| `server.controller`      | REST endpoints under `/api`                                                               |
| `server.config`          | Frontend delivery, the local only filter, the API secret and the Content Security Policy   |
| `logging`                | The own `Logger`, also used for frontend logs                                              |
| `notifications`          | The notification panel                                                                    |
| `integrations`           | Discord Rich Presence and Zyndex                                                          |
| `minecraft`              | Installs and launches Minecraft with Fabric, Quilt, Forge or NeoForge (see below)          |
| `updater`, `data`, `utils`, `events`, `modules` | Updater, JSON storage, helpers, events, modules                    |

Conventions:

- Every class and public member has JavaDoc (in English). There are no other comments in Java code.
- Use the own `Logger` (`Logger.get(...)`), never `System.out`.
- No AWT or Swing. Native features use the Foreign Function & Memory API.
- JSON is handled with Jackson 3 (`Json.mapper()`).
- Line endings are CRLF.

### Minecraft launch library

`minecraft.MinecraftLauncher` installs and starts the game without third party launcher libraries.

- Java runtimes (`JavaRuntimes`): Azul Zulu builds from the Azul metadata API for the detected operating system and
  architecture (`Platform.javaOs()`/`javaArch()`, JRE preferred), downloaded with `Downloader`, checked by SHA-256,
  extracted by `Archives` (zip and tar.gz, safe against paths leaving the target) and made executable, into
  `runtimes/zulu-<major>-<arch>`. The steps are separate methods (`findPackage`, download, `install`) so a download
  manager can take over the download later.

- One shared directory (layout of the official launcher, `MinecraftPaths`): `versions`, `libraries`, `assets`,
  `runtimes`. Every game has its own game directory, given in `LaunchOptions`.
- `install(GameTarget, InstallListener)` returns the version id to launch. Vanilla versions come from Mojang's manifest
  (cached for offline use). Fabric and Quilt write the profile of their meta server. Forge and NeoForge download the
  installer jar and do its work themselves: libraries from `maven/` inside the installer or from their URL, then the
  client processors. Old Forge installers (1.5.2 to 1.12.2, `versionInfo`) only copy the universal jar.
  Short Forge versions are completed to their Maven name (`10.13.4.1614` becomes `1.7.10-10.13.4.1614-1.7.10`).
- Version files are resolved along `inheritsFrom`. Values of the child win, arguments are combined (parents first),
  libraries of a child replace libraries of its parents with the same group, artifact and classifier.
- Downloads run in parallel, are checked against SHA-1 and size and written through unique `.part` files.
- `launch(id, LaunchOptions)` installs the needed Java (`javaVersion.majorVersion`, 8 if missing) on demand, copies the
  client jar to inheriting versions (Forge's `ignoreList` expects `<id>.jar`), extracts natives, copies legacy assets
  and builds the command line. The access token is never logged. Pass `output` to read the game log, otherwise it is
  discarded.
- On Windows and macOS on ARM, versions without arm64 LWJGL natives get an x64 Java, which runs emulated.
- `MinecraftSession` replaces OpenLauncherLib's `AuthInfos`: `MinecraftAccount.toSession()`,
  `AccountManager.getSession()`, `NEXApp.getSession()`.

For vanilla pre-1.6 LaunchWrapper versions, LegacyTweaker generates a small Java 8 classpath helper using the
Java 25 Class-File API. It extends the original VanillaTweaker and initializes the client's static game directory
before main is invoked, rather than relying on the original late injection at the end of main. The helper is stored
with the shared game version, and the original game and LaunchWrapper jars are unchanged. Special or modded tweakers
are not replaced. The supplied game directory is always the actual instance directory, with no nested .minecraft
folder and no global home directory changes.

### Legacy compatibility patches

LegacyPatches applies narrowly scoped NEX-owned fixes at launch for vanilla releases up to 1.7.7 and historical
alpha/beta clients. It creates a temporary patch archive and launches the bundled Java 8 LegacyPatchAgent from
src/legacy/java. The agent applies matching class bytes during normal JVM class definition, preserving the original
JAR signature checks and class protection domains. Modified classes are not added separately to the classpath,
which would cause signer conflicts in signed clients such as 1.7.6. Modern and inherited modded profiles are unchanged.
Gradle compiles and bundles the agent through legacyAgentJar and processResources.

- LegacyGameBridge is a per-game loopback HTTP service with a random capability path, no CORS and no external
  proxy. It resolves public skins and capes through official Mojang HTTPS endpoints. LegacySkinPng crops ordinary
  non-interlaced 64x64 PNG skins to 64x32 without AWT; classic skins remain unchanged. Modern body overlays and slim
  model conversion are not yet implemented. The original www.minecraft.net skin and cape endpoints used before
  Beta 1.2_02 are also supported.
- LegacyResourceIndex exposes the already installed, content-addressed audio assets using the line-based
  name,size,timestamp resource listing expected by clients before Alpha 1.1.2_01. It serves only allowlisted
  OGG and MUS files from the selected official asset index; no arbitrary filesystem paths or external resource
  proxy are used. Clients without historical audio support are not given new features.
- The known obsolete client joinserver.jsp URLs are replaced with a local request using an opaque per-game session
  placeholder instead of the real access token. The bridge verifies the local request and submits the actual account
  session to the official Mojang HTTPS join endpoint; only HTTP 204 counts as success. It never fakes a successful
  login or alters server-side online-mode verification. Legacy servers must independently support modern session
  verification; authenticated gameplay on those servers still needs runtime testing.
- For vanilla 1.7.6 and 1.7.7, the original AuthLib's deprecated one-argument profile lookup requests signed
  properties instead of unsigned ones. The client skin worker also fills missing signed profile properties before its
  first secure texture lookup (1.7.7 throws before reaching its old fallback otherwise). All original signature and
  identity checks remain enabled.
- The bridge and temporary patch archive are released when the game exits. Legacy games use the exact supplied instance
  directory. The app must remain running for the local compatibility service to work.

### Temporary Minecraft test tool

Settings > Tools includes a native-app-only Minecraft test card. MinecraftTestController exposes version and loader
lists, installation and authenticated launch operations under /api/tools/minecraft. Select the loader first; the
game version list is filtered against loader metadata, and loader versions are loaded for the selected game version.
Snapshots and historical Minecraft versions are hidden by default and can be enabled independently. One background operation or
test game can run at a time; the card polls status and displays progress. Launch installs or checks the selected
version first, then obtains a session through AccountManager.getSessionOrReauthenticate(). Advanced options apply
to that launch only (RAM, resolution, server, JVM and game arguments, one argument per line). Shared files live
in <app directory>/minecraft and test game directories in <app directory>/minecraft-test/<version id>.
This is a temporary test integration, not the permanent instance or download manager.

### Security of the local API

The local server binds to `127.0.0.1` only and `LocalOnlyFilter` guards every request:

- The request has to come from this computer and its `Host` header has to be exactly `127.0.0.1:<port>` or
  `localhost:<port>` (DNS rebinding).
- Every request to `/api` needs the secret of this launch in the `X-NEX-Secret` header (`ApiSecret`, 256 random
  bits, compared in constant time). Native windows get it only through the binding `nexApiSecret()`; it never goes
  into URLs, cookies, files or logs. In the frontend, always call the API with `apiFetch('/api/...')` from
  `scripts/api.ts`, which adds the header.
- An `Origin` header, if sent, has to be the app's own origin (or the Vite dev server with `-v`).
- The server sends no CORS headers at all. Endpoints that change something are `POST` requests, never `GET`.

`ContentSecurityPolicyFilter` sends a strict Content Security Policy: scripts and styles only from the bundled app (no
inline scripts or `<style>` elements, no `style` attributes in HTML strings, no `eval`; `:style` bindings are fine),
images only from the app, `data:` and `blob:` (more hosts only through `addImageSource`, for example the Apex
Connect server), and network requests only to the app and the hosts in `CONNECT_SOURCES`. A new external host has to
be added there.
Never render content from other users or websites with `v-html`.

Bindings can be called by any script in the window, so they never trust paths or links from the frontend:
`openUrl` only opens `http`, `https` and `mailto` links (`OperatingSystem.isWebLink`), files are only written to paths
the user chose in a dialog, that were opened before or that lie in the skin library, and `TextFileBridge` only
handles `.json` and `.txt` files.

## Frontend

```
src/frontend/src
├── main.ts                 start: status, logging, router, mount
├── frames/                 PrimaryFrame (main window) and SecondaryFrame (secondary windows)
├── pages/                  one component per page (library, skins, settings, ...)
├── components/
│   ├── shared/             reusable parts, desktopelements/ holds cards, dialogs, skin heads, ...
│   └── skineditor/         the skin editor
└── assets/zyneon/
    ├── css/                theme.css (design tokens), components.css (zyn-* classes), ...
    ├── locales/            translations (en, de, fr)
    └── scripts/            all logic that is not a component, exported through scripts/index.ts
```

Conventions:

- Exported functions, types and constants in `assets/zyneon/scripts` have a TSDoc comment. Props of components have a
  comment in their `defineProps` type. Other code only gets a comment where something unexpected happens.
- Colours, surfaces and spacing come from the CSS variables in `theme.css` (`--zyn-*`) and the `zyn-*` classes in
  `components.css`. Dialogs use `ModalDialog`, cards use `Card`.
- Every user visible text goes into the three locale files.
- Settings that only concern the UI are stored in the local storage, not in the backend. The appearance (colours,
  scale, corner rounding, classic menu) lives in `ZyneonSettings.appearance` in `scripts/settings.ts`: it is reactive,
  changing a field applies it and stores it, and the other windows follow through the storage event. Themes are named
  sets of these values (everything but the personal preferences scale, transparency, shadows and animations, which
  themes never change; `preferences.css` applies the last three): the built-in ones are `BUILT_IN_THEMES`, the ones users save are
  files in `<data>/themes` (`ThemeBridge`, one `<id>.json` per theme in the export format), so clearing the UI cache
  keeps them and all windows share them. The local storage (`nexapp.neo.settings.theme.custom`) only keeps
  a copy for a fast start and for the web version. They can be exported and imported as `.json` files.
- Small text files (like theme files) are opened and saved with `openTextFile` and `saveTextFile` in
  `scripts/files.ts`: in the app through the file dialogs of `TextFileBridge`, in the web version as upload and download.
- Gamepads are handled by `startGamepadNavigation` in `scripts/gamepad.ts`, started once per window in `main.ts`. The
  D-pad and the left stick move the focus to the closest element in that direction, A presses, B goes back (topmost
  dialog or menu, the side menu, the history), LB/RB switch the tabs of the page, LT/RT the main menu, Start opens the
  main menu and the right stick scrolls. Nintendo controllers use A and B as labelled. Mark a tab list with
  `data-gamepad-tabs="page"` (the main menu is `"main"`), an area that should remember its last focused element with
  `data-gamepad-zone` and anything that should be skipped with `data-gamepad-ignore`. Everything with a pointer cursor
  counts as focusable; buttons inside such an element (card actions) are reached with down and left with up or left.
  The focus ring lives in `gamepad.css`, outside the layers, so scoped page styles can't hide it. A close button inside a dialog
  can be marked with `data-gamepad-back`, otherwise B sends Escape.
- New pnpm dependencies need to be discussed first, we try to keep them few.

### Two ways the frontend runs

| Situation | How to detect it | Backend | Window bindings |
|-----------|------------------|---------|-----------------|
| **App window**: a native webview of the app | `getApiStatus().version.build !== 'web-static'` (or `hasBackend()` from `scripts/api.ts`) | yes | native |
| **Web version**: standalone browser tools without app | `getApiStatus().version.build === 'web-static'` | no | none |

Pages often use `isApp = getApiStatus().version.build !== 'web-static'` for "the backend is available". There are no
browser tabs connected to the app: the API and the bindings only exist in native windows.

### Talking to the backend

- Always call the API with `apiFetch('/api/...')` from `scripts/api.ts`. It adds the secret of this launch, without
  it the backend answers with 403 (see "Security of the local API").
- `scripts/types/` holds the API calls and types for status, accounts, instances, notifications and the updater.

### Windows and bindings

A `WebviewWindow` shows the frontend in a native webview. Every window operation goes through the `WindowPeer`
interface, implemented by `NativeWindowPeer`.

Bindings are registered with `window.bind(name, handler)` in `WebviewWindow`. The backend calls frontend functions with
`window.call("functionName", args...)` or `WebviewWindow.callAll(...)`.

To add a window function:

1. Add the method to `WindowPeer` and implement it in `NativeWindowPeer`.
2. If the frontend calls it, register a binding in `WebviewWindow`.

### Apex Connect

The friends and chat system runs on its own server (repository `zyneonapex/connect`, see its
`docs/NEX_INTEGRATION.md`). The backend is the only client: `connect.ApexConnectService` signs the active Minecraft
account in (challenge, Mojang join, verify), keeps the WebSocket open, reconnects with backoff and follows account
switches. Access tokens only live in memory, refresh tokens in the system secret store under `apex-connect-<uuid>`
(only in memory if there is no real secret store); refreshes are serialized per account. The frontend never sees a
token, it reads the state with the binding `apexConnectStatus()` and gets changes as
`window.nexApexConnectChanged(state)` (`useApexConnect()` in `scripts/apexConnect.ts`). Without a configured server
Apex Connect is off, and a server that can't be reached never blocks the app.

### Skin library

The skin library and the skin editor (`scripts/skineditor/`) work with `.nexskin` files, zip files with the layers of
a skin. `bridge.ts` decides where the library lives:

- with window bindings (app window): on the disk, in the `skins` folder of the app data, through
  `SkinEditorBridge` in the backend;
- in the web version: in the browser (IndexedDB, `weblibrary.ts`), with the skin editor embedded in the skins page.

`SkinFace` and `SkinSkull` show the face or the 3D head of a player. The app loads the skin from Mojang itself
(`GET /api/skins/texture`), so the frontend doesn't depend on other websites; without app they show Mark Mann, the own
default skin of NEX App.

## Pull requests

- Keep pull requests focused on one topic and describe what and why.
- Make sure `./gradlew build` and `pnpm run build` in `src/frontend` pass.
- Follow the conventions above. If your change affects something described in this document, update it in the same
  pull request.

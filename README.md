![Main branch (selected)](https://img.shields.io/badge/NEX_App_(4.0)-white.svg?style=for-the-badge)
[![Legacy branch](https://img.shields.io/badge/NEX_App_(Legacy/3.0)-%2300000000.svg?style=for-the-badge)](https://github.com/nerotvlive/nex-app-legacy)
[![Zyneon Application repository](https://img.shields.io/badge/Zyneon_Application_(Old/1.0)-%2300000000.svg?style=for-the-badge)](https://github.com/nerotvlive/zyneon-application)

- - -

# NEX App 4 (alpha)

by **Zyneon Apex**, a **Zyneon Studios** division

[![Discord](https://img.shields.io/badge/Discord_Server-7289da?style=for-the-badge&logo=discord&logoColor=%23FFFFFF)](https://discord.com/invite/Q2AEWfesZW)
[![JavaDoc](https://img.shields.io/badge/JavaDoc-white?style=for-the-badge)](https://nerotvlive.github.io/nex-app/)

[![GPLv3 License](https://img.shields.io/badge/License-GPLv3-green.svg)](https://github.com/nerotvlive/nex-app/blob/main/LICENSE)
[![Latest stable version](https://img.shields.io/github/v/release/nerotvlive/nex-app-legacy?label=Stable%20Version&color=blue)](https://github.com/nerotvlive/nex-app-legacy/releases/latest)
[![Latest alpha version](https://img.shields.io/github/v/release/nerotvlive/nex-app?include_prereleases&label=Alpha%20Version&color=red)](https://github.com/nerotvlive/nex-app/releases)

- - -

![Logo](https://i.ibb.co/rGqGjPMw/nexapp.png)

The NEX App is a modern, cross-platform Minecraft: Java Edition modding utility, manager, installer and launcher.
It integrates CurseForge, Modrinth and Zyndex, our own self-hostable content distribution system, and comes with a
skin library and a layer based skin editor that also handles HD skins up to 1024×1024.

You can also try the [web version](https://nex-app.zyneonstudios.com) in your browser as a preview.
<br><br>

[![Download Stable](https://img.shields.io/badge/Download_Stable-blue.svg?style=for-the-badge)](https://github.com/nerotvlive/nex-app-legacy/releases/latest)
[![Download Alpha](https://img.shields.io/badge/Download_New_App_Alpha-red.svg?style=for-the-badge)](https://github.com/nerotvlive/nex-app/releases)

- - -

> [!IMPORTANT]
> **We're looking for help**<br>
> The NEX App is currently developed by only two people, as a hobby and entirely self-taught, so we are looking for
> support.<br>
> GitHub contributions, issue reports and feedback are very welcome; see [CONTRIBUTING.md](CONTRIBUTING.md) to get
> started.<br>
> If you are interested in joining the team, please get in touch on [our Discord server](https://discord.com/invite/Q2AEWfesZW) or message @dnl.nsmnn directly.

- - -

### Downloads

Every [release](https://github.com/nerotvlive/nex-app/releases) contains these packages. All of them except the jar
include their own Java runtime.<br>
✔️ = Verified/tested by the developers<br>
✓ = Builds, should work - but not tested/verified by the developers

| System                                       | x64 | ARM64 | Packages                                       |
|----------------------------------------------|:---:|:-----:|------------------------------------------------|
| Windows 10 and 11                            |  ✔️  |   ✓   | Installer (`.exe`), portable `.zip`            |
| macOS                                        |  ✓  |   ✔️   | `.dmg`, `.pkg`                                 |
| Debian, Ubuntu, Linux Mint, Zorin OS & co.   |  ✔️  |   ✓   | `.deb`                                         |
| Fedora, openSUSE, RHEL & co.                 |  ✓  |   ✓   | `.rpm`                                         |
| Any Linux distribution                       |  ✔️  |   ✓   | Flatpak, AppImage, `.tar.gz` archive           |
| Any system with Java 25                      |  ✔️  |   ✓   | `.jar`                                         |

The release also contains `SHA256SUMS.txt` with the checksums of all files.

### Requirements

#### Windows
- [Microsoft Edge WebView2](https://developer.microsoft.com/microsoft-edge/webview2). It is pre-installed on Windows 11
  and on most Windows 10 systems; otherwise download it from the official Microsoft website linked above.

#### macOS
- Nothing else is needed. The app is not notarized yet, so macOS may ask you to allow it in
  *System Settings → Privacy & Security* the first time you open it.

#### Linux
- A **Wayland** session. The app is not optimized for X11, and some features break there.
- The Flatpak brings everything it needs. The `.deb` and `.rpm` packages install their dependencies automatically.
  For the AppImage, the `.tar.gz` archive and the jar, install GTK 4 (4.10 or newer, for the file dialogs), WebKitGTK 6.0 and
  libsecret yourself:

##### Arch based (Arch, CachyOS & co.)
```bash
sudo pacman -S --needed gtk4 webkitgtk-6.0 libsecret
```

##### Debian based (Debian, Ubuntu, Zorin OS & co.)
```bash
sudo apt-get install -y libgtk-4-1 libwebkitgtk-6.0-4 libsecret-1-0
```

##### Fedora
```bash
sudo dnf install gtk4 webkitgtk6.0 libsecret
```

##### openSUSE
```bash
sudo zypper install libgtk-4-1 libwebkitgtk-6_0-4 libsecret-1-0
```

##### Flatpak
The Flatpak needs the GNOME runtime from Flathub, which Flatpak installs automatically if Flathub is set up:
```bash
flatpak install --user ./NEX-App-<version>-linux-<arch>.flatpak
```

#### Jar
- Java 25, for example [Azul Zulu](https://www.azul.com/downloads/?version=java-25-lts&package=jdk#zulu).
- The webview of your system as described above (WebView2 on Windows, WebKitGTK 6.0 on Linux).
- Start it with `java -jar NEX-App-<version>.jar`.

- - -

### Building from source

You need a Java 25 JDK; Gradle downloads Node.js and pnpm itself. On Windows, use `gradlew.bat` instead of `./gradlew`.

```bash
./gradlew dev                 # starts the Vite dev server (log prefixed with [vite]) and the app in development mode
./gradlew devWatch            # like dev, but restarts the app whenever a Java source file changes
./gradlew fatJar              # builds the jar
./gradlew buildDistribution   # builds the native packages for the system it runs on
```

#### Command line options

```
nex-app [options] [skin files]

-h, --help          Print the options and exit
-p, --path <dir>    Run in and store all data in <dir> instead of the default application directory
-se, --skinEditor   Open the skin editor instead of the main window
-nF, --nativeFrame  Use the native window frame
-d, --dev           Development mode: debug logging and browser shortcuts (F5, zoom, developer tools)
-v, --vite          Load the frontend from the Vite dev server at http://localhost:5278
```

Skin files (`.png`, `.nexskin`) open in the skin editor, and its settings can create Start menu and desktop shortcuts for it
(Windows, Linux and macOS). Only one NEX App runs per application directory: starting
it again, for example by opening a skin file, hands the files to the running instance. With `-p` you can run a
second, separate instance, for example a development build next to your installed app.

[CONTRIBUTING.md](CONTRIBUTING.md) explains the project structure, the packaging tools and our conventions.

- - -

###### The Zyneon NEX App is an independent project and not affiliated with Minecraft, Mojang AB, Mojang Studios, XBOX, XBOX Game Studios, Microsoft, Rinth Inc., Spark Universe, Modrinth, Overwolf, or CurseForge.

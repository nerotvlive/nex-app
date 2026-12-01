![Main branch (selected)](https://img.shields.io/badge/NEX_App_(4.0)-white.svg?style=for-the-badge)
[![Legacy branch](https://img.shields.io/badge/NEX_App_(Legacy/3.0)-%2300000000.svg?style=for-the-badge)](https://github.com/nerotvlive/nex-app-legacy)
[![Zyneon Application repository](https://img.shields.io/badge/Zyneon_Application_(Old/1.0)-%2300000000.svg?style=for-the-badge)](https://github.com/nerotvlive/zyneon-application)

- - -

# NEX App 4 (alpha)

by **Zyneon Apex**, a **Zyneon Studios** division

[![Discord](https://img.shields.io/badge/Discord_Server-7289da?style=for-the-badge&logo=discord&logoColor=%23FFFFFF)](https://discord.com/invite/Q2AEWfesZW)
[![JavaDoc](https://img.shields.io/badge/JavaDoc-white?style=for-the-badge)](https://nerotvlive.github.io/nex-app/)

[![GPLv3 License](https://img.shields.io/badge/License-GPLv3-green.svg)](https://github.com/nerotvlive/nex-app/blob/master/LICENSE)
[![Latest stable version](https://img.shields.io/badge/Stable_Version-3.1.0-blue.svg)](https://github.com/nerotvlive/nex-app-legacy/releases/latest)
[![Latest alpha version](https://img.shields.io/badge/Unstable_Version-4.0.5_Alpha-red.svg)](https://github.com/nerotvlive/nex-app/releases/latest)

- - -

![Logo](https://i.ibb.co/rGqGjPMw/nexapp.png)

The NEX App is a modern and cross-platform Minecraft: Java Edition modding utility, manager, installer, and launcher.
It integrates CurseForge, Modrinth and our own self-hostable content distribution system Zyndex.
<br><br>

[![Download Stable](https://img.shields.io/badge/Download_Stable-blue.svg?style=for-the-badge)](https://github.com/nerotvlive/nex-app-legacy/releases/latest)
[![Download Prerelease](https://img.shields.io/badge/Download_New_App_Alpha-red.svg?style=for-the-badge)](https://github.com/nerotvlive/nex-app/releases/latest)

- - -

> [!IMPORTANT]
> **We're searching for help**<br>
> Currently, the NEX App effectively has only two developers who are working on it as a hobby and is entirely self-taught, so we are looking for support.<br>
> GitHub contributions, issue reports, and feedback are highly welcome.<br>
> If you are interested in joining the team, please get in touch via [our Discord server](https://discord.com/invite/Q2AEWfesZW) or message @dnl.nsmnn directly.

- - -

### Dependencies

##### JAR File (only way to run the app for macOS)
- Java 25, we recommend [Azul Zulu JDK](https://www.azul.com/downloads/?version=java-25-lts&package=jdk#zulu)
- The native webview runtimes for your operating system if you are on Windows 10 and Linux. On Windows 11 and macOS they should be pre-installed.

#### Windows 10+:
- [Microsoft Edge WebView2](https://developer.microsoft.com/microsoft-edge/webview2)
  - Should be pre-installed on Windows 11 systems, but if it is not, you can download it from the official Microsoft website linked above.
- If you want to launch the .jar, you have to install Java 25; we recommend [Azul Zulu JDK](https://www.azul.com/downloads/?version=java-25-lts&os=windows&package=jdk#zulu).

#### Linux:
- The application requires Wayland, it is not optimized for X11, and some features will break if you are using X11.

##### Arch-based (Arch, CachyOS & Co)
```bash
sudo pacman -S gtk4 webkit2gtk-4.1 webkitgtk-6.0 jdk25-openjdk --needed
```

##### Debian-based (Debian, Ubuntu, ZorinOS & Co):
```bash
sudo apt-get install libgtk-4-1 libwebkit2gtk-4.1-0 libwebkitgtk-6.0-4 libjavascriptcoregtk-6.0-1 openjdk-25-jdk -y
```

##### Other distros:
You need webkit/webkitgtk support and a Java 25 jdk. We're working on more distro based dependency commands. A Flatpak with inbuilt dependencies is in the works.

- - -

###### The Zyneon NEX App is an independent project and not affiliated with Minecraft, Mojang AB, Mojang Studios, XBOX, XBOX Game Studios, Microsoft, Rinth Inc., Spark Universe, Modrinth, Overwolf, or CurseForge.

import com.github.gradle.node.pnpm.task.PnpmTask
import org.apache.tools.ant.filters.ReplaceTokens
import java.util.UUID

plugins {
    java
    id("com.github.node-gradle.node") version "7.1.0"
    id("org.springframework.boot") version "4.1.1"
    id("org.springframework.boot.aot") version "4.1.1"
    id("org.graalvm.buildtools.native") version "1.1.5"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "com.zyneonstudios.apex"
version = "4.0.6"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Build information
// ---------------------------------------------------------------------------------------------------------------------

val jsign = configurations.create("jsign")
val certFile = file("cert.pfx")
val certPassword = providers.gradleProperty("sign.cert.password").orElse("UNSET").get()
val curseforgeToken = providers.gradleProperty("curseforge.token").orElse("UNSET").get()
val discordAppId = providers.gradleProperty("nexapp.discord.appid").orElse("UNSET").get()
val installerUUID = providers.gradleProperty("nexapp.installer.neo").orElse(UUID.randomUUID().toString()).get()
val apexName = "Reditus Magnificus"
val apexType = "alpha"
val apexVendor = "Zyneon Apex"
val buildNumber: String = System.currentTimeMillis().toString()

val appName = "NEX App"
val appId = "com.zyneonstudios.apex.NEXApp"
val appPackage = "nex-app"
val appDescription = "Minecraft launcher by Zyneon Apex"
val appMainClass = "com.zyneonstudios.apex.nexapp.Main"
val appVersion = project.version.toString()

val hostOs = System.getProperty("os.name").lowercase()
val isWindows = hostOs.contains("win")
val isMacOS = hostOs.contains("mac")
val isLinux = hostOs.contains("linux")
val hostArch = System.getProperty("os.arch").lowercase().let { if (it == "aarch64" || it == "arm64") "arm64" else "amd64" }

val frontendDir = file("src/frontend")
val packageJson = frontendDir.resolve("package.json")

// ---------------------------------------------------------------------------------------------------------------------
// Frontend
// ---------------------------------------------------------------------------------------------------------------------

node {
    version = "24.20.0"
    pnpmVersion = "12.9.0"
    download = true
    nodeProjectDir = frontendDir
}

val installFrontend = tasks.register<PnpmTask>("installFrontend") {
    description = "Initializes the frontend dependencies"
    dependsOn("pnpmSetup")
    args = listOf("install")
    onlyIf { packageJson.exists() }
    inputs.file(packageJson).optional()
    inputs.file(frontendDir.resolve("pnpm-lock.yaml")).optional()
    outputs.dir(frontendDir.resolve("node_modules"))
}

val buildFrontend = tasks.register<PnpmTask>("buildFrontend") {
    description = "Builds and bundles the frontend"
    dependsOn(installFrontend)
    args = listOf("run", "build")
    onlyIf { packageJson.exists() }
    inputs.dir(frontendDir.resolve("src")).optional()
    inputs.file(packageJson).optional()
    outputs.dir(frontendDir.resolve("dist"))
}

// ---------------------------------------------------------------------------------------------------------------------
// Java
// ---------------------------------------------------------------------------------------------------------------------

repositories {
    mavenCentral()
    maven("https://maven.zyneonstudios.com/snapshots") { name = "zyneonapex-snapshots" }
    maven("https://maven.zyneonstudios.com/releases") { name = "zyneonapex-releases" }
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("com.zyneonstudios.apex:jauri-webview:0.34")
    implementation("org.xerial:sqlite-jdbc:3.53.4.0")

    implementation("fr.flowarg:flowupdater:1.9.4")
    implementation("fr.flowarg:openlauncherlib:3.2.11")
    implementation("fr.flowarg:azuljavadownloader:1.0.2")

    jsign("net.jsign:jsign:7.5")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

tasks.jar {
    enabled = false
}

tasks.processResources {
    dependsOn(buildFrontend)
    into("static") { from(frontendDir.resolve("dist")) }
    val tokens = mapOf(
        "project.version" to appVersion,
        "apex.name" to apexName,
        "apex.type" to apexType,
        "build.number" to buildNumber,
        "curseforge.token" to curseforgeToken,
        "discord.app.id" to discordAppId
    )
    inputs.properties(tokens)
    filesMatching("**/bootstrap.properties") {
        filter<ReplaceTokens>("tokens" to tokens)
    }
}

tasks.bootRun {
    args("-v")
    args("-d")
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    if (isMacOS) {
        jvmArgs("-XstartOnFirstThread")
    }
}

tasks.register("dev") {
    group = "application"
    description = "Starts the application in development mode and the vite server in the background"
    dependsOn(installFrontend)
    finalizedBy("bootRun")
    doLast {
        val pnpmCmd = if (isWindows) "pnpm.cmd" else "pnpm"
        val process = ProcessBuilder(pnpmCmd, "run", "dev")
            .directory(frontendDir)
            .inheritIO()
            .start()
        gradle.buildFinished {
            process.descendants().forEach { it.destroyForcibly() }
            process.destroyForcibly()
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// JavaDoc, published to docs/ for GitHub Pages
// ---------------------------------------------------------------------------------------------------------------------

val docsDir = layout.projectDirectory.dir("docs")

tasks.javadoc {
    isFailOnError = false
    (options as StandardJavadocDocletOptions).apply {
        locale = "en_US"
        jFlags("-Duser.language=en", "-Duser.country=US")
        encoding = "UTF-8"
        docEncoding = "UTF-8"
        charSet = "UTF-8"
        windowTitle = "$appName $appVersion API"
        docTitle = "$appName $appVersion API"
        memberLevel = JavadocMemberLevel.PUBLIC
        links("https://docs.oracle.com/en/java/javase/25/docs/api/")
        addBooleanOption("Xdoclint:all,-missing", true)
        addStringOption("Xmaxwarns", "50")
    }
}

val publishJavadoc = tasks.register<Sync>("publishJavadoc") {
    group = "documentation"
    description = "Copies the JavaDoc to docs/ so it can be deployed with GitHub Pages"
    from(tasks.javadoc)
    into(docsDir)
    preserve {
        include("CNAME")
        include(".nojekyll")
    }
    doLast {
        docsDir.file(".nojekyll").asFile.writeText("")
    }
}

tasks.build {
    dependsOn(publishJavadoc)
}

// ---------------------------------------------------------------------------------------------------------------------
// Native packages (jpackage only builds for the system it runs on)
// ---------------------------------------------------------------------------------------------------------------------

fun jdkTool(name: String): Provider<String> = javaToolchains.compilerFor {
    languageVersion = JavaLanguageVersion.of(25)
}.map { it.metadata.installationPath.file("bin/$name").asFile.absolutePath }

fun commandAvailable(command: String): Boolean = providers.gradleProperty("nexapp.tool.$command").isPresent ||
        System.getenv("PATH").orEmpty().split(File.pathSeparator).any { File(it, command).canExecute() }

fun commandPath(command: String): String = providers.gradleProperty("nexapp.tool.$command").orElse(command).get()

val jpackagePath = jdkTool("jpackage")
val javaPath = jdkTool("java")
val jpackageInput = layout.buildDirectory.dir("jpackage-input")
val windowsDir = layout.buildDirectory.dir("windows")
val macosDir = layout.buildDirectory.dir("macos")
val linuxDir = layout.buildDirectory.dir("linux")
val commonJavaOptions = listOf(
    "--java-options", "--enable-native-access=ALL-UNNAMED",
    "--java-options", "-Dspring.aot.enabled=true"
)
val jlinkOptions = listOf("--jlink-options", "--strip-debug --no-man-pages --no-header-files --generate-cds-archive")

val prepareJpackageInput = tasks.register<Exec>("prepareJpackageInput") {
    description = "Extracts the boot jar into a plain jar and a lib folder, which starts faster than the nested boot jar"
    group = "distribution"
    dependsOn(tasks.bootJar)
    val bootJarFile = tasks.bootJar.flatMap { it.archiveFile }
    inputs.file(bootJarFile)
    outputs.dir(jpackageInput)
    doFirst { jpackageInput.get().asFile.deleteRecursively() }
    executable = javaPath.get()
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(
            "-Djarmode=tools", "-jar", bootJarFile.get().asFile.absolutePath,
            "extract", "--destination", jpackageInput.get().asFile.absolutePath,
            "--application-filename", "nexapp.jar", "--force"
        )
    })
}

fun Exec.jpackageAppImage(destination: Provider<Directory>, vararg extra: String) {
    dependsOn(prepareJpackageInput)
    group = "distribution"
    executable = jpackagePath.get()
    outputs.dir(destination)
    doFirst { destination.get().asFile.resolve(if (isMacOS) "$appName.app" else appName).deleteRecursively() }
    args(
        listOf(
            "--type", "app-image",
            "--input", jpackageInput.get().asFile.absolutePath,
            "--dest", destination.get().asFile.absolutePath,
            "--name", appName,
            "--app-version", appVersion,
            "--vendor", apexVendor,
            "--description", appDescription,
            "--main-jar", "nexapp.jar",
            "--main-class", appMainClass
        ) + commonJavaOptions + jlinkOptions + extra
    )
}

fun Exec.jpackageInstaller(type: String, appImage: Provider<Directory>, appImageName: String, destination: Provider<Directory>, vararg extra: String) {
    group = "distribution"
    executable = jpackagePath.get()
    args(
        listOf(
            "--type", type,
            "--app-image", appImage.get().asFile.resolve(appImageName).absolutePath,
            "--dest", destination.get().asFile.absolutePath,
            "--name", appName,
            "--app-version", appVersion,
            "--vendor", apexVendor,
            "--description", appDescription
        ) + extra
    )
}

// Windows -------------------------------------------------------------------------------------------------------------

tasks.register<Exec>("buildWindowsBinary") {
    description = "Builds the native Windows application using jpackage"
    onlyIf { isWindows }
    jpackageAppImage(windowsDir, "--icon", file("src/main/resources/icon.ico").absolutePath)
}

val installerTasks = listOf("exe").map { type ->
    tasks.register<Exec>("buildWindowsInstaller${type.uppercase()}") {
        description = "Builds a native Windows .$type installer using jpackage"
        onlyIf { isWindows }
        dependsOn("buildWindowsBinary")
        dependsOn("signWindowsBinary")
        val resourceDir = file("files/Windows")
        val resources = if (resourceDir.isDirectory) arrayOf("--resource-dir", resourceDir.absolutePath) else emptyArray<String>()
        jpackageInstaller(
            type, windowsDir, appName, windowsDir.map { it.dir("installers") },
            *resources,
            "--icon", file("src/main/resources/setup.ico").absolutePath,
            "--win-shortcut",
            "--win-menu",
            "--win-menu-group", apexVendor,
            "--win-upgrade-uuid", installerUUID
        )
    }
}

tasks.register("buildWindowsInstallers") {
    group = "distribution"
    description = "Builds the native Windows installers using jpackage"
    dependsOn(installerTasks)
}

fun registerSignTask(taskName: String, dependsOnTask: Any, targetFiles: () -> List<File>) =
    tasks.register<JavaExec>(taskName) {
        group = "distribution"
        description = "Signs specified binaries using Jsign"
        dependsOn(dependsOnTask)
        classpath = jsign
        mainClass = "net.jsign.JsignCLI"
        onlyIf { certFile.exists() && certPassword != "UNSET" }
        doFirst {
            val existingFiles = targetFiles().filter { it.exists() }
            existingFiles.forEach { file ->
                file.setWritable(true)
            }
            val files = existingFiles.map { it.absolutePath }
            if (files.isNotEmpty()) {
                args = listOf(
                    "--keystore", certFile.absolutePath,
                    "--storepass", certPassword,
                    "--tsaurl", "http://timestamp.digicert.com"
                ) + files
            }
        }
    }

val signWindowsBinary = registerSignTask("signWindowsBinary", "buildWindowsBinary") {
    listOf(windowsDir.get().file("$appName/$appName.exe").asFile)
}

val signWindowsInstallers = registerSignTask("signWindowsInstallers", installerTasks) {
    windowsDir.get().dir("installers").asFile
        .listFiles { _, name -> name.endsWith(".msi") || name.endsWith(".exe") }?.toList() ?: emptyList()
}

// macOS ---------------------------------------------------------------------------------------------------------------

tasks.register<Exec>("buildMacBinary") {
    description = "Builds the native macOS app bundle (.app) using jpackage"
    onlyIf { isMacOS }
    val icon = file("src/main/resources/icon.icns")
    val iconArgs = if (icon.exists()) arrayOf("--icon", icon.absolutePath) else emptyArray<String>()
    jpackageAppImage(
        macosDir,
        "--mac-package-identifier", appId,
        "--mac-package-name", appName,
        "--java-options", "-XstartOnFirstThread",
        *iconArgs
    )
}

tasks.register<Exec>("buildMacInstaller") {
    description = "Builds a native macOS .dmg using jpackage"
    onlyIf { isMacOS }
    dependsOn("buildMacBinary")
    jpackageInstaller("dmg", macosDir, "$appName.app", macosDir.map { it.dir("installers") })
}

// Linux ---------------------------------------------------------------------------------------------------------------

val linuxIcon = file("src/main/resources/icon.png")
val linuxArchive = "$appPackage-$appVersion-linux-$hostArch"
val linuxInstallers = linuxDir.map { it.dir("installers") }

tasks.register<Exec>("buildLinuxBinary") {
    description = "Builds the native Linux application using jpackage"
    onlyIf { isLinux }
    jpackageAppImage(linuxDir, "--icon", linuxIcon.absolutePath)
}

tasks.register<Exec>("buildLinuxDeb") {
    description = "Builds a .deb package using jpackage (needs dpkg-deb and fakeroot)"
    onlyIf { isLinux && commandAvailable("dpkg-deb") }
    dependsOn("buildLinuxBinary")
    jpackageInstaller(
        "deb", linuxDir, appName, linuxInstallers,
        "--linux-package-name", appPackage,
        "--linux-shortcut",
        "--linux-menu-group", "Game",
        "--linux-app-category", "games",
        "--linux-package-deps", "libgtk-4-1, libwebkitgtk-6.0-4, libsecret-1-0",
        "--icon", linuxIcon.absolutePath
    )
}

tasks.register<Tar>("buildLinuxTar") {
    description = "Packs the native Linux application into a .tar.gz"
    group = "distribution"
    onlyIf { isLinux }
    dependsOn("buildLinuxBinary")
    archiveFileName = "$linuxArchive.tar.gz"
    destinationDirectory = linuxInstallers
    compression = Compression.GZIP
    from(linuxDir.map { it.dir(appName) }) {
        into(appPackage)
    }
}

val desktopEntry = { exec: String, icon: String ->
    """
    [Desktop Entry]
    Type=Application
    Name=$appName
    Comment=$appDescription
    Exec=$exec %F
    Icon=$icon
    Terminal=false
    Categories=Game;
    StartupWMClass=$appPackage
    """.trimIndent() + "\n"
}

val appImageDir = layout.buildDirectory.dir("linux/AppDir")

val prepareLinuxAppImage = tasks.register<Sync>("prepareLinuxAppImage") {
    description = "Prepares the AppDir for the AppImage"
    group = "distribution"
    onlyIf { isLinux }
    dependsOn("buildLinuxBinary")
    from(linuxDir.map { it.dir(appName) })
    from(linuxIcon) { rename { "$appPackage.png" } }
    into(appImageDir)
    doLast {
        val dir = appImageDir.get().asFile
        dir.resolve("$appPackage.desktop").writeText(desktopEntry("AppRun", appPackage))
        dir.resolve("AppRun").apply {
            writeText("#!/bin/sh\nHERE=\"$(dirname \"$(readlink -f \"$0\")\")\"\nexec \"\$HERE/bin/$appName\" \"$@\"\n")
            setExecutable(true, false)
        }
    }
}

tasks.register<Exec>("buildLinuxAppImage") {
    description = "Builds an AppImage (needs appimagetool on the PATH or -Pnexapp.tool.appimagetool=<path>)"
    group = "distribution"
    onlyIf { isLinux && commandAvailable("appimagetool") }
    dependsOn(prepareLinuxAppImage)
    doFirst { linuxInstallers.get().asFile.mkdirs() }
    environment("ARCH", if (hostArch == "arm64") "aarch64" else "x86_64")
    executable = commandPath("appimagetool")
    args(appImageDir.get().asFile.absolutePath, linuxInstallers.get().file("$linuxArchive.AppImage").asFile.absolutePath)
}

val flatpakDir = layout.buildDirectory.dir("linux/flatpak")

val prepareLinuxFlatpak = tasks.register("prepareLinuxFlatpak") {
    description = "Writes the Flatpak manifest"
    group = "distribution"
    onlyIf { isLinux }
    dependsOn("buildLinuxTar")
    val archive = linuxInstallers.map { it.file("$linuxArchive.tar.gz") }
    outputs.dir(flatpakDir)
    doLast {
        val dir = flatpakDir.get().asFile.apply { mkdirs() }
        linuxIcon.copyTo(dir.resolve("$appId.png"), overwrite = true)
        dir.resolve("$appId.desktop").writeText(desktopEntry(appPackage, appId))
        dir.resolve("$appId.yml").writeText(
            """
            app-id: $appId
            runtime: org.gnome.Platform
            runtime-version: '48'
            sdk: org.gnome.Sdk
            command: $appPackage
            finish-args:
              - --share=network
              - --share=ipc
              - --socket=wayland
              - --device=dri
              - --talk-name=org.freedesktop.secrets
              - --filesystem=xdg-run/discord-ipc-0
              - --filesystem=xdg-run/app/com.discordapp.Discord:ro
            modules:
              - name: $appPackage
                buildsystem: simple
                build-commands:
                  - mkdir -p /app/lib/$appPackage /app/bin
                  - cp -a app/. /app/lib/$appPackage/
                  - ln -s "/app/lib/$appPackage/bin/$appName" /app/bin/$appPackage
                  - install -Dm644 $appId.desktop /app/share/applications/$appId.desktop
                  - install -Dm644 $appId.png /app/share/icons/hicolor/256x256/apps/$appId.png
                sources:
                  - type: archive
                    path: ${archive.get().asFile.absolutePath}
                    dest: app
                  - type: file
                    path: $appId.desktop
                  - type: file
                    path: $appId.png
            """.trimIndent() + "\n"
        )
    }
}

tasks.register<Exec>("buildLinuxFlatpak") {
    description = "Builds a Flatpak bundle (needs flatpak-builder)"
    group = "distribution"
    onlyIf { isLinux && commandAvailable("flatpak-builder") }
    dependsOn(prepareLinuxFlatpak)
    workingDir(flatpakDir)
    doFirst { linuxInstallers.get().asFile.mkdirs() }
    val bundle = linuxInstallers.get().file("$linuxArchive.flatpak").asFile.absolutePath
    commandLine(
        "sh", "-c",
        "${commandPath("flatpak-builder")} --user --install-deps-from=flathub --force-clean --repo=repo build $appId.yml && flatpak build-bundle repo '$bundle' $appId"
    )
}

tasks.register("buildLinuxInstallers") {
    group = "distribution"
    description = "Builds every Linux package whose tools are installed (.deb, .tar.gz, AppImage, Flatpak)"
    dependsOn("buildLinuxDeb", "buildLinuxTar", "buildLinuxAppImage", "buildLinuxFlatpak")
}

// GraalVM native image (experiment) -----------------------------------------------------------------------------------
//
// nativeTrace starts NEX App on the JVM with the tracing agent. Everything that is used while it runs (calls into
// native code, reflection, resources) is merged into src/main/resources/META-INF/native-image/, so click through as
// many features as possible. nativeCompile then builds build/native/nativeCompile/nex-app(.exe). Like jpackage it only
// builds for the system it runs on, on Windows it needs the Visual Studio Build Tools (C++).
// -Pnexapp.native.console keeps a console window on Windows for debugging.

val nativeMetadataDir = layout.projectDirectory.dir("src/main/resources/META-INF/native-image/com.zyneonstudios/nex-app-trace")
val nativeConsole = providers.gradleProperty("nexapp.native.console").isPresent

graalvmNative {
    metadataRepository {
        enabled = true
    }
    binaries {
        named("main") {
            imageName = "nex-app"
            mainClass = appMainClass
            classpath.from(sourceSets["main"].output)
            javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(25) }
            buildArgs.addAll(
                "--enable-native-access=ALL-UNNAMED",
                "--enable-url-protocols=http,https",
                "-march=compatibility",
                "-H:+UnlockExperimentalVMOptions",
                "-H:+SharedArenaSupport",
                "-H:+ReportExceptionStackTraces",
                "--exclude-config", ".*jauri-webview.*[.]jar", "META-INF/native-image/.*"
            )
            if (isWindows && !nativeConsole) {
                buildArgs.addAll("-H:NativeLinkerOption=/SUBSYSTEM:WINDOWS", "-H:NativeLinkerOption=/ENTRY:mainCRTStartup")
            }
        }
    }
}

val nativeOutputDir = layout.buildDirectory.dir("native/nativeCompile")
val windowsRuntimeLibraries = listOf("vcruntime140.dll", "vcruntime140_1.dll", "msvcp140.dll")

fun findWindowsRuntimeDirectory(): File? {
    val programFiles = System.getenv("ProgramFiles(x86)") ?: "C:\\Program Files (x86)"
    val vswhere = File(programFiles, "Microsoft Visual Studio/Installer/vswhere.exe")
    if (vswhere.isFile) {
        val process = ProcessBuilder(
            vswhere.absolutePath, "-latest", "-products", "*",
            "-find", "VC\\Redist\\MSVC\\**\\x64\\Microsoft.VC*.CRT\\vcruntime140.dll"
        ).redirectErrorStream(true).start()
        val found = process.inputStream.bufferedReader().readLines()
        process.waitFor()
        found.map { it.trim() }
            .filter { it.endsWith("vcruntime140.dll", ignoreCase = true) && !it.contains("onecore", ignoreCase = true) && !it.contains("debug", ignoreCase = true) }
            .maxOrNull()
            ?.let { return File(it).parentFile }
    }
    val system32 = File(System.getenv("SystemRoot") ?: "C:\\Windows", "System32")
    return system32.takeIf { File(it, "vcruntime140.dll").isFile }
}

val bundleNativeRuntime = tasks.register("bundleNativeRuntime") {
    group = "native"
    description = "Copies the Microsoft C runtime next to nex-app.exe, so it runs without the Visual C++ Redistributable"
    onlyIf { isWindows }
    doLast {
        val source = findWindowsRuntimeDirectory() ?: throw GradleException("The Visual C++ runtime (vcruntime140.dll) was not found")
        val target = nativeOutputDir.get().asFile
        windowsRuntimeLibraries.map { File(source, it) }.filter { it.isFile }.forEach {
            it.copyTo(File(target, it.name), overwrite = true)
            logger.lifecycle("Bundled ${it.name} from ${it.parent}")
        }
    }
}

tasks.named("nativeCompile") {
    finalizedBy(bundleNativeRuntime)
}

tasks.register<JavaExec>("nativeTrace") {
    group = "native"
    description = "Runs NEX App with the GraalVM tracing agent and merges the collected metadata into src/main/resources"
    dependsOn("aotClasses", "processResources")
    javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(25) }
    classpath = sourceSets["aot"].runtimeClasspath + sourceSets["main"].runtimeClasspath
    mainClass = appMainClass
    jvmArgs(
        "--enable-native-access=ALL-UNNAMED",
        "-Dspring.aot.enabled=true",
        "-agentlib:native-image-agent=config-merge-dir=${nativeMetadataDir.asFile.absolutePath}"
    )
    if (isMacOS) {
        jvmArgs("-XstartOnFirstThread")
    }
    doFirst { nativeMetadataDir.asFile.mkdirs() }
}

// All platforms -------------------------------------------------------------------------------------------------------

tasks.register("buildDistribution") {
    group = "distribution"
    description = "Builds all packages for the system Gradle runs on"
    when {
        isWindows -> dependsOn("buildWindowsInstallers", "signWindowsInstallers")
        isMacOS -> dependsOn("buildMacInstaller")
        isLinux -> dependsOn("buildLinuxInstallers")
    }
}

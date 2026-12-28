import com.github.gradle.node.pnpm.task.PnpmTask
import org.apache.tools.ant.filters.FixCrLfFilter
import org.apache.tools.ant.filters.ReplaceTokens
import java.io.IOException
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import java.nio.file.StandardWatchEventKinds
import java.nio.file.WatchKey
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

plugins {
    java
    id("com.github.node-gradle.node") version "7.1.0"
}

group = "com.zyneonstudios.apex"
version = "4.0.35"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

// =====================================================================================================================
// Project information
// =====================================================================================================================

val appName = "NEX App"
val appId = "com.zyneonstudios.apex.NEXApp"
val appPackage = "nex-app"
val appDescription = "NEX App by Zyneon Apex"
val appMainClass = "com.zyneonstudios.apex.nexapp.Main"
val appVersion = project.version.toString()
val apexName = "Reditus Magnificus"
val apexType = "beta"
val apexVendor = "Zyneon Apex"
val buildNumber: String = providers.gradleProperty("nexapp.build").orNull?.takeIf { it.matches(Regex("\\d+")) }
    ?: System.currentTimeMillis().toString()

// Secrets and ids come from gradle.properties (never from the repository), "UNSET" when missing
fun secret(name: String): String = providers.gradleProperty(name).orElse("UNSET").get()
val certFile = file("cert.pfx")
val certPassword = secret("sign.cert.password")
val curseforgeToken = secret("curseforge.token")
val discordAppId = secret("nexapp.discord.appid")
val discordAppDevId = secret("nexapp.discord.appdevid")
val microsoftClientId = secret("nexapp.microsoft.clientid")
// The upgrade code of the Windows installer: it must stay the same for all releases, so updates replace the installed app
val installerUUID = providers.gradleProperty("nexapp.installer.neo").orElse(UUID.randomUUID().toString()).get()

// The system Gradle runs on, jpackage only builds packages for it
val hostOs = System.getProperty("os.name").lowercase()
val isWindows = hostOs.contains("win")
val isMacOS = hostOs.contains("mac")
val isLinux = hostOs.contains("linux")
val hostArch = System.getProperty("os.arch").lowercase().let { if (it == "aarch64" || it == "arm64") "arm64" else "amd64" }
val releaseOs = when {
    isWindows -> "windows"
    isMacOS -> "macos"
    else -> "linux"
}
val releaseArch = if (hostArch == "arm64") "arm64" else "x64"
val releaseBase = "NEX-App-$appVersion-$releaseOs-$releaseArch"

val frontendDir = file("src/frontend")
// The data folder of the development runs (dev, devWatch, runBuilt), inside the build folder so
// `clean` deletes it as well
val devDataDir = layout.buildDirectory.dir("run").map { it.asFile }
// The memory options of the installers, also used by every development run, so a memory error shows up while
// developing and not first at the testers. The game runs in its own process, the launcher itself needs little heap:
// the limit is a ceiling for peaks (exports, imports, large answers), not a reservation, and the periodic GC returns
// unused heap to the system while the app idles in the background. Compact object headers (a product feature since
// Java 25, the default from Java 27) make every object 4 bytes smaller. No `-Xss`: the default thread stack is only
// committed when used, and a small one risks a StackOverflowError on deeply nested JSON or regex on long text.
val appMemoryOptions = listOf("-Xms64m", "-Xmx512m", "-XX:+UseG1GC", "-XX:G1PeriodicGCInterval=5000", "-XX:+UseCompactObjectHeaders")
val packageJson = frontendDir.resolve("package.json")

// =====================================================================================================================
// Frontend
// =====================================================================================================================

node {
    version = "24.20.0"
    pnpmVersion = "12.30.1"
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
    inputs.file(frontendDir.resolve("vite.config.ts")).optional()
    outputs.dir(frontendDir.resolve("dist"))
}

// =====================================================================================================================
// Java
// =====================================================================================================================

val jsign = configurations.create("jsign")

repositories {
    mavenCentral()
    maven("https://maven.zyneonstudios.com/snapshots") { name = "zyneonapex-snapshots" }
    maven("https://maven.zyneonstudios.com/releases") { name = "zyneonapex-releases" }
}

dependencies {
    implementation("tools.jackson.core:jackson-databind:3.3.1")
    implementation("com.zyneonstudios.apex:jauri-webview:0.45")
    implementation("org.xerial:sqlite-jdbc:3.55.0.0")

    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")

    jsign("net.jsign:jsign:7.5")
}

tasks.test {
    useJUnitPlatform()
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

val compileLegacyAgent = tasks.register<JavaCompile>("compileLegacyAgent") {
    source = fileTree("src/legacy/java") { include("**/*.java") }
    classpath = files()
    destinationDirectory.set(layout.buildDirectory.dir("classes/legacyAgent"))
    javaCompiler.set(javaToolchains.compilerFor { languageVersion.set(JavaLanguageVersion.of(25)) })
    options.release.set(8)
}

val legacyAgentJar = tasks.register<Jar>("legacyAgentJar") {
    dependsOn(compileLegacyAgent)
    archiveFileName.set("nex-legacy-agent.jar")
    destinationDirectory.set(layout.buildDirectory.dir("generated/legacy"))
    from(compileLegacyAgent.flatMap { it.destinationDirectory })
    manifest.attributes("Premain-Class" to "com.zyneonstudios.apex.nexapp.legacy.LegacyPatchAgent")
}

// The thin jar for the native packages: the dependencies sit next to it in lib/ (see prepareJpackageInput). It isn't
// runnable on its own, so it stays out of build/libs, where only the runnable fatJar lies.
tasks.jar {
    archiveFileName.set("nexapp.jar")
    destinationDirectory.set(layout.buildDirectory.dir("thin"))
    val runtimeClasspath = configurations.runtimeClasspath
    inputs.files(runtimeClasspath)
    manifest {
        attributes(
            "Main-Class" to appMainClass,
            "Enable-Native-Access" to "ALL-UNNAMED",
            "Implementation-Version" to appVersion
        )
    }
    doFirst {
        manifest.attributes("Class-Path" to runtimeClasspath.get().joinToString(" ") { "lib/" + it.name })
    }
}

// The platform independent jar of the release, started with java -jar: app and dependencies in one file
val fatJar = tasks.register<Jar>("fatJar") {
    description = "Builds the runnable jar with all dependencies"
    group = "build"
    archiveFileName.set("nex-app-$appVersion.jar")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(sourceSets.main.map { it.output })
    val runtimeClasspath = configurations.runtimeClasspath
    dependsOn(runtimeClasspath)
    from(runtimeClasspath.map { files -> files.map { if (it.isDirectory) it else zipTree(it) } }) {
        exclude("module-info.class", "META-INF/versions/*/module-info.class", "META-INF/*.SF", "META-INF/*.DSA",
            "META-INF/*.RSA", "META-INF/*.EC", "META-INF/MANIFEST.MF", "META-INF/INDEX.LIST")
    }
    manifest {
        attributes(
            "Main-Class" to appMainClass,
            "Enable-Native-Access" to "ALL-UNNAMED",
            "Multi-Release" to "true",
            "Implementation-Version" to appVersion
        )
    }
}

tasks.assemble {
    dependsOn(fatJar)
}

tasks.processResources {
    dependsOn(buildFrontend, legacyAgentJar)
    into("legacy") { from(legacyAgentJar.flatMap { it.archiveFile }) }
    into("static") { from(frontendDir.resolve("dist")) }
    val tokens = mapOf(
        "project.version" to appVersion,
        "apex.name" to apexName,
        "apex.type" to apexType,
        "build.number" to buildNumber,
        "curseforge.token" to curseforgeToken,
        "discord.app.id" to discordAppId,
        "discord.app.dev.id" to discordAppDevId,
        "microsoft.client.id" to microsoftClientId
    )
    inputs.properties(tokens)
    filesMatching("**/bootstrap.properties") {
        filter<ReplaceTokens>("tokens" to tokens)
    }
}

// =====================================================================================================================
// Development: vite dev server, dev and devWatch
// =====================================================================================================================

val viteProcess = AtomicReference<Process?>(null)
val vitePidFile = layout.buildDirectory.file("vite.pid").get().asFile

fun viteAnswers(): Boolean {
    return InetAddress.getAllByName("localhost").any { address ->
        try {
            Socket().use {
                it.connect(InetSocketAddress(address, 5278), 500)
                true
            }
        } catch (e: IOException) {
            false
        }
    }
}

val startVite = tasks.register("startVite") {
    group = "application"
    description = "Starts the vite dev server in the background, shows its log and waits until it accepts connections"
    dependsOn(installFrontend)
    doLast {
        if (viteAnswers()) {
            val own = if (vitePidFile.isFile) "started by an earlier dev run, stopped afterwards" else "not started by the build, left running afterwards"
            logger.lifecycle("[vite] A dev server already answers on port 5278, using it ($own)")
            return@doLast
        }
        val pnpmCmd = if (isWindows) "pnpm.cmd" else "pnpm"
        val builder = ProcessBuilder(pnpmCmd, "run", "dev")
            .directory(frontendDir)
            .redirectErrorStream(true)
        builder.environment()["NO_COLOR"] = "1"
        val process = builder.start()
        viteProcess.set(process)
        vitePidFile.parentFile.mkdirs()
        vitePidFile.writeText("${process.pid()}\n${process.toHandle().info().startInstant().map { it.toEpochMilli() }.orElse(0L)}")
        Thread {
            process.inputStream.bufferedReader().forEachLine { logger.lifecycle("[vite] $it") }
        }.apply {
            isDaemon = true
            name = "vite-log"
            start()
        }
        val deadline = System.currentTimeMillis() + 60_000
        var ready = false
        while (!ready && System.currentTimeMillis() < deadline) {
            if (!process.isAlive) {
                throw GradleException("The vite dev server exited with code ${process.exitValue()}, see the [vite] log above")
            }
            ready = viteAnswers()
            if (!ready) {
                Thread.sleep(250)
            }
        }
        if (!ready) {
            throw GradleException("The vite dev server did not accept connections on port 5278 within 60 seconds")
        }
    }
}

val stopVite = tasks.register("stopVite") {
    group = "application"
    description = "Stops the vite dev server this build or an earlier dev run started"
    doLast {
        var handle: ProcessHandle? = viteProcess.getAndSet(null)?.toHandle()
        if (handle == null && vitePidFile.isFile) {
            val lines = vitePidFile.readLines()
            val pid = lines.getOrNull(0)?.toLongOrNull()
            val started = lines.getOrNull(1)?.toLongOrNull() ?: 0L
            val candidate = if (pid == null) null else ProcessHandle.of(pid).orElse(null)
            val candidateStart = candidate?.info()?.startInstant()?.map { it.toEpochMilli() }?.orElse(0L) ?: 0L
            if (candidate != null && candidateStart == started) {
                handle = candidate
            }
        }
        if (handle != null) {
            handle.descendants().forEach { it.destroyForcibly() }
            handle.destroyForcibly()
        }
        vitePidFile.delete()
    }
}

val runApp = tasks.register<JavaExec>("runApp") {
    group = "application"
    description = "Starts the application in development mode with the already running vite dev server as frontend"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set(appMainClass)
    args("-v", "-d", "-p", devDataDir.get().path)
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    jvmArgs(appMemoryOptions)
    if (isMacOS) {
        jvmArgs("-XstartOnFirstThread")
    }
}

tasks.register<JavaExec>("runBuilt") {
    group = "application"
    description = "Starts the application with the built frontend and the memory options of the installers, in development mode with its data in build/run/"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set(appMainClass)
    args("-d", "-p", devDataDir.get().path)
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    jvmArgs(appMemoryOptions)
    if (isMacOS) {
        jvmArgs("-XstartOnFirstThread")
    }
}

tasks.register("dev") {
    group = "application"
    description = "Starts the vite dev server with its log and the application in development mode, stops vite afterwards"
    dependsOn(startVite, runApp)
    finalizedBy(stopVite)
}

runApp.configure {
    mustRunAfter(startVite)
}

val devWatch = tasks.register("devWatch") {
    group = "application"
    description = "Like dev, but recompiles and restarts the app whenever a Java source file changes. Closing the app ends it"
    dependsOn(startVite, tasks.classes)
    finalizedBy(stopVite)
    doLast {
        val launcher = javaToolchains.launcherFor(java.toolchain).get()
        val javac = javaToolchains.compilerFor(java.toolchain).get().executablePath.asFile
        val main = sourceSets.main.get()
        val runtimeFiles = main.runtimeClasspath.files.toList()
        val compileFiles = main.compileClasspath.files.toList()
        val sourceRoot = file("src/main/java").toPath()
        val devRoot = layout.buildDirectory.dir("dev-classes").get().asFile
        devRoot.deleteRecursively()
        devRoot.mkdirs()

        fun pump(process: Process, prefix: String) {
            Thread {
                process.inputStream.bufferedReader().forEachLine { logger.lifecycle("[$prefix] $it") }
            }.apply {
                isDaemon = true
                name = "$prefix-log"
                start()
            }
        }

        fun startApp(classes: File?): Process {
            val command = mutableListOf(launcher.executablePath.asFile.path, "--enable-native-access=ALL-UNNAMED")
            command.addAll(appMemoryOptions)
            if (isMacOS) {
                command.add("-XstartOnFirstThread")
            }
            val classpath = (listOfNotNull(classes) + runtimeFiles).joinToString(File.pathSeparator) { it.path }
            command.addAll(listOf("-cp", classpath, appMainClass, "-v", "-d", "-p", devDataDir.get().path))
            val process = ProcessBuilder(command).directory(projectDir).redirectErrorStream(true).start()
            pump(process, "app")
            return process
        }

        fun stopApp(process: Process) {
            process.destroy()
            if (!process.waitFor(3, TimeUnit.SECONDS)) {
                process.descendants().forEach { it.destroyForcibly() }
                process.destroyForcibly()
                process.waitFor(5, TimeUnit.SECONDS)
            }
        }

        fun compile(output: File): Boolean {
            output.mkdirs()
            val sources = Files.walk(sourceRoot).use { stream ->
                stream.filter { it.toString().endsWith(".java") }.map { it.toString().replace('\\', '/') }.toList()
            }
            val arguments = mutableListOf(
                "-encoding", "UTF-8", "--release", "25", "-proc:none",
                "-cp", compileFiles.joinToString(File.pathSeparator) { it.path.replace('\\', '/') },
                "-d", output.path.replace('\\', '/')
            )
            arguments.addAll(sources)
            val argumentFile = File(devRoot, "javac-${output.name}.args")
            argumentFile.writeText(arguments.joinToString("\n") { "\"" + it + "\"" })
            val process = ProcessBuilder(javac.path, "@" + argumentFile.path).directory(projectDir).redirectErrorStream(true).start()
            pump(process, "javac")
            return process.waitFor() == 0
        }

        val watcher = sourceRoot.fileSystem.newWatchService()
        fun register(directory: Path) {
            Files.walk(directory).use { stream ->
                stream.filter { Files.isDirectory(it) }.forEach {
                    it.register(watcher, StandardWatchEventKinds.ENTRY_CREATE, StandardWatchEventKinds.ENTRY_MODIFY, StandardWatchEventKinds.ENTRY_DELETE)
                }
            }
        }
        register(sourceRoot)

        var generation = 0
        var app = startApp(null)
        logger.lifecycle("[dev] Watching src/main/java, the app restarts after a change. Close the app to stop.")
        try {
            while (true) {
                val key = watcher.poll(500, TimeUnit.MILLISECONDS)
                if (key == null) {
                    if (!app.isAlive) {
                        logger.lifecycle("[dev] The app was closed, stopping")
                        break
                    }
                    continue
                }
                var changed = false
                var pending: WatchKey? = key
                while (pending != null) {
                    for (event in pending.pollEvents()) {
                        val path = (pending.watchable() as Path).resolve(event.context() as Path)
                        if (Files.isDirectory(path)) {
                            register(path)
                        }
                        if (path.toString().endsWith(".java")) {
                            changed = true
                        }
                    }
                    pending.reset()
                    pending = watcher.poll(400, TimeUnit.MILLISECONDS)
                }
                if (!changed) {
                    continue
                }
                generation++
                val output = File(devRoot, generation.toString())
                logger.lifecycle("[dev] Source change detected, compiling")
                if (!compile(output)) {
                    logger.lifecycle("[dev] Compilation failed, the running app stays as it is")
                    continue
                }
                stopApp(app)
                app = startApp(output)
                devRoot.listFiles()?.filter { it.isDirectory && it.name != generation.toString() }?.forEach { it.deleteRecursively() }
                logger.lifecycle("[dev] Restarted with change $generation")
            }
        } finally {
            stopApp(app)
            watcher.close()
        }
    }
}

// =====================================================================================================================
// JavaDoc, published to docs/ for GitHub Pages
// =====================================================================================================================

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

// =====================================================================================================================
// Native packages, shared by all systems
// =====================================================================================================================

fun jdkTool(name: String): Provider<String> = javaToolchains.compilerFor {
    languageVersion = JavaLanguageVersion.of(25)
}.map { it.metadata.installationPath.file("bin/$name").asFile.absolutePath }

fun commandAvailable(command: String): Boolean = providers.gradleProperty("nexapp.tool.$command").isPresent ||
        System.getenv("PATH").orEmpty().split(File.pathSeparator).any { File(it, command).canExecute() }

fun commandPath(command: String): String = providers.gradleProperty("nexapp.tool.$command").orElse(command).get()

val jpackagePath = jdkTool("jpackage")
val jpackageInput = layout.buildDirectory.dir("jpackage-input")
val windowsDir = layout.buildDirectory.dir("windows")
val macosDir = layout.buildDirectory.dir("macos")
val linuxDir = layout.buildDirectory.dir("linux")
// The same memory options as every development run, see appMemoryOptions
val commonJavaOptions = (listOf("--enable-native-access=ALL-UNNAMED") + appMemoryOptions).flatMap { listOf("--java-options", it) }
// Jackson loads java.xml at runtime, and app.status uses jdk.management to report physical memory.
val jlinkOptions = listOf(
    "--add-modules", "java.base,java.net.http,java.sql,java.xml,jdk.httpserver,jdk.management",
    "--jlink-options", "--strip-debug --no-man-pages --no-header-files --generate-cds-archive"
)

val prepareJpackageInput = tasks.register<Sync>("prepareJpackageInput") {
    description = "Puts the thin app jar and its dependencies (lib/) together as input of jpackage"
    group = "distribution"
    from(tasks.jar)
    into("lib") { from(configurations.runtimeClasspath) }
    into(jpackageInput)
}

fun Exec.jpackageAppImage(destination: Provider<Directory>, vararg extra: String) {
    dependsOn(prepareJpackageInput)
    group = "distribution"
    executable = jpackagePath.get()
    inputs.dir(jpackageInput)
    inputs.property("jlinkOptions", jlinkOptions)
    outputs.dir(destination)
    // The old image goes first. Windows can keep a launcher that just ran locked for a while, then the image is moved
    // aside (a locked file can still be renamed) and deleted at a later build.
    doFirst {
        val folder = destination.get().asFile
        val imageName = if (isMacOS) "$appName.app" else appName
        folder.listFiles { file -> file.name.startsWith("$imageName.old-") }?.forEach { it.deleteRecursively() }
        val image = folder.resolve(imageName)
        if (!image.deleteRecursively() && image.exists()) {
            val aside = folder.resolve("$imageName.old-${System.currentTimeMillis()}")
            if (!image.renameTo(aside)) throw GradleException("Couldn't delete or move ${image.absolutePath}, is the app still running from there?")
            logger.lifecycle("Moved the locked old image aside: ${aside.name}")
        }
    }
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

val nexskinMimeType = "application/x-nexskin"
val nexskinDescription = "NEX App Skin"
val nexpackMimeType = "application/x-nexpack"
val nexpackDescription = "NEX App Modpack"
// Modpacks of other formats the app imports too; it only offers itself for them, the user chooses the default app
val mrpackMimeType = "application/x-modrinth-modpack+zip"
val mrpackDescription = "Modrinth Modpack"
val zipMimeType = "application/zip"

// The file types the app opens: skins open the skin editor, modpacks are imported into the library
fun nexMimeInfo(icon: String) = """
    <?xml version="1.0" encoding="UTF-8"?>
    <mime-info xmlns="http://www.freedesktop.org/standards/shared-mime-info">
      <mime-type type="$nexskinMimeType">
        <comment>$nexskinDescription</comment>
        <sub-class-of type="application/zip"/>
        <icon name="$icon"/>
        <glob pattern="*.nexskin"/>
      </mime-type>
      <mime-type type="$nexpackMimeType">
        <comment>$nexpackDescription</comment>
        <sub-class-of type="application/zip"/>
        <icon name="$icon"/>
        <glob pattern="*.nexpack"/>
      </mime-type>
      <mime-type type="$mrpackMimeType">
        <comment>$mrpackDescription</comment>
        <sub-class-of type="application/zip"/>
        <glob pattern="*.mrpack"/>
      </mime-type>
    </mime-info>
""".trimIndent() + "\n"

/**
 * Writes the jpackage file association files of .nexskin and .nexpack (Windows). .mrpack and .zip are only offered
 * under "Open with" there, see main.wxs, so the app never becomes their default without the user choosing it.
 *
 * @param dir  the folder to write them to
 * @param icon the icon of the files
 * @return the files, each passed with --file-associations
 */
fun writeFileAssociations(dir: File, icon: File): List<File> {
    dir.mkdirs()
    val types = listOf(Triple("nexskin", nexskinMimeType, nexskinDescription), Triple("nexpack", nexpackMimeType, nexpackDescription))
    return types.map { (extension, mime, description) ->
        dir.resolve("$extension.properties").apply {
            writeText("extension=$extension\nmime-type=$mime\ndescription=$description\nicon=${icon.absolutePath.replace("\\", "/")}\n")
        }
    }
}

/**
 * Adds the file types to the Info.plist of the app bundle: jpackage only writes file associations into an app image
 * it builds itself, and it can't offer the app for a type that macOS already knows (.zip). NEX App owns .nexskin and
 * .nexpack, .mrpack and .zip only list it as alternative app. The bundle is signed again (ad hoc) afterwards because
 * the change breaks the signature jpackage made.
 *
 * @param plist the Info.plist of the bundle
 */
fun addMacDocumentTypes(plist: File) {
    val text = plist.readText()
    if (text.contains("CFBundleDocumentTypes")) return
    val icon = Regex("<key>CFBundleIconFile</key>\\s*<string>([^<]*)</string>").find(text)?.groupValues?.get(1)
    val iconEntry = if (icon == null) "" else "<key>CFBundleTypeIconFile</key><string>$icon</string>"
    fun documentType(name: String, role: String, rank: String, type: String, withIcon: Boolean) =
        "<dict><key>CFBundleTypeName</key><string>$name</string><key>CFBundleTypeRole</key><string>$role</string>" +
            "<key>LSHandlerRank</key><string>$rank</string><key>LSItemContentTypes</key><array><string>$type</string></array>" +
            (if (withIcon) iconEntry else "") + "</dict>"
    fun typeDeclaration(type: String, description: String, extension: String, mime: String, withIcon: Boolean) =
        "<dict><key>UTTypeIdentifier</key><string>$type</string><key>UTTypeDescription</key><string>$description</string>" +
            "<key>UTTypeConformsTo</key><array><string>public.zip-archive</string><string>public.data</string></array>" +
            (if (withIcon && icon != null) "<key>UTTypeIconFile</key><string>$icon</string>" else "") +
            "<key>UTTypeTagSpecification</key><dict><key>public.filename-extension</key><array><string>$extension</string></array>" +
            "<key>public.mime-type</key><array><string>$mime</string></array></dict></dict>"
    val entries = """
        <key>CFBundleDocumentTypes</key>
        <array>
        ${documentType(nexskinDescription, "Editor", "Owner", "$appId.nexskin", true)}
        ${documentType(nexpackDescription, "Viewer", "Owner", "$appId.nexpack", true)}
        ${documentType(mrpackDescription, "Viewer", "Alternate", "com.modrinth.mrpack", false)}
        ${documentType("ZIP archive", "Viewer", "Alternate", "public.zip-archive", false)}
        </array>
        <key>UTExportedTypeDeclarations</key>
        <array>
        ${typeDeclaration("$appId.nexskin", nexskinDescription, "nexskin", nexskinMimeType, true)}
        ${typeDeclaration("$appId.nexpack", nexpackDescription, "nexpack", nexpackMimeType, true)}
        </array>
        <key>UTImportedTypeDeclarations</key>
        <array>
        ${typeDeclaration("com.modrinth.mrpack", mrpackDescription, "mrpack", mrpackMimeType, false)}
        </array>
    """.trimIndent()
    val end = text.lastIndexOf("</dict>")
    if (end < 0) throw GradleException("Unexpected Info.plist: ${plist.absolutePath}")
    plist.writeText(text.substring(0, end) + entries + "\n" + text.substring(end))
}

/**
 * @return the SHA-256 of a file as lower case hex
 */
fun sha256(file: File): String = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

// =====================================================================================================================
// Windows: signed app, .exe installer (jpackage with our WiX sources) and portable .zip
// =====================================================================================================================

tasks.register<Exec>("buildWindowsBinary") {
    description = "Builds the native Windows application using jpackage"
    onlyIf { isWindows }
    jpackageAppImage(windowsDir, "--icon", file("src/main/resources/icon.ico").absolutePath)
}

// The measurement (Gradle task measure): the real Windows launcher of an app image of its own (build/measure, so an
// open terminal or Explorer in build/windows doesn't block it) in a fresh data folder (build/measurement/data). The
// app only measures itself with --measure, a normal start (development mode too) never does.
val measureDir = layout.buildDirectory.dir("measure")
val measurementDir = layout.buildDirectory.dir("measurement")
val buildMeasureBinary = tasks.register<Exec>("buildMeasureBinary") {
    description = "Builds a Windows app image in build/measure for the task measure"
    onlyIf { isWindows }
    jpackageAppImage(measureDir, "--icon", file("src/main/resources/icon.ico").absolutePath)
}

// Starts the launcher with --measure <step> and waits until the app quit by itself (the frontend drives the step, see
// measure.ts, the backend stops after 20 minutes at the latest).
fun measureStep(launcher: File, dataDirectory: File, step: String) {
    val started = System.currentTimeMillis()
    val process = ProcessBuilder(launcher.absolutePath, "-p", dataDirectory.absolutePath, "--measure", step)
        .inheritIO()
        .start()
    if (!process.waitFor(25, TimeUnit.MINUTES)) {
        process.descendants().forEach { it.destroyForcibly() }
        process.destroyForcibly()
        throw GradleException("The measurement step $step didn't end within 25 minutes")
    }
    val seconds = (System.currentTimeMillis() - started) / 100 / 10.0
    logger.lifecycle("Measurement step $step: $seconds s (exit code ${process.exitValue()})")
    if (process.exitValue() != 0) logger.warn("The measurement step $step ended with exit code ${process.exitValue()}")
    Thread.sleep(2_000)
}

// Reads the session files the steps wrote (one per start, the first is the preparing first start) and returns the
// report: per value the first start, the value of every run in order (the median of a run for values it measured
// more than once, like the tabs), then median, minimum and maximum over all values of all measured runs.
fun measureReport(metrics: File, runs: Int): String {
    val files = metrics.listFiles { file -> file.name.endsWith(".jsonl") }?.sortedBy { it.name } ?: emptyList()
    if (files.isEmpty()) throw GradleException("The measurement wrote no files into ${metrics.absolutePath}")
    val slurper = groovy.json.JsonSlurper()
    val session = slurper.parseText(files.first().readLines().first()) as Map<*, *>
    fun values(file: File): Map<String, List<Double>> {
        val found = linkedMapOf<String, MutableList<Double>>()
        file.readLines().filter { it.isNotBlank() }.forEach { line ->
            val event = slurper.parseText(line) as Map<*, *>
            when (event["type"]) {
                "mark" -> found.getOrPut("startup|${event["name"]}|ms") { mutableListOf() }.add((event["ms"] as Number).toDouble())
                "measure" -> event.forEach { (key, value) ->
                    if (key !in setOf("type", "at", "phase", "name") && value is Number) {
                        found.getOrPut("${event["phase"]}|${event["name"]}|$key") { mutableListOf() }.add(value.toDouble())
                    }
                }
            }
        }
        return found
    }
    val first = values(files.first())
    val measured = files.drop(1).map { values(it) }
    val failed = measured.count { run -> run.keys.any { it.startsWith("failed|") } || run.keys.none { it.startsWith("pack|") } }
    val keys = (first.keys + measured.flatMap { it.keys }).distinct().filter { !it.startsWith("failed|") }
    fun format(value: Double?): String = when {
        value == null -> "–"
        value >= 100 || value == Math.floor(value) -> Math.round(value).toString()
        else -> (Math.round(value * 10) / 10.0).toString()
    }
    val lines = mutableListOf(
        "# Measurement ${LocalDateTime.now().withNano(0)}",
        "",
        "${measured.size} measured runs (asked for $runs), $failed of them incomplete. First start: the preparing start in a fresh data folder (setup page). Java ${session["javaVersion"]} on ${session["os"]}, app image of build/measure.",
        "",
        "| Phase | What | Value | First start | Per run | Median | Min | Max | n |",
        "|---|---|---|---|---|---|---|---|---|"
    )
    fun median(values: List<Double>): Double? {
        val sorted = values.sorted()
        return if (sorted.isEmpty()) null else if (sorted.size % 2 == 1) sorted[sorted.size / 2] else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2
    }
    for (key in keys) {
        val (phase, name, value) = key.split("|", limit = 3)
        val pooled = measured.flatMap { it[key] ?: emptyList() }.sorted()
        val perRun = measured.joinToString(" / ") { format(median(it[key] ?: emptyList())) }
        lines.add("| $phase | $name | $value | ${format(first[key]?.firstOrNull())} | $perRun | ${format(median(pooled))} | ${format(pooled.firstOrNull())} | ${format(pooled.lastOrNull())} | ${pooled.size} |")
    }
    return lines.joinToString("\n") + "\n"
}

tasks.register("measure") {
    group = "application"
    description = "Measures the app image in a fresh data folder: a first start that prepares it, then -Pruns (default 5) runs of startup, pages, tabs, export and import, report in build/measurement/report.md"
    onlyIf { isWindows }
    dependsOn(buildMeasureBinary)
    val launcher = measureDir.map { it.file("$appName/$appName.exe").asFile }
    val dataDirectory = measurementDir.map { it.dir("data").asFile }
    val report = measurementDir.map { it.file("report.md").asFile }
    val runs = providers.gradleProperty("runs").map { it.toInt() }.orElse(5)
    doLast {
        val data = dataDirectory.get()
        if (!data.deleteRecursively() && data.exists()) throw GradleException("Couldn't delete ${data.absolutePath}, is a measured app still running?")
        measureStep(launcher.get(), data, "prepare")
        repeat(runs.get()) { measureStep(launcher.get(), data, "run") }
        val text = measureReport(data.resolve("metrics"), runs.get())
        report.get().writeText(text)
        logger.lifecycle(text)
        logger.lifecycle("Report: ${report.get().absolutePath}")
    }
}

// The arm64 launcher of jpackage points to an empty certificate table, which Jsign can't replace. Clearing the
// entry (and cutting off the empty table at the end of the file) lets Jsign append a new table instead.
fun clearEmptyCertificateTable(file: File) {
    if (!file.name.endsWith(".exe", ignoreCase = true)) return
    RandomAccessFile(file, "rw").use { pe ->
        fun int32(position: Long): Int {
            val bytes = ByteArray(4)
            pe.seek(position)
            pe.readFully(bytes)
            return bytes.foldIndexed(0) { index, value, byte -> value or ((byte.toInt() and 0xFF) shl (8 * index)) }
        }
        val header = int32(0x3C).toLong()
        if (int32(header) != 0x00004550) return
        val magic = int32(header + 24) and 0xFFFF
        val entry = header + 24 + (if (magic == 0x20B) 112 else 96) + 4 * 8
        val address = int32(entry).toLong() and 0xFFFFFFFFL
        val size = int32(entry + 4).toLong() and 0xFFFFFFFFL
        if (address == 0L) return
        val atEnd = address + size == pe.length()
        val empty = size < 8 || address + 4 > pe.length() || int32(address) == 0
        if (!empty && atEnd) {
            logger.lifecycle("Kept the certificate table of ${file.name} (address $address, size $size)")
            return
        }
        pe.seek(entry)
        pe.write(ByteArray(8))
        if (atEnd) pe.setLength(address)
        logger.lifecycle("Removed the broken certificate table of ${file.name} (address $address, size $size)")
    }
}

fun registerSignTask(taskName: String, what: String, dependsOnTask: Any, targetFiles: () -> List<File>) =
    tasks.register<JavaExec>(taskName) {
        group = "distribution"
        description = "Signs $what with Jsign (needs cert.pfx and sign.cert.password)"
        dependsOn(dependsOnTask)
        classpath = jsign
        mainClass = "net.jsign.JsignCLI"
        onlyIf { certFile.exists() && certPassword != "UNSET" }
        doFirst {
            val existingFiles = targetFiles().filter { it.exists() }
            existingFiles.forEach { file ->
                file.setWritable(true)
                clearEmptyCertificateTable(file)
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

val signWindowsBinary = registerSignTask("signWindowsBinary", "the Windows launcher", "buildWindowsBinary") {
    listOf(windowsDir.get().file("$appName/$appName.exe").asFile)
}

// The WiX sources and the installer images (src/main/packaging/windows) go through build/windows/resources: the WiX
// sources get the absolute path of that folder for @NEX_PACKAGING_DIR@, so WiX finds the images wherever jpackage runs it.
val windowsResources = layout.buildDirectory.dir("windows/resources")

val prepareWindowsResources = tasks.register<Sync>("prepareWindowsResources") {
    description = "Copies the WiX sources and installer images for jpackage, with the path of the images filled in"
    group = "distribution"
    val packagingDir = windowsResources.get().asFile.absolutePath
    from("src/main/packaging/windows")
    into(windowsResources)
    inputs.property("packagingDir", packagingDir)
    filesMatching("*.wxs") {
        filter { line: String -> line.replace("@NEX_PACKAGING_DIR@", packagingDir) }
    }
}

val buildWindowsInstaller = tasks.register<Exec>("buildWindowsInstaller") {
    description = "Builds the Windows .exe installer using jpackage and WiX"
    onlyIf { isWindows }
    dependsOn("buildWindowsBinary", signWindowsBinary, prepareWindowsResources)
    val associations = windowsDir.get().dir("associations").asFile
    doFirst {
        writeFileAssociations(associations, file("src/main/resources/icon.ico"))
    }
    jpackageInstaller(
        "exe", windowsDir, appName, windowsDir.map { it.dir("installers") },
        "--resource-dir", windowsResources.get().asFile.absolutePath,
        "--icon", file("src/main/resources/setup.ico").absolutePath,
        "--file-associations", associations.resolve("nexskin.properties").absolutePath,
        "--file-associations", associations.resolve("nexpack.properties").absolutePath,
        "--win-dir-chooser",
        "--win-shortcut",
        "--win-menu",
        "--win-menu-group", apexVendor,
        "--win-upgrade-uuid", installerUUID
    )
}

val signWindowsInstaller = registerSignTask("signWindowsInstaller", "the Windows installer", buildWindowsInstaller) {
    windowsDir.get().dir("installers").asFile.listFiles { _, name -> name.endsWith(".exe") }?.toList() ?: emptyList()
}

tasks.register<Zip>("buildWindowsZip") {
    description = "Packs the signed Windows application into a portable .zip"
    group = "distribution"
    onlyIf { isWindows }
    dependsOn("buildWindowsBinary", signWindowsBinary)
    archiveFileName = "$releaseBase.zip"
    destinationDirectory = windowsDir.map { it.dir("installers") }
    from(windowsDir.map { it.dir(appName) }) {
        into(appName)
    }
}

// =====================================================================================================================
// macOS: .app, .dmg and .pkg
// =====================================================================================================================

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
    doLast {
        val app = macosDir.get().asFile.resolve("$appName.app")
        addMacDocumentTypes(app.resolve("Contents/Info.plist"))
        val signed = ProcessBuilder("codesign", "--force", "--deep", "--sign", "-", app.absolutePath).inheritIO().start().waitFor()
        if (signed != 0) throw GradleException("codesign failed with exit code $signed")
    }
}

tasks.register<Exec>("buildMacInstaller") {
    description = "Builds a native macOS .dmg using jpackage"
    onlyIf { isMacOS }
    dependsOn("buildMacBinary")
    jpackageInstaller("dmg", macosDir, "$appName.app", macosDir.map { it.dir("installers") })
}

tasks.register<Exec>("buildMacPkg") {
    description = "Builds a native macOS .pkg installer using jpackage"
    onlyIf { isMacOS }
    dependsOn("buildMacBinary")
    mustRunAfter("buildMacInstaller")
    jpackageInstaller("pkg", macosDir, "$appName.app", macosDir.map { it.dir("installers") })
}

tasks.register("buildMacInstallers") {
    group = "distribution"
    description = "Builds the native macOS installers (.dmg and .pkg) using jpackage"
    dependsOn("buildMacInstaller", "buildMacPkg")
}

// =====================================================================================================================
// Linux: .deb, .rpm, .tar.gz, AppImage and Flatpak
// =====================================================================================================================

val linuxIcon = file("src/main/resources/icon.png")
val linuxInstallers = linuxDir.map { it.dir("installers") }

tasks.register<Exec>("buildLinuxBinary") {
    description = "Builds the native Linux application using jpackage"
    onlyIf { isLinux }
    jpackageAppImage(linuxDir, "--icon", linuxIcon.absolutePath)
}

val linuxResources = layout.buildDirectory.dir("linux/resources")
// Filled into the templates in src/main/packaging/linux (@NAME@)
val linuxTokens = mapOf(
    "APP_PACKAGE" to appPackage,
    "APP_FILE_NAME" to appName.replace(" ", "_"),
    "MIME_TYPE" to nexskinMimeType,
    "MIME_DESCRIPTION" to nexskinDescription,
    "PACK_MIME_TYPE" to nexpackMimeType,
    "PACK_MIME_DESCRIPTION" to nexpackDescription,
    "MRPACK_MIME_TYPE" to mrpackMimeType,
    "MRPACK_MIME_DESCRIPTION" to mrpackDescription,
    "ZIP_MIME_TYPE" to zipMimeType
)

// jpackage resources for .deb and .rpm (src/main/packaging/linux): the desktop entry template, the deb scripts and the
// rpm spec install the menu entry, the icon and the .nexskin file type, which link the window to its menu entry and icon
val prepareLinuxResources = tasks.register<Sync>("prepareLinuxResources") {
    description = "Fills in the jpackage desktop entry template, deb scripts and rpm spec and adds the icon"
    group = "distribution"
    onlyIf { isLinux }
    inputs.properties(linuxTokens)
    from("src/main/packaging/linux") {
        filter<FixCrLfFilter>("eol" to FixCrLfFilter.CrLf.newInstance("lf"))
        filter<ReplaceTokens>("tokens" to linuxTokens)
        rename("app.desktop", "$appName.desktop")
        rename("app.spec", "$appPackage.spec")
        filesMatching(listOf("postinst", "prerm")) {
            permissions { unix("rwxr-xr-x") }
        }
    }
    from(linuxIcon) {
        rename { "$appName.png" }
        filePermissions { unix("rw-r--r--") }
    }
    into(linuxResources)
}

tasks.register<Exec>("buildLinuxDeb") {
    description = "Builds a .deb package using jpackage (needs dpkg-deb and fakeroot)"
    onlyIf { isLinux && commandAvailable("dpkg-deb") }
    dependsOn("buildLinuxBinary", prepareLinuxResources)
    jpackageInstaller(
        "deb", linuxDir, appName, linuxInstallers,
        "--linux-package-name", appPackage,
        "--linux-shortcut",
        "--linux-menu-group", "Game",
        "--linux-app-category", "games",
        "--linux-package-deps", "libgtk-4-1, libwebkitgtk-6.0-4, libsecret-1-0",
        "--resource-dir", linuxResources.get().asFile.absolutePath
    )
}

tasks.register<Exec>("buildLinuxRpm") {
    description = "Builds a .rpm package for Fedora, openSUSE and other RPM based distributions using jpackage (needs rpmbuild)"
    onlyIf { isLinux && commandAvailable("rpmbuild") }
    dependsOn("buildLinuxBinary", prepareLinuxResources)
    jpackageInstaller(
        "rpm", linuxDir, appName, linuxInstallers,
        "--linux-package-name", appPackage,
        "--linux-shortcut",
        "--linux-menu-group", "Game",
        "--linux-rpm-license-type", "GPL-3.0-only",
        "--linux-package-deps", "libgtk-4.so.1()(64bit), libwebkitgtk-6.0.so.4()(64bit), libsecret-1.so.0()(64bit)",
        "--resource-dir", linuxResources.get().asFile.absolutePath
    )
}

tasks.register<Tar>("buildLinuxTar") {
    description = "Packs the native Linux application into a .tar.gz"
    group = "distribution"
    onlyIf { isLinux }
    dependsOn("buildLinuxBinary")
    archiveFileName = "$releaseBase.tar.gz"
    destinationDirectory = linuxInstallers
    compression = Compression.GZIP
    useFileSystemPermissions()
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
    MimeType=$nexskinMimeType;$nexpackMimeType;$mrpackMimeType;$zipMimeType;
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
    from(linuxIcon) { rename { ".DirIcon" } }
    from(linuxIcon) {
        into("usr/share/icons/hicolor/256x256/apps")
        rename { "$appPackage.png" }
    }
    into(appImageDir)
    doLast {
        val dir = appImageDir.get().asFile
        dir.resolve("$appPackage.desktop").writeText(desktopEntry("AppRun", appPackage))
        dir.resolve("usr/share/mime/packages/$appPackage.xml").apply { parentFile.mkdirs() }.writeText(nexMimeInfo(appPackage))
        dir.resolve("AppRun").apply {
            writeText("#!/bin/sh\nHERE=\"$(dirname \"$(readlink -f \"$0\")\")\"\nexec \"\$HERE/bin/$appName\" \"$@\"\n")
            setExecutable(true, false)
        }
    }
}

tasks.register<Exec>("buildLinuxAppImage") {
    description = "Builds an AppImage (needs appimagetool on the PATH or -Pnexapp.tool.appimagetool=<path>, optionally -Pnexapp.appimage.runtime=<file>)"
    group = "distribution"
    onlyIf { isLinux && commandAvailable("appimagetool") }
    dependsOn(prepareLinuxAppImage)
    doFirst { linuxInstallers.get().asFile.mkdirs() }
    environment("ARCH", if (hostArch == "arm64") "aarch64" else "x86_64")
    executable = commandPath("appimagetool")
    val runtimeFile = providers.gradleProperty("nexapp.appimage.runtime").orNull
    if (runtimeFile != null) args("--runtime-file", file(runtimeFile).absolutePath)
    args(appImageDir.get().asFile.absolutePath, linuxInstallers.get().file("$releaseBase.AppImage").asFile.absolutePath)
}

val flatpakDir = layout.buildDirectory.dir("linux/flatpak")

val prepareLinuxFlatpak = tasks.register("prepareLinuxFlatpak") {
    description = "Writes the Flatpak manifest"
    group = "distribution"
    onlyIf { isLinux }
    dependsOn("buildLinuxTar")
    val archive = linuxInstallers.map { it.file("$releaseBase.tar.gz") }
    outputs.dir(flatpakDir)
    doLast {
        val dir = flatpakDir.get().asFile.apply { mkdirs() }
        linuxIcon.copyTo(dir.resolve("$appId.png"), overwrite = true)
        dir.resolve("$appId.desktop").writeText(desktopEntry(appPackage, appId))
        dir.resolve("$appId.xml").writeText(nexMimeInfo(appId))
        dir.resolve("$appId.yml").writeText(
            """
            app-id: $appId
            runtime: org.gnome.Platform
            runtime-version: '${providers.gradleProperty("nexapp.flatpak.runtime").orElse("50").get()}'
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
                  - install -Dm644 $appId.xml /app/share/mime/packages/$appId.xml
                sources:
                  - type: archive
                    path: ${archive.get().asFile.absolutePath}
                    dest: app
                  - type: file
                    path: $appId.desktop
                  - type: file
                    path: $appId.png
                  - type: file
                    path: $appId.xml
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
    val bundle = linuxInstallers.get().file("$releaseBase.flatpak").asFile.absolutePath
    commandLine(
        "sh", "-c",
        "${commandPath("flatpak-builder")} --user --install-deps-from=flathub --force-clean --repo=repo build $appId.yml && flatpak build-bundle --runtime-repo=https://dl.flathub.org/repo/flathub.flatpakrepo repo '$bundle' $appId"
    )
}

tasks.register("buildLinuxInstallers") {
    group = "distribution"
    description = "Builds every Linux package whose tools are installed (.deb, .rpm, .tar.gz, AppImage, Flatpak)"
    dependsOn("buildLinuxDeb", "buildLinuxRpm", "buildLinuxTar", "buildLinuxAppImage", "buildLinuxFlatpak")
}

// =====================================================================================================================
// Release: all packages of this system, renamed and listed in a manifest for the release workflow
// =====================================================================================================================

tasks.register("buildDistribution") {
    group = "distribution"
    description = "Builds all packages for the system Gradle runs on"
    when {
        isWindows -> dependsOn(signWindowsInstaller, "buildWindowsZip")
        isMacOS -> dependsOn("buildMacInstallers")
        isLinux -> dependsOn("buildLinuxInstallers")
    }
}

val releaseDir = layout.buildDirectory.dir("release")

/** The release name and the manifest type of each kind of package, by the end of its file name. */
val releaseTypes = listOf(
    ".exe" to ("exe" to "-installer.exe"),
    ".dmg" to ("dmg" to "-installer.dmg"),
    ".pkg" to ("pkg" to "-installer.pkg"),
    ".deb" to ("deb" to "-installer.deb"),
    ".rpm" to ("rpm" to "-installer.rpm"),
    ".zip" to ("zip" to ".zip"),
    ".tar.gz" to ("tar" to ".tar.gz"),
    ".AppImage" to ("appimage" to ".AppImage"),
    ".flatpak" to ("flatpak" to ".flatpak")
)

/**
 * Copies a package into the release folder under its release name.
 *
 * @return its entry in the manifest
 */
fun releaseEntry(target: File, file: File, type: String, name: String): String {
    val copy = file.copyTo(target.resolve(name), overwrite = true)
    return """    {"type": "$type", "name": "$name", "size": ${copy.length()}, "sha256": "${sha256(copy)}"}"""
}

/**
 * Writes the manifest of a release file set, read by the release workflow.
 */
fun writeReleaseManifest(file: File, os: String, arch: String, updaterArch: String, entries: List<String>) {
    file.writeText(
        """
        |{
        |  "name": "$appName",
        |  "version": "$appVersion",
        |  "type": "$apexType",
        |  "build": "$buildNumber",
        |  "os": "$os",
        |  "arch": "$arch",
        |  "updaterArch": "$updaterArch",
        |  "files": [
        |${entries.joinToString(",\n")}
        |  ]
        |}
        """.trimMargin() + "\n"
    )
}

tasks.register("collectRelease") {
    group = "distribution"
    description = "Copies the packages of this system into build/release with their release names and writes a manifest"
    mustRunAfter("buildDistribution", "buildLinuxFlatpak", "buildLinuxRpm", signWindowsInstaller, "buildWindowsZip")
    doLast {
        val target = releaseDir.get().asFile.apply {
            deleteRecursively()
            mkdirs()
        }
        val entries = listOf(windowsDir, macosDir, linuxDir)
            .map { it.get().asFile.resolve("installers") }
            .flatMap { it.listFiles()?.filter(File::isFile) ?: emptyList() }
            .mapNotNull { file ->
                val (type, suffix) = releaseTypes.firstOrNull { file.name.endsWith(it.first) }?.second ?: return@mapNotNull null
                releaseEntry(target, file, type, releaseBase + suffix)
            }
        if (entries.isEmpty()) throw GradleException("No packages found, run buildDistribution first")
        writeReleaseManifest(target.resolve("$releaseBase.json"), releaseOs, releaseArch, hostArch, entries)
        entries.forEach { logger.lifecycle(it.trim()) }
    }
}

tasks.register("collectReleaseJar") {
    group = "distribution"
    description = "Copies the platform independent jar into build/release with its release name and writes a manifest"
    dependsOn(fatJar)
    mustRunAfter("collectRelease")
    val jarFile = fatJar.flatMap { it.archiveFile }
    doLast {
        val target = releaseDir.get().asFile.apply { mkdirs() }
        val entry = releaseEntry(target, jarFile.get().asFile, "jar", "NEX-App-$appVersion.jar")
        writeReleaseManifest(target.resolve("NEX-App-$appVersion-jar.json"), "any", "any", "", listOf(entry))
        logger.lifecycle(entry.trim())
    }
}

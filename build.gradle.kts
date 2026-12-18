import com.github.gradle.node.pnpm.task.PnpmTask
import org.apache.tools.ant.filters.ReplaceTokens
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.UUID
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.WatchKey
import java.nio.file.StandardWatchEventKinds
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

plugins {
    java
    id("com.github.node-gradle.node") version "7.1.0"
}

group = "com.zyneonstudios.apex"
version = "4.0.24"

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
val discordAppDevId = providers.gradleProperty("nexapp.discord.appdevid").orElse("UNSET").get()
val microsoftClientId = providers.gradleProperty("nexapp.microsoft.clientid").orElse("UNSET").get()
val installerUUID = providers.gradleProperty("nexapp.installer.neo").orElse(UUID.randomUUID().toString()).get()
val apexName = "Reditus Magnificus"
val apexType = "alpha"
val apexVendor = "Zyneon Apex"
val buildNumber: String = providers.gradleProperty("nexapp.build").orNull?.takeIf { it.matches(Regex("\\d+")) }
    ?: System.currentTimeMillis().toString()

val appName = "NEX App"
val appId = "com.zyneonstudios.apex.NEXApp"
val appPackage = "nex-app"
val appDescription = "NEX App by Zyneon Apex"
val appMainClass = "com.zyneonstudios.apex.nexapp.Main"
val appVersion = project.version.toString()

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
    implementation("tools.jackson.core:jackson-databind:3.3.0")
    implementation("com.zyneonstudios.apex:jauri-webview:0.45")

    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")

    jsign("net.jsign:jsign:7.5")
}

tasks.test {
    useJUnitPlatform()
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
    args("-v", "-d")
    jvmArgs("--enable-native-access=ALL-UNNAMED")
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
            if (isMacOS) {
                command.add("-XstartOnFirstThread")
            }
            val classpath = (listOfNotNull(classes) + runtimeFiles).joinToString(File.pathSeparator) { it.path }
            command.addAll(listOf("-cp", classpath, appMainClass, "-v", "-d"))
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
val jpackageInput = layout.buildDirectory.dir("jpackage-input")
val windowsDir = layout.buildDirectory.dir("windows")
val macosDir = layout.buildDirectory.dir("macos")
val linuxDir = layout.buildDirectory.dir("linux")
// Desktop limits: the game runs in its own process, the launcher itself needs little heap. The periodic GC returns
// unused heap to the system while the app idles in the background.
val commonJavaOptions = listOf(
    "--java-options", "--enable-native-access=ALL-UNNAMED",
    "--java-options", "-Xms32m",
    "--java-options", "-Xmx128m",
    "--java-options", "-Xss256k",
    "--java-options", "-XX:+UseG1GC",
    "--java-options", "-XX:G1PeriodicGCInterval=5000"
)
// Jackson loads java.xml at runtime, and app.status uses jdk.management to report physical memory.
val jlinkOptions = listOf(
    "--add-modules", "java.base,java.net.http,java.xml,jdk.httpserver,jdk.management",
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

val nexskinMimeType = "application/x-nexskin"
val nexskinDescription = "NEX App Skin"

fun nexskinMimeInfo(icon: String) = """
    <?xml version="1.0" encoding="UTF-8"?>
    <mime-info xmlns="http://www.freedesktop.org/standards/shared-mime-info">
      <mime-type type="$nexskinMimeType">
        <comment>$nexskinDescription</comment>
        <sub-class-of type="application/zip"/>
        <icon name="$icon"/>
        <glob pattern="*.nexskin"/>
      </mime-type>
    </mime-info>
""".trimIndent() + "\n"

// Windows -------------------------------------------------------------------------------------------------------------

tasks.register<Exec>("buildWindowsBinary") {
    description = "Builds the native Windows application using jpackage"
    onlyIf { isWindows }
    jpackageAppImage(windowsDir, "--icon", file("src/main/resources/icon.ico").absolutePath)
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

val installerTasks = listOf("exe").map { type ->
    tasks.register<Exec>("buildWindowsInstaller${type.uppercase()}") {
        description = "Builds a native Windows .$type installer using jpackage"
        onlyIf { isWindows }
        dependsOn("buildWindowsBinary")
        dependsOn("signWindowsBinary")
        dependsOn(prepareWindowsResources)
        val associations = windowsDir.get().file("nexskin.properties").asFile
        doFirst {
            associations.parentFile.mkdirs()
            associations.writeText(
                "extension=nexskin\nmime-type=$nexskinMimeType\ndescription=$nexskinDescription\n" +
                "icon=${file("src/main/resources/icon.ico").absolutePath.replace("\\", "/")}\n"
            )
        }
        jpackageInstaller(
            type, windowsDir, appName, windowsDir.map { it.dir("installers") },
            "--resource-dir", windowsResources.get().asFile.absolutePath,
            "--icon", file("src/main/resources/setup.ico").absolutePath,
            "--file-associations", associations.absolutePath,
            "--win-dir-chooser",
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

tasks.register<Zip>("buildWindowsZip") {
    description = "Packs the signed Windows application into a portable .zip"
    group = "distribution"
    onlyIf { isWindows }
    dependsOn("buildWindowsBinary", "signWindowsBinary")
    archiveFileName = "$releaseBase.zip"
    destinationDirectory = windowsDir.map { it.dir("installers") }
    from(windowsDir.map { it.dir(appName) }) {
        into(appName)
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

// Linux ---------------------------------------------------------------------------------------------------------------

val linuxIcon = file("src/main/resources/icon.png")
val linuxArchive = releaseBase
val linuxInstallers = linuxDir.map { it.dir("installers") }

tasks.register<Exec>("buildLinuxBinary") {
    description = "Builds the native Linux application using jpackage"
    onlyIf { isLinux }
    jpackageAppImage(linuxDir, "--icon", linuxIcon.absolutePath)
}

val linuxResources = layout.buildDirectory.dir("linux/resources")

val prepareLinuxResources = tasks.register("prepareLinuxResources") {
    description = "Writes the jpackage desktop entry template, icon, deb scripts and rpm spec, which link the window to the menu entry and its icon"
    group = "distribution"
    onlyIf { isLinux }
    inputs.file(linuxIcon)
    outputs.dir(linuxResources)
    doLast {
        val dir = linuxResources.get().asFile.apply { mkdirs() }
        linuxIcon.copyTo(dir.resolve("$appName.png"), overwrite = true)
        dir.resolve("$appName.desktop").writeText(
            """
            [Desktop Entry]
            Name=APPLICATION_NAME
            Comment=APPLICATION_DESCRIPTION
            Exec=APPLICATION_LAUNCHER %F
            Icon=APPLICATION_ICON
            Terminal=false
            Type=Application
            Categories=DEPLOY_BUNDLE_CATEGORY;
            MimeType=$nexskinMimeType;
            StartupWMClass=$appPackage
            """.trimIndent() + "\n"
        )
        val desktopFile = "/opt/$appPackage/lib/$appPackage-${appName.replace(" ", "_")}.desktop"
        val iconFile = "/opt/$appPackage/lib/${appName.replace(" ", "_")}.png"
        val menuEntry = "/usr/share/applications/$appPackage.desktop"
        val themeIcon = "/usr/share/icons/hicolor/256x256/apps/$appPackage.png"
        val mimePackage = "/usr/share/mime/packages/$appPackage.xml"
        val refreshCaches = """
                command -v update-desktop-database > /dev/null && update-desktop-database -q /usr/share/applications || true
                command -v gtk-update-icon-cache > /dev/null && gtk-update-icon-cache -q -f -t /usr/share/icons/hicolor || true
                command -v update-mime-database > /dev/null && update-mime-database /usr/share/mime || true
        """.trimIndent().prependIndent("        ")
        dir.resolve("postinst").apply {
            writeText(
                "#!/bin/sh\nset -e\n\ncase \"\$1\" in\n" +
                "    configure)\n" +
                "        install -Dm644 \"$desktopFile\" $menuEntry\n" +
                "        sed -i 's|^Icon=.*|Icon=$appPackage|' $menuEntry\n" +
                "        install -Dm644 \"$iconFile\" $themeIcon\n" +
                "        mkdir -p /usr/share/mime/packages\n" +
                "        cat > $mimePackage << 'EOF'\n" + nexskinMimeInfo(appPackage) + "EOF\n" +
                "$refreshCaches\n" +
                "    ;;\n\n" +
                "    abort-upgrade|abort-remove|abort-deconfigure)\n    ;;\n\n" +
                "    *)\n        echo \"postinst called with unknown argument \\`\$1'\" >&2\n        exit 1\n    ;;\n" +
                "esac\n\nexit 0\n"
            )
            setExecutable(true, false)
        }
        dir.resolve("prerm").apply {
            writeText(
                "#!/bin/sh\nset -e\n\ncase \"\$1\" in\n" +
                "    remove|upgrade|deconfigure)\n" +
                "        rm -f $menuEntry $themeIcon $mimePackage\n" +
                "$refreshCaches\n" +
                "    ;;\n\n" +
                "    failed-upgrade)\n    ;;\n\n" +
                "    *)\n        echo \"prerm called with unknown argument \\`\$1'\" >&2\n        exit 1\n    ;;\n" +
                "esac\n\nexit 0\n"
            )
            setExecutable(true, false)
        }
        val rpmRefreshCaches = listOf(
            "update-desktop-database -q /usr/share/applications",
            "gtk-update-icon-cache -q -f -t /usr/share/icons/hicolor",
            "update-mime-database /usr/share/mime"
        ).joinToString("\n            ") { "command -v ${it.substringBefore(' ')} > /dev/null && $it || :" }
        dir.resolve("$appPackage.spec").writeText(
            """
            Summary: APPLICATION_SUMMARY
            Name: APPLICATION_PACKAGE
            Version: APPLICATION_VERSION
            Release: APPLICATION_RELEASE
            License: APPLICATION_LICENSE_TYPE
            Vendor: APPLICATION_VENDOR

            %if "xAPPLICATION_URL" != "x"
            URL: APPLICATION_URL
            %endif

            Provides: APPLICATION_PACKAGE

            %if "xAPPLICATION_GROUP" != "x"
            Group: APPLICATION_GROUP
            %endif

            Autoprov: 0
            Autoreq: 0
            %if "xPACKAGE_DEFAULT_DEPENDENCIES" != "x" || "xPACKAGE_CUSTOM_DEPENDENCIES" != "x"
            Requires: PACKAGE_DEFAULT_DEPENDENCIES PACKAGE_CUSTOM_DEPENDENCIES
            %endif

            %define __jar_repack %{nil}
            %define _build_id_links none

            %define package_filelist %{_builddir}/%{name}.files
            %define app_filelist %{_builddir}/%{name}.app.files
            %define filesystem_filelist %{_builddir}/%{name}.filesystem.files

            %define default_filesystem / /opt /usr /usr/bin /usr/lib /usr/local /usr/local/bin /usr/local/lib

            %description
            APPLICATION_DESCRIPTION

            %global __os_install_post %{nil}

            %prep

            %build

            %install
            rm -rf %{buildroot}
            install -d -m 755 %{buildroot}APPLICATION_DIRECTORY
            cp -r %{_sourcedir}APPLICATION_DIRECTORY/* %{buildroot}APPLICATION_DIRECTORY
            (cd %{buildroot} && find . -type d -print) | sed -e 's/^\.//' -e '/^$/d' | sort > %{app_filelist}
            { rpm -ql filesystem || echo %{default_filesystem}; } | sort > %{filesystem_filelist}
            comm -23 %{app_filelist} %{filesystem_filelist} > %{package_filelist}
            sed -i -e 's/.*/%dir "&"/' %{package_filelist}
            (cd %{buildroot} && find . -not -type d) | sed -e 's/^\.//' -e 's/.*/"&"/' >> %{package_filelist}
            install -Dm644 "%{buildroot}$desktopFile" %{buildroot}$menuEntry
            sed -i 's|^Icon=.*|Icon=$appPackage|' %{buildroot}$menuEntry
            install -Dm644 "%{buildroot}$iconFile" %{buildroot}$themeIcon
            mkdir -p %{buildroot}/usr/share/mime/packages
            cat > %{buildroot}$mimePackage << 'EOF'
            ${nexskinMimeInfo(appPackage).trimEnd().replace("\n", "\n            ")}
            EOF
            printf '"%%s"\n' $menuEntry $themeIcon $mimePackage >> %{package_filelist}

            %files -f %{package_filelist}

            %post
            ${rpmRefreshCaches}

            %postun
            ${rpmRefreshCaches}

            %clean
            """.trimIndent() + "\n"
        )
    }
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
    archiveFileName = "$linuxArchive.tar.gz"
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
    MimeType=$nexskinMimeType;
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
        dir.resolve("usr/share/mime/packages/$appPackage.xml").apply { parentFile.mkdirs() }.writeText(nexskinMimeInfo(appPackage))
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
        dir.resolve("$appId.xml").writeText(nexskinMimeInfo(appId))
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
    val bundle = linuxInstallers.get().file("$linuxArchive.flatpak").asFile.absolutePath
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

// All platforms -------------------------------------------------------------------------------------------------------

tasks.register("buildDistribution") {
    group = "distribution"
    description = "Builds all packages for the system Gradle runs on"
    when {
        isWindows -> dependsOn("buildWindowsInstallers", "signWindowsInstallers", "buildWindowsZip")
        isMacOS -> dependsOn("buildMacInstallers")
        isLinux -> dependsOn("buildLinuxInstallers")
    }
}

val releaseDir = layout.buildDirectory.dir("release")

tasks.register("collectRelease") {
    group = "distribution"
    description = "Copies the packages of this system into build/release with their release names and writes a manifest"
    mustRunAfter("buildDistribution", "buildLinuxFlatpak", "buildLinuxRpm", "signWindowsInstallers", "buildWindowsZip")
    doLast {
        val target = releaseDir.get().asFile.apply {
            deleteRecursively()
            mkdirs()
        }
        val types = listOf(
            ".exe" to ("exe" to "-installer.exe"),
            ".msi" to ("msi" to "-installer.msi"),
            ".dmg" to ("dmg" to "-installer.dmg"),
            ".pkg" to ("pkg" to "-installer.pkg"),
            ".deb" to ("deb" to "-installer.deb"),
            ".rpm" to ("rpm" to "-installer.rpm"),
            ".zip" to ("zip" to ".zip"),
            ".tar.gz" to ("tar" to ".tar.gz"),
            ".AppImage" to ("appimage" to ".AppImage"),
            ".flatpak" to ("flatpak" to ".flatpak")
        )
        val entries = listOf(windowsDir, macosDir, linuxDir)
            .map { it.get().asFile.resolve("installers") }
            .flatMap { it.listFiles()?.filter(File::isFile) ?: emptyList() }
            .mapNotNull { file ->
                val (type, suffix) = types.firstOrNull { file.name.endsWith(it.first) }?.second ?: return@mapNotNull null
                val name = releaseBase + suffix
                val copy = file.copyTo(target.resolve(name), overwrite = true)
                val sha256 = MessageDigest.getInstance("SHA-256")
                    .digest(copy.readBytes()).joinToString("") { byte -> "%02x".format(byte) }
                """    {"type": "$type", "name": "$name", "size": ${copy.length()}, "sha256": "$sha256"}"""
            }
        if (entries.isEmpty()) throw GradleException("No packages found, run buildDistribution first")
        target.resolve("$releaseBase.json").writeText(
            """
            |{
            |  "name": "$appName",
            |  "version": "$appVersion",
            |  "type": "$apexType",
            |  "build": "$buildNumber",
            |  "os": "$releaseOs",
            |  "arch": "$releaseArch",
            |  "updaterArch": "$hostArch",
            |  "files": [
            |${entries.joinToString(",\n")}
            |  ]
            |}
            """.trimMargin() + "\n"
        )
        entries.forEach { logger.lifecycle(it.trim()) }
    }
}

tasks.register("collectReleaseJar") {
    group = "distribution"
    description = "Copies the platform independent jar into build/release with its release name and writes a manifest"
    dependsOn(fatJar)
    mustRunAfter("collectRelease")
    val bootJarFile = fatJar.flatMap { it.archiveFile }
    doLast {
        val target = releaseDir.get().asFile.apply { mkdirs() }
        val name = "NEX-App-$appVersion.jar"
        val copy = bootJarFile.get().asFile.copyTo(target.resolve(name), overwrite = true)
        val sha256 = MessageDigest.getInstance("SHA-256")
            .digest(copy.readBytes()).joinToString("") { byte -> "%02x".format(byte) }
        target.resolve("NEX-App-$appVersion-jar.json").writeText(
            """
            |{
            |  "name": "$appName",
            |  "version": "$appVersion",
            |  "type": "$apexType",
            |  "build": "$buildNumber",
            |  "os": "any",
            |  "arch": "any",
            |  "updaterArch": "",
            |  "files": [
            |    {"type": "jar", "name": "$name", "size": ${copy.length()}, "sha256": "$sha256"}
            |  ]
            |}
            """.trimMargin() + "\n"
        )
        logger.lifecycle("$name $sha256")
    }
}

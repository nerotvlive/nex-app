package com.zyneonstudios.apex.nexapp.minecraft;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import tools.jackson.databind.JsonNode;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Installs and launches Minecraft versions with or without mod loader.
 * <pre>{@code
 * MinecraftLauncher launcher = new MinecraftLauncher(dataDirectory.resolve("minecraft"));
 * String id = launcher.install(new GameTarget("1.21.1", ModLoader.FABRIC, null), listener);
 * Process game = launcher.launch(id, LaunchOptions.builder(session, gameDirectory).memory(1024, 4096).build());
 * }</pre>
 * Installations are serialized per launcher, launching is thread safe.
 */
public final class MinecraftLauncher {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Minecraft");

    /** The shared Minecraft directory. */
    private final MinecraftPaths paths;
    /** Installs Minecraft versions. */
    private final GameInstaller installer;
    /** Installs Forge and NeoForge. */
    private final ForgeInstaller forge;
    /** Makes sure only one installation runs at a time. */
    private final Object installLock = new Object();

    /**
     * @param root the shared directory for versions, libraries, assets and Java runtimes
     */
    public MinecraftLauncher(Path root) {
        this(root, slot -> null);
    }

    /**
     * Creates a launcher with per-version Java executable preferences.
     * @param root shared Minecraft directory
     * @param customJava supplies the selected executable path, or null to use a managed runtime
     */
    public MinecraftLauncher(Path root, Function<JavaRuntimes.Slot, String> customJava) {
        this.paths = new MinecraftPaths(root);
        this.installer = new GameInstaller(paths, new JavaRuntimes(paths, customJava));
        this.forge = new ForgeInstaller(installer);
    }

    /**
     * @return the layout of the shared directory
     */
    public MinecraftPaths paths() {
        return paths;
    }

    /** {@return the runtime manager shared by settings, installers and launches} */
    public JavaRuntimes runtimes() {
        return installer.runtimes;
    }

    /**
     * Downloads Mojang's version manifest, or uses the cached copy while offline.
     *
     * @return every Minecraft version
     * @throws IOException if the manifest can't be loaded
     */
    public VersionManifest versions() throws IOException {
        return installer.manifest(true);
    }

    /**
     * @param loader the selected mod loader
     * @return Minecraft versions supported by the mod loader, newest first
     * @throws IOException if version metadata cannot be loaded
     */
    public List<GameVersion> compatibleVersions(ModLoader loader) throws IOException {
        return LoaderVersions.games(loader, installer.manifest(false).versions());
    }

    /**
     * @param loader           the mod loader
     * @param minecraftVersion the Minecraft version
     * @return the versions of the loader for this Minecraft version, newest first
     * @throws IOException if the list can't be loaded
     */
    public List<String> loaderVersions(ModLoader loader, String minecraftVersion) throws IOException {
        return LoaderVersions.list(loader, minecraftVersion);
    }

    /**
     * @param loader           the mod loader
     * @param minecraftVersion the Minecraft version
     * @return the loader version that is installed if none is given, {@code null} for {@link ModLoader#VANILLA}
     * @throws IOException if there is no loader version for this Minecraft version
     */
    public String recommendedLoaderVersion(ModLoader loader, String minecraftVersion) throws IOException {
        return LoaderVersions.recommended(loader, minecraftVersion);
    }

    /**
     * Installs a game, already downloaded files are checked and kept.
     *
     * @param target   the Minecraft version and mod loader
     * @param listener receives the progress, may be {@code null}
     * @return the version id to launch
     * @throws IOException if the installation fails
     */
    public String install(GameTarget target, InstallListener listener) throws IOException {
        InstallListener progress = listener == null ? InstallListener.NONE : listener;
        synchronized (installLock) {
            String minecraft = target.minecraftVersion();
            String loaderVersion = target.loader() == ModLoader.VANILLA || target.loaderVersion() != null
                    ? target.loaderVersion() : LoaderVersions.recommended(target.loader(), minecraft);
            String id = switch (target.loader()) {
                case VANILLA -> minecraft;
                case FABRIC, QUILT -> FabricInstaller.install(paths, target.loader(), minecraft, loaderVersion);
                case FORGE -> forge.install(ModLoader.FORGE, minecraft, LoaderVersions.forgeVersion(minecraft, loaderVersion), progress);
                case NEOFORGE -> forge.install(ModLoader.NEOFORGE, minecraft, loaderVersion, progress);
            };
            installer.install(id, progress);
            progress.onStep("Done");
            return id;
        }
    }

    /**
     * @param id a version id
     * @return {@code true} if the version files of the whole chain and the client jar exist
     */
    public boolean isInstalled(String id) {
        try {
            ResolvedVersion version = ResolvedVersion.load(paths, id);
            return Files.isRegularFile(paths.versionJar(version.jarId()));
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * @return the ids of all versions with a version file, sorted by name
     * @throws IOException if the version directory can't be read
     */
    public List<String> installedVersions() throws IOException {
        if (!Files.isDirectory(paths.versions())) return List.of();
        try (Stream<Path> directories = Files.list(paths.versions())) {
            return directories.map(directory -> directory.getFileName().toString())
                    .filter(id -> Files.isRegularFile(paths.versionJson(id)))
                    .sorted()
                    .toList();
        }
    }

    /**
     * Makes sure the Java runtime of an installed version exists and installs it if it is missing.
     *
     * @param id       the version id returned by {@link #install(GameTarget, InstallListener)}
     * @param listener receives the progress, may be {@code null}
     * @throws IOException if the version isn't installed or the runtime can't be installed
     */
    public void ensureJava(String id, InstallListener listener) throws IOException {
        InstallListener progress = listener == null ? InstallListener.NONE : listener;
        ResolvedVersion version = ResolvedVersion.load(paths, id);
        runtimes().ensure(version.javaMajor(), version.needsX64Java(), progress);
    }

    /**
     * @param id a version id returned by {@link #install(GameTarget, InstallListener)}
     * @return {@code true} if the game files and the Java runtime of the version exist, so it can start without a download
     */
    public boolean isReady(String id) {
        try {
            ResolvedVersion version = ResolvedVersion.load(paths, id);
            if (!Files.isRegularFile(paths.versionJar(version.jarId()))) {
                return false;
            }
            JavaRuntimes.Slot slot = new JavaRuntimes.Slot(version.javaMajor(), version.needsX64Java());
            if (runtimes().custom(slot) != null) {
                return true;
            }
            return runtimes().managed(slot) != null;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Starts an installed version. The Java runtime is installed first if it is missing.
     *
     * @param id      the version id returned by {@link #install(GameTarget, InstallListener)}
     * @param options how the game is started
     * @return the game process
     * @throws IOException if the version isn't installed or the process can't be started
     */
    public Process launch(String id, LaunchOptions options) throws IOException {
        ResolvedVersion version = ResolvedVersion.load(paths, id);
        Path java = options.javaExecutable() != null ? options.javaExecutable()
                : JavaRuntimes.windowless(runtimes().ensure(version.javaMajor(), version.needsX64Java(), InstallListener.NONE));
        Files.createDirectories(options.gameDirectory());
        prepareJar(version);
        Path natives = paths.nativesDirectory(id);
        extractNatives(version.libraries(paths), natives);
        Path gameAssets = prepareAssets(version, options.gameDirectory());
        Path logging = installer.loggingFile(version);
        if (logging != null && !Files.isRegularFile(logging)) logging = null;
        Path legacyTweaker = LegacyTweaker.applies(version, options) ? LegacyTweaker.prepare(paths, version) : null;
        LegacyPatches patches = LegacyPatches.prepare(paths, version, options.session());
        try {
            List<String> command = LaunchCommand.build(paths, version, options, java, natives, gameAssets, logging, legacyTweaker, patches);
            LOGGER.info("Launching Minecraft " + id + " for " + options.session().username());
            String token = options.session().accessToken();
            String debug = String.join(" ", command).replace(token, "***");
            LOGGER.debug(patches == null ? debug : patches.redact(debug));
            ProcessBuilder builder = new ProcessBuilder(command).directory(options.gameDirectory().toFile()).redirectErrorStream(true);
            builder.environment().putAll(options.environment());
            if (options.output() == null) builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            Process process = runtimes().start(builder, java);
            if (patches != null) process.onExit().thenRun(patches::close);
            if (options.output() != null) {
                Consumer<String> output = options.output();
                Log4jEvents events = new Log4jEvents(line -> output.accept(patches == null ? line : patches.redact(line)));
                Thread.ofVirtual().name("nex-game-output").start(() -> {
                    forward(process.getInputStream(), events);
                    events.flush();
                });
            }
            return process;
        } catch (IOException | RuntimeException e) {
            if (patches != null) patches.close();
            throw e;
        }
    }

    /**
     * @param stream an output of the game
     * @param output gets every line
     */
    private static void forward(InputStream stream, Consumer<String> output) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                try {
                    output.accept(line);
                } catch (RuntimeException e) {
                    LOGGER.warn("Game output receiver failed: " + e.getMessage());
                }
            }
        } catch (IOException ignored) {
        }
    }

    /**
     * Copies the client jar for versions that inherit their jar from another one.
     *
     * @param version the version
     * @throws IOException if it isn't installed or can't be copied
     */
    private void prepareJar(ResolvedVersion version) throws IOException {
        Path source = paths.versionJar(version.jarId());
        if (!Files.isRegularFile(source)) throw new GameInstallException("Minecraft " + version.jarId() + " is not installed");
        Path target = paths.versionJar(version.id());
        if (source.equals(target)) return;
        if (Files.isRegularFile(target) && Files.size(target) == Files.size(source)) return;
        Files.createDirectories(target.getParent());
        Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * @param libraries the libraries of the version
     * @param directory where to extract the native files
     * @throws IOException if one can't be extracted
     */
    private static void extractNatives(List<Library> libraries, Path directory) throws IOException {
        Files.createDirectories(directory);
        Path root = directory.toAbsolutePath().normalize();
        for (Library library : libraries) {
            if (!library.natives()) continue;
            if (!Files.isRegularFile(library.path())) throw new GameInstallException("Native library " + library.relative() + " is missing");
            try (ZipFile zip = new ZipFile(library.path().toFile())) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (entry.isDirectory()) continue;
                    String name = entry.getName();
                    if (library.exclude().stream().anyMatch(name::startsWith)) continue;
                    Path target;
                    if (library.flatten()) {
                        if (!isNativeLibrary(name)) continue;
                        target = root.resolve(name.substring(name.lastIndexOf('/') + 1));
                    } else {
                        target = root.resolve(name).normalize();
                    }
                    if (!target.startsWith(root)) continue;
                    if (Files.isRegularFile(target) && Files.size(target) == entry.getSize()) continue;
                    Files.createDirectories(target.getParent());
                    try (InputStream in = zip.getInputStream(entry)) {
                        Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException e) {
                        if (!Files.isRegularFile(target)) throw e;
                        LOGGER.warn("Kept the native library " + target.getFileName() + ", it is in use");
                    }
                }
            }
        }
    }

    /**
     * @param name a file name
     * @return {@code true} for a native library
     */
    private static boolean isNativeLibrary(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".dll") || lower.endsWith(".so") || lower.endsWith(".dylib") || lower.endsWith(".jnilib");
    }

    /**
     * Copies the assets into a legacy or resource folder for old versions that need them there.
     *
     * @param version       the version
     * @param gameDirectory the game directory
     * @return the assets folder the game gets
     * @throws IOException if they can't be copied
     */
    private Path prepareAssets(ResolvedVersion version, Path gameDirectory) throws IOException {
        String id = version.assetsId();
        Path indexFile = paths.assets().resolve("indexes").resolve(id + ".json");
        if (!Files.isRegularFile(indexFile)) return paths.assets();
        JsonNode index = Nodes.read(indexFile);
        if (Nodes.flag(index, "map_to_resources")) {
            Path resources = gameDirectory.resolve("resources");
            installer.copyAssets(index.path("objects"), resources);
            return resources;
        }
        if (Nodes.flag(index, "virtual")) return paths.assets().resolve("virtual").resolve(id);
        return paths.assets();
    }

}

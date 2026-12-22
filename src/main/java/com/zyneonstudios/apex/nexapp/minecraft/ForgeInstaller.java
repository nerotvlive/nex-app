package com.zyneonstudios.apex.nexapp.minecraft;

import com.zyneonstudios.apex.nexapp.logging.Logger;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Installs Forge and NeoForge from their installer jars without running the installer itself.
 * <p>
 * Installers since Minecraft 1.13 contain a version file, the libraries and processors that patch the client jar.
 * Older Forge installers (1.5.2 to 1.12.2) contain the version file inside the installer profile and the universal
 * jar, which only has to be copied.
 */
final class ForgeInstaller {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Minecraft");
    /** A {@code {NAME}} placeholder of the installer data. */
    private static final Pattern TOKEN = Pattern.compile("\\{([A-Za-z0-9_]+)}");

    /** The Maven repository of Minecraft Forge. */
    static final String FORGE_MAVEN = "https://maven.minecraftforge.net/";
    /** The Maven repository of NeoForge. */
    static final String NEOFORGE_MAVEN = "https://maven.neoforged.net/releases/";

    /** Installs the Minecraft version Forge builds on. */
    private final GameInstaller installer;
    /** The shared Minecraft directory. */
    private final MinecraftPaths paths;

    /**
     * @param installer installs the vanilla version below the loader
     */
    ForgeInstaller(GameInstaller installer) {
        this.installer = installer;
        this.paths = installer.paths();
    }

    /**
     * @param loader           {@link ModLoader#FORGE} or {@link ModLoader#NEOFORGE}
     * @param minecraftVersion the Minecraft version
     * @param loaderVersion    the loader version, Forge versions may include the Minecraft version
     * @return the Maven artifact of the installer jar
     */
    static MavenArtifact installerArtifact(ModLoader loader, String minecraftVersion, String loaderVersion) {
        if (loader == ModLoader.NEOFORGE && !minecraftVersion.equals("1.20.1")) {
            return new MavenArtifact("net.neoforged", "neoforge", loaderVersion, "installer", "jar");
        }
        String version = loaderVersion.startsWith(minecraftVersion + "-") ? loaderVersion : minecraftVersion + "-" + loaderVersion;
        String group = loader == ModLoader.NEOFORGE ? "net.neoforged" : "net.minecraftforge";
        return new MavenArtifact(group, "forge", version, "installer", "jar");
    }

    /**
     * Downloads the installer, installs the vanilla version, the libraries and runs the processors.
     *
     * @param loader           {@link ModLoader#FORGE} or {@link ModLoader#NEOFORGE}
     * @param minecraftVersion the Minecraft version
     * @param loaderVersion    the loader version
     * @param listener         receives the progress
     * @return the id of the installed version
     * @throws IOException if a download, the installer or a processor fails
     */
    String install(ModLoader loader, String minecraftVersion, String loaderVersion, InstallListener listener) throws IOException {
        MavenArtifact artifact = installerArtifact(loader, minecraftVersion, loaderVersion);
        String repository = loader == ModLoader.NEOFORGE ? NEOFORGE_MAVEN : FORGE_MAVEN;
        Path installerJar = paths.library(artifact);
        listener.onStep("Downloading the " + (loader == ModLoader.NEOFORGE ? "NeoForge" : "Forge") + " installer");
        if (!Files.isRegularFile(installerJar)) {
            String url = repository + artifact.path();
            String sha1 = null;
            try {
                sha1 = Downloader.text(url + ".sha1").strip().split("\\s+")[0];
            } catch (IOException e) {
                LOGGER.debug("No checksum for " + url + ": " + e.getMessage());
            }
            try {
                Downloader.download(new Downloader.Download(url, installerJar, sha1, -1), false);
            } catch (IOException e) {
                throw new GameInstallException("No installer for " + loader + " " + loaderVersion + " (" + minecraftVersion + "): " + e.getMessage(), e);
            }
        }
        try (ZipFile zip = new ZipFile(installerJar.toFile())) {
            JsonNode profile = entryJson(zip, "install_profile.json");
            return profile.has("versionInfo") ? installLegacy(zip, profile, listener) : installModern(zip, profile, installerJar, listener);
        }
    }

    /**
     * Installs a Forge installer of the old format, which only brings a version file and the universal jar.
     *
     * @param zip      the installer
     * @param profile  its install profile
     * @param listener gets the progress
     * @return the version id
     * @throws IOException if it fails
     */
    private String installLegacy(ZipFile zip, JsonNode profile, InstallListener listener) throws IOException {
        JsonNode install = profile.path("install");
        if (!(profile.get("versionInfo") instanceof ObjectNode info)) throw new GameInstallException("Invalid Forge installer profile");
        ObjectNode version = info.deepCopy();
        String minecraft = Nodes.text(install, "minecraft");
        String id = Nodes.text(version, "id");
        if (minecraft == null || id == null) throw new GameInstallException("Invalid Forge installer profile");
        checkId(id);
        if (!version.has("inheritsFrom")) version.put("inheritsFrom", minecraft);
        if (!version.has("jar")) version.put("jar", minecraft);
        installer.install(minecraft, listener);
        String path = Nodes.text(install, "path");
        String file = Nodes.text(install, "filePath");
        if (path != null && file != null) extract(zip, file, paths.library(MavenArtifact.parse(path)));
        Nodes.write(paths.versionJson(id), version);
        return id;
    }

    /**
     * Installs a Forge or NeoForge installer of the new format, which patches Minecraft with processors.
     *
     * @param zip          the installer
     * @param profile      its install profile
     * @param installerJar the installer file
     * @param listener     gets the progress
     * @return the version id
     * @throws IOException if it fails
     */
    private String installModern(ZipFile zip, JsonNode profile, Path installerJar, InstallListener listener) throws IOException {
        String minecraft = Nodes.text(profile, "minecraft");
        if (minecraft == null) throw new GameInstallException("Invalid installer profile without Minecraft version");
        ResolvedVersion vanilla = installer.install(minecraft, listener);
        String jsonPath = Nodes.text(profile, "json");
        JsonNode version = entryJson(zip, jsonPath == null ? "version.json" : jsonPath);
        String id = Nodes.text(version, "id");
        if (id == null) throw new GameInstallException("Invalid installer version file");
        checkId(id);
        Nodes.write(paths.versionJson(id), version);
        listener.onStep("Downloading loader libraries");
        List<Downloader.Download> downloads = new ArrayList<>();
        List<JsonNode> entries = new ArrayList<>(Nodes.array(version, "libraries"));
        entries.addAll(Nodes.array(profile, "libraries"));
        for (JsonNode entry : entries) {
            for (Library library : Library.of(paths, entry)) {
                ZipEntry embedded = zip.getEntry("maven/" + library.relative());
                if (embedded != null) {
                    if (!Downloader.isValid(library.path(), library.sha1(), library.size())) extract(zip, embedded.getName(), library.path());
                } else if (library.download() != null) {
                    downloads.add(library.download());
                }
            }
        }
        Downloader.downloadAll(downloads, listener, false);
        Path java = installer.runtimes.ensure(vanilla.javaMajor(), vanilla.needsX64Java(), listener);
        runProcessors(zip, profile, installerJar, minecraft, java, listener);
        return id;
    }

    /**
     * Runs the client processors of the installer.
     *
     * @param zip          the installer
     * @param profile      its install profile
     * @param installerJar the installer file
     * @param minecraft    the Minecraft version
     * @param java         the Java executable
     * @param listener     gets the progress
     * @throws IOException if a processor fails
     */
    private void runProcessors(ZipFile zip, JsonNode profile, Path installerJar, String minecraft, Path java, InstallListener listener) throws IOException {
        List<JsonNode> processors = Nodes.array(profile, "processors");
        if (processors.isEmpty()) return;
        listener.onStep("Patching Minecraft");
        Path temp = Files.createTempDirectory("nex-installer-");
        try {
            Map<String, String> data = new HashMap<>();
            JsonNode entries = profile.path("data");
            for (Map.Entry<String, JsonNode> entry : entries.properties()) {
                String value = Nodes.text(entry.getValue(), "client");
                if (value != null) data.put(entry.getKey(), dataValue(zip, value, temp));
            }
            data.put("SIDE", "client");
            data.put("MINECRAFT_JAR", paths.versionJar(minecraft).toString());
            data.put("MINECRAFT_VERSION", minecraft);
            data.put("ROOT", paths.root().toString());
            data.put("INSTALLER", installerJar.toString());
            data.put("LIBRARY_DIR", paths.libraries().toString());
            int done = 0;
            for (JsonNode processor : processors) {
                listener.onProgress(done++, processors.size());
                runProcessor(processor, data, java);
            }
            listener.onProgress(processors.size(), processors.size());
        } finally {
            deleteRecursively(temp);
        }
    }

    /**
     * Runs one processor unless it is server only or its outputs are already valid.
     *
     * @param processor the processor
     * @param data      the values of the placeholders
     * @param java      the Java executable
     * @throws IOException if it fails
     */
    private void runProcessor(JsonNode processor, Map<String, String> data, Path java) throws IOException {
        JsonNode sides = processor.get("sides");
        if (sides != null && sides.isArray()) {
            boolean client = false;
            for (JsonNode side : sides) client |= side.isString() && "client".equals(side.stringValue());
            if (!client) return;
        }
        Map<Path, String> outputs = new LinkedHashMap<>();
        JsonNode outputNode = processor.path("outputs");
        for (Map.Entry<String, JsonNode> output : outputNode.properties()) {
            if (!output.getValue().isString()) continue;
            outputs.put(Path.of(resolve(output.getKey(), data)), resolve(output.getValue().stringValue(), data));
        }
        if (!outputs.isEmpty() && allValid(outputs)) return;
        String jarName = Nodes.text(processor, "jar");
        if (jarName == null) throw new GameInstallException("Installer processor without jar");
        Path jar = paths.library(MavenArtifact.parse(jarName));
        List<String> classpath = new ArrayList<>();
        classpath.add(jar.toString());
        for (JsonNode entry : Nodes.array(processor, "classpath")) {
            if (entry.isString()) classpath.add(paths.library(MavenArtifact.parse(entry.stringValue())).toString());
        }
        String mainClass = mainClass(jar);
        List<String> command = new ArrayList<>(List.of(java.toString(), "-cp", String.join(File.pathSeparator, classpath), mainClass));
        for (JsonNode arg : Nodes.array(processor, "args")) {
            if (arg.isString()) command.add(resolve(arg.stringValue(), data));
        }
        LOGGER.info("Running installer processor " + mainClass);
        ProcessBuilder builder = new ProcessBuilder(command).directory(paths.root().toFile()).redirectErrorStream(true);
        Process process = installer.runtimes.start(builder, java);
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) LOGGER.debug("[" + mainClass + "] " + line);
        }
        try {
            int exit = process.waitFor();
            if (exit != 0) throw new GameInstallException("Installer processor " + mainClass + " failed with exit code " + exit);
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new GameInstallException("Interrupted while running " + mainClass, e);
        }
        if (!outputs.isEmpty() && !allValid(outputs)) throw new GameInstallException("Installer processor " + mainClass + " created invalid files");
    }

    /**
     * @param outputs the expected files with their SHA-1
     * @return {@code true} if all exist and match
     * @throws IOException if one can't be read
     */
    private static boolean allValid(Map<Path, String> outputs) throws IOException {
        for (Map.Entry<Path, String> output : outputs.entrySet()) {
            if (!Downloader.isValid(output.getKey(), output.getValue(), -1)) return false;
        }
        return true;
    }

    /**
     * @param zip   the installer
     * @param value a value of the install profile
     * @param temp  where files of the installer are extracted to
     * @return the value for the processors: a library path, a literal or an extracted file
     * @throws IOException if a file can't be extracted
     */
    private String dataValue(ZipFile zip, String value, Path temp) throws IOException {
        if (value.startsWith("[") && value.endsWith("]")) return paths.library(MavenArtifact.parse(value)).toString();
        if (value.startsWith("'") && value.endsWith("'") && value.length() >= 2) return value.substring(1, value.length() - 1);
        Path target = temp.resolve(value.replaceFirst("^/+", "")).normalize();
        if (!target.startsWith(temp)) throw new GameInstallException("Invalid installer data path " + value);
        extract(zip, value, target);
        return target.toString();
    }

    /**
     * @param value an argument of a processor
     * @param data  the values of the placeholders
     * @return the argument with libraries, literals and placeholders resolved
     * @throws IOException if a placeholder is unknown
     */
    private String resolve(String value, Map<String, String> data) throws IOException {
        if (value.startsWith("[") && value.endsWith("]")) return paths.library(MavenArtifact.parse(value)).toString();
        if (value.startsWith("'") && value.endsWith("'") && value.length() >= 2) return value.substring(1, value.length() - 1);
        Matcher matcher = TOKEN.matcher(value);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String replacement = data.get(matcher.group(1));
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement == null ? matcher.group() : replacement));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    /**
     * @param jar a processor jar
     * @return its main class
     * @throws IOException if it has none
     */
    private static String mainClass(Path jar) throws IOException {
        try (JarFile file = new JarFile(jar.toFile())) {
            Manifest manifest = file.getManifest();
            String main = manifest == null ? null : manifest.getMainAttributes().getValue("Main-Class");
            if (main == null) throw new GameInstallException("Installer processor " + jar.getFileName() + " has no main class");
            return main;
        }
    }

    /**
     * @param zip  the installer
     * @param name an entry
     * @return the entry as JSON
     * @throws IOException if it is missing or invalid
     */
    private static JsonNode entryJson(ZipFile zip, String name) throws IOException {
        ZipEntry entry = zip.getEntry(name.replaceFirst("^/+", ""));
        if (entry == null) throw new GameInstallException("The installer contains no " + name);
        return Nodes.parse(zip.getInputStream(entry), name);
    }

    /**
     * @param zip    the installer
     * @param name   an entry
     * @param target where to put it
     * @throws IOException if it is missing or can't be written
     */
    private static void extract(ZipFile zip, String name, Path target) throws IOException {
        ZipEntry entry = zip.getEntry(name.replaceFirst("^/+", ""));
        if (entry == null) throw new GameInstallException("The installer contains no " + name);
        Files.createDirectories(target.getParent());
        try (InputStream in = zip.getInputStream(entry)) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * @param id a version id
     * @throws GameInstallException if it could leave the versions folder
     */
    private static void checkId(String id) throws GameInstallException {
        if (id.contains("/") || id.contains("\\") || id.contains("..")) throw new GameInstallException("Invalid version id " + id);
    }

    /**
     * Deletes a folder with everything in it, as far as possible.
     *
     * @param directory the folder
     */
    private static void deleteRecursively(Path directory) {
        try (Stream<Path> files = Files.walk(directory)) {
            files.sorted(Comparator.reverseOrder()).forEach(file -> {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }
}

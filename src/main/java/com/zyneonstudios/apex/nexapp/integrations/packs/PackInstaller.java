package com.zyneonstudios.apex.nexapp.integrations.packs;

import com.zyneonstudios.apex.nexapp.downloads.DownloadManager;
import com.zyneonstudios.apex.nexapp.downloads.ResumableDownload;
import com.zyneonstudios.apex.nexapp.integrations.content.ContentCache;
import com.zyneonstudios.apex.nexapp.integrations.content.ContentPlatforms;
import com.zyneonstudios.apex.nexapp.integrations.content.ContentPreferences;
import com.zyneonstudios.apex.nexapp.integrations.curseforge.CurseforgeApi;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.minecraft.Downloader;
import com.zyneonstudios.apex.nexapp.minecraft.InstallListener;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Installs a modpack of Modrinth or CurseForge as a new instance: downloads the pack, creates the instance with its
 * Minecraft version, mod loader and metadata, downloads its files in parallel (checked by SHA-1), unpacks the
 * overrides and links the instance to the project ({@link PackLink}). Everything runs in one download group of kind
 * {@link #DOWNLOAD_KIND}; a retry continues where it stopped, a cancel removes the half installed instance.
 */
public final class PackInstaller {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("PackInstaller");

    /** The kind of the download group. */
    public static final String DOWNLOAD_KIND = "modpack";

    /** The hosts files of Modrinth packs may come from, as the format allows. */
    private static final Set<String> MODRINTH_HOSTS = Set.of("cdn.modrinth.com", "github.com", "raw.githubusercontent.com", "gitlab.com");

    /** The longest text taken over as description. */
    private static final int MAX_DESCRIPTION = 100_000;

    /**
     * What the user chose; {@code null} values fall back to the values of the pack.
     *
     * @param name       the name of the instance, {@code null} for the name of the pack
     * @param editable   {@code true} to allow editing the metadata, {@code null} for no
     * @param autoUpdate {@code true} to follow new versions of the pack, {@code null} for yes
     */
    public record Options(String name, Boolean editable, Boolean autoUpdate) {
    }

    /**
     * The installed instance.
     *
     * @param instanceId the id of the new instance
     * @param blocked    files the user has to download by hand
     */
    public record Result(String instanceId, List<PackLink.Blocked> blocked) {
    }

    /** The instances. */
    private final LocalInstances instances;

    /** The folder packs are downloaded to before they are unpacked. */
    private final Path downloads;

    /**
     * @param instances the instances
     * @param downloads the folder packs are downloaded to, for example {@code <app>/cache/packs}
     */
    public PackInstaller(LocalInstances instances, Path downloads) {
        this.instances = instances;
        this.downloads = downloads;
    }

    /**
     * Installs a version of a Modrinth modpack.
     *
     * @param projectId the project
     * @param versionId the version
     * @param options   what the user chose
     * @return the new instance
     * @throws IOException if the pack can't be loaded or installed
     * @throws IllegalStateException if the project is no modpack or the version belongs to another project
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public Result installModrinth(String projectId, String versionId, Options options) throws IOException, InterruptedException {
        JsonNode project = ContentPlatforms.modrinth().project(projectId);
        if (project == null || !"modpack".equals(project.path("project_type").asString(""))) {
            throw new IllegalStateException("The project is no modpack");
        }
        JsonNode version = ContentPlatforms.modrinth().version(versionId);
        if (!project.path("id").asString("").equals(version.path("project_id").asString(""))) {
            throw new IllegalStateException("The version belongs to another project");
        }
        JsonNode file = null;
        for (JsonNode candidate : version.path("files")) {
            if (candidate.path("filename").asString("").endsWith(".mrpack") && (file == null || candidate.path("primary").asBoolean(false))) {
                file = candidate;
            }
        }
        if (file == null) throw new IllegalStateException("The version has no .mrpack file");
        String title = project.path("title").asString("Modpack");
        String versionNumber = version.path("version_number").asString("");
        JsonNode packFile = file;
        PackLink base = new PackLink(ContentPlatforms.MODRINTH, project.path("id").asString(), version.path("id").asString(),
                versionNumber, title, "https://modrinth.com/modpack/" + project.path("slug").asString(""),
                nullIfBlank(project.path("icon_url").asString("")), System.currentTimeMillis(), List.of(), List.of());
        Metadata metadata = new Metadata(title, versionNumber, project.path("description").asString(""),
                project.path("body").asString(""), base.iconUrl(), base.url(), null);
        return run(title + " " + versionNumber, (job, created) -> {
            Path pack = fetch(packFile.path("url").asString(""), packFile.path("hashes").path("sha1").asString(null), packFile.path("size").asLong(-1), job);
            return installMrpack(pack, base, metadata, options, created);
        });
    }

    /**
     * Installs a file of a CurseForge modpack.
     *
     * @param projectId the project
     * @param fileId    the file
     * @param options   what the user chose
     * @return the new instance and the files the user has to download by hand
     * @throws IOException if the pack can't be loaded or installed
     * @throws IllegalStateException if the project is no modpack, the file belongs to another project or CurseForge
     *                               doesn't let apps download it
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public Result installCurseforge(long projectId, long fileId, Options options) throws IOException, InterruptedException {
        CurseforgeApi api = ContentPlatforms.curseforge();
        ObjectNode project = api.project(projectId);
        if (project.path("classId").asInt() != 4471) throw new IllegalStateException("The project is no modpack");
        JsonNode file = api.file(projectId, fileId);
        if (file.path("modId").asLong() != projectId) throw new IllegalStateException("The file belongs to another project");
        String url = file.path("downloadUrl").asString("");
        if (url.isBlank()) throw new IllegalStateException("CurseForge doesn't allow apps to download this modpack");
        String title = project.path("name").asString("Modpack");
        String versionNumber = file.path("displayName").asString("");
        List<String> authors = new ArrayList<>();
        project.path("authors").forEach(author -> authors.add(author.asString("")));
        PackLink base = new PackLink(ContentPlatforms.CURSEFORGE, String.valueOf(projectId), String.valueOf(fileId), versionNumber,
                title, nullIfBlank(project.path("links").path("websiteUrl").asString("")),
                nullIfBlank(project.path("logo").path("url").asString("")), System.currentTimeMillis(), List.of(), List.of());
        Metadata metadata = new Metadata(title, versionNumber, project.path("summary").asString(""),
                project.path("description").asString(""), base.iconUrl(), base.url(), authors.isEmpty() ? null : authors.getFirst());
        return run(title + " " + versionNumber, (job, created) -> {
            Path pack = fetch(url, sha1(file), file.path("fileLength").asLong(-1), job);
            return installCurseforgeZip(pack, base, metadata, options, created);
        });
    }

    /**
     * The values of the project that go into the instance.
     *
     * @param title       the name of the pack
     * @param version     the version as people read it
     * @param summary     the short description
     * @param description the long description, Markdown or HTML
     * @param iconUrl     the icon, {@code null} without one
     * @param url         the page of the project
     * @param owner       the author, {@code null} if unknown
     */
    private record Metadata(String title, String version, String summary, String description, String iconUrl, String url, String owner) {
    }

    /**
     * The install steps inside the download group.
     */
    private interface Steps {

        /**
         * @param job     the download group
         * @param created the instance once it exists, so a retry reuses it
         * @return the result
         * @throws IOException if a step fails
         * @throws InterruptedException if the thread is interrupted while it waits
         */
        Result run(DownloadManager.Job job, AtomicReference<LocalInstance> created) throws IOException, InterruptedException;
    }

    /**
     * Runs the install steps in a download group and removes the instance again if the install is cancelled or fails.
     *
     * @param label what the download manager shows
     * @param steps the install steps
     * @return the result
     * @throws IOException if the install fails or is cancelled
     */
    private Result run(String label, Steps steps) throws IOException {
        AtomicReference<LocalInstance> created = new AtomicReference<>();
        DownloadManager.Job job = DownloadManager.INSTANCE.enqueue(DOWNLOAD_KIND, label);
        try {
            return job.execute(() -> {
                try {
                    return steps.run(job, created);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new InterruptedIOException("Interrupted");
                }
            });
        } catch (IOException | RuntimeException e) {
            LocalInstance instance = created.get();
            if (instance != null) {
                try {
                    instances.delete(instance.id());
                } catch (IOException cleanup) {
                    LOGGER.warn("Couldn't remove the half installed instance " + instance.id() + ": " + cleanup.getMessage());
                }
            }
            throw e;
        }
    }

    /**
     * Downloads a pack file, or uses the copy of an earlier try.
     *
     * @param url    the address
     * @param sha1   the expected SHA-1, {@code null} if unknown
     * @param size   the size, negative if unknown
     * @param job    the download group
     * @return the pack file
     * @throws IOException if the download fails or the file doesn't match its checksum
     */
    private Path fetch(String url, String sha1, long size, DownloadManager.Job job) throws IOException {
        Files.createDirectories(downloads);
        String name = sha1 == null ? Integer.toHexString(url.hashCode()) : sha1;
        Path target = downloads.resolve(name + ".pack");
        if (sha1 != null && Files.isRegularFile(target) && sha1.equalsIgnoreCase(ContentCache.sha1(target))) {
            return target;
        }
        ResumableDownload.download(url, target, null, size, job);
        if (sha1 != null && !sha1.equalsIgnoreCase(ContentCache.sha1(target))) {
            Files.deleteIfExists(target);
            throw new IOException("The pack doesn't match its checksum");
        }
        return target;
    }

    /**
     * @param pack     the {@code .mrpack}
     * @param base     the link without files
     * @param metadata the values of the project
     * @param options  what the user chose
     * @param created  the instance once it exists
     * @return the result
     * @throws IOException if the pack is broken or a file fails
     */
    private Result installMrpack(Path pack, PackLink base, Metadata metadata, Options options, AtomicReference<LocalInstance> created) throws IOException {
        try (ZipFile zip = new ZipFile(pack.toFile())) {
            ZipEntry indexEntry = zip.getEntry("modrinth.index.json");
            if (indexEntry == null) throw new IOException("The pack has no modrinth.index.json");
            JsonNode index;
            try (InputStream input = zip.getInputStream(indexEntry)) {
                index = Json.mapper().readTree(input);
            }
            JsonNode dependencies = index.path("dependencies");
            String minecraft = dependencies.path("minecraft").asString("");
            if (minecraft.isBlank()) throw new IOException("The pack names no Minecraft version");
            ModLoader loader = ModLoader.VANILLA;
            String loaderVersion = null;
            Map<String, ModLoader> loaders = Map.of("fabric-loader", ModLoader.FABRIC, "quilt-loader", ModLoader.QUILT,
                    "forge", ModLoader.FORGE, "neoforge", ModLoader.NEOFORGE);
            for (Map.Entry<String, ModLoader> entry : loaders.entrySet()) {
                if (dependencies.hasNonNull(entry.getKey())) {
                    loader = entry.getValue();
                    loaderVersion = dependencies.path(entry.getKey()).asString(null);
                }
            }
            LocalInstance instance = instance(created, metadata, options, minecraft, loader, loaderVersion);
            Path directory = instance.directory();
            List<Downloader.Download> files = new ArrayList<>();
            Set<String> paths = new LinkedHashSet<>();
            Map<String, String> sources = new HashMap<>();
            for (JsonNode file : index.path("files")) {
                if ("unsupported".equals(file.path("env").path("client").asString(""))) continue;
                String path = safePath(file.path("path").asString(""));
                String url = null;
                for (JsonNode candidate : file.path("downloads")) {
                    if (allowedHost(candidate.asString(""))) {
                        url = candidate.asString();
                        break;
                    }
                }
                if (url == null) throw new IOException("The pack downloads " + path + " from a host that isn't allowed");
                String sha1 = file.path("hashes").path("sha1").asString(null);
                files.add(new Downloader.Download(url, directory.resolve(path), sha1, file.path("fileSize").asLong(-1)));
                paths.add(path);
                if (sha1 != null) sources.put(sha1, ContentPlatforms.MODRINTH);
            }
            Downloader.downloadAll(files, InstallListener.NONE, false);
            paths.addAll(unpack(zip, "overrides/", directory));
            paths.addAll(unpack(zip, "client-overrides/", directory));
            return finish(instance, base, new ArrayList<>(paths), List.of(), sources);
        }
    }

    /**
     * @param pack     the zip with {@code manifest.json}
     * @param base     the link without files
     * @param metadata the values of the project
     * @param options  what the user chose
     * @param created  the instance once it exists
     * @return the result
     * @throws IOException if the pack is broken, CurseForge can't be reached or a file fails
     */
    private Result installCurseforgeZip(Path pack, PackLink base, Metadata metadata, Options options, AtomicReference<LocalInstance> created) throws IOException {
        try (ZipFile zip = new ZipFile(pack.toFile())) {
            ZipEntry manifestEntry = zip.getEntry("manifest.json");
            if (manifestEntry == null) throw new IOException("The pack has no manifest.json");
            JsonNode manifest;
            try (InputStream input = zip.getInputStream(manifestEntry)) {
                manifest = Json.mapper().readTree(input);
            }
            String minecraft = manifest.path("minecraft").path("version").asString("");
            if (minecraft.isBlank()) throw new IOException("The pack names no Minecraft version");
            ModLoader loader = ModLoader.VANILLA;
            String loaderVersion = null;
            for (JsonNode entry : manifest.path("minecraft").path("modLoaders")) {
                String id = entry.path("id").asString("");
                int dash = id.indexOf('-');
                if (dash <= 0) continue;
                ModLoader parsed = switch (id.substring(0, dash).toLowerCase(Locale.ROOT)) {
                    case "forge" -> ModLoader.FORGE;
                    case "neoforge" -> ModLoader.NEOFORGE;
                    case "fabric" -> ModLoader.FABRIC;
                    case "quilt" -> ModLoader.QUILT;
                    default -> null;
                };
                if (parsed != null && (loader == ModLoader.VANILLA || entry.path("primary").asBoolean(false))) {
                    loader = parsed;
                    loaderVersion = id.substring(dash + 1);
                }
            }
            List<Long> fileIds = new ArrayList<>();
            for (JsonNode file : manifest.path("files")) {
                if (file.path("required").asBoolean(true)) fileIds.add(file.path("fileID").asLong());
            }
            CurseforgeApi api = ContentPlatforms.curseforge();
            List<JsonNode> resolved = new ArrayList<>();
            Map<Long, JsonNode> mods = new HashMap<>();
            try {
                api.filesById(fileIds).forEach(resolved::add);
                Set<Long> modIds = new LinkedHashSet<>();
                resolved.forEach(file -> modIds.add(file.path("modId").asLong()));
                api.mods(modIds).forEach(mod -> mods.put(mod.path("id").asLong(), mod));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("Interrupted");
            }
            LocalInstance instance = instance(created, metadata, options, minecraft, loader, loaderVersion);
            Path directory = instance.directory();
            List<Downloader.Download> files = new ArrayList<>();
            List<PackLink.Blocked> blocked = new ArrayList<>();
            Set<String> paths = new LinkedHashSet<>();
            Map<String, String> sources = new HashMap<>();
            for (JsonNode file : resolved) {
                JsonNode mod = mods.get(file.path("modId").asLong());
                String folder = folderOf(mod == null ? 6 : mod.path("classId").asInt(6));
                String fileName = file.path("fileName").asString("");
                if (fileName.isBlank() || fileName.contains("/") || fileName.contains("\\")) continue;
                String path = folder + "/" + fileName;
                String sha1 = sha1(file);
                String url = file.path("downloadUrl").asString("");
                if (url.isBlank()) {
                    String page = mod == null ? null : nullIfBlank(mod.path("links").path("websiteUrl").asString(""));
                    blocked.add(new PackLink.Blocked(fileName, mod == null ? fileName : mod.path("name").asString(fileName),
                            page == null ? null : page + "/files/" + file.path("id").asLong(), path, sha1));
                    continue;
                }
                files.add(new Downloader.Download(url, directory.resolve(path), sha1, file.path("fileLength").asLong(-1)));
                paths.add(path);
                if (sha1 != null) sources.put(sha1, ContentPlatforms.CURSEFORGE);
            }
            Downloader.downloadAll(files, InstallListener.NONE, false);
            String overrides = manifest.path("overrides").asString("overrides");
            paths.addAll(unpack(zip, overrides.endsWith("/") ? overrides : overrides + "/", directory));
            return finish(instance, base, new ArrayList<>(paths), blocked, sources);
        }
    }

    /**
     * @param classId a CurseForge class
     * @return the folder its files go to
     */
    private static String folderOf(int classId) {
        return switch (classId) {
            case 12 -> "resourcepacks";
            case 6552 -> "shaderpacks";
            default -> "mods";
        };
    }

    /**
     * Creates the instance on the first try and reuses it on later ones.
     *
     * @param created       the instance once it exists
     * @param metadata      the values of the project
     * @param options       what the user chose
     * @param minecraft     the Minecraft version
     * @param loader        the mod loader
     * @param loaderVersion the version of the mod loader
     * @return the instance
     * @throws IOException if it can't be created
     */
    private LocalInstance instance(AtomicReference<LocalInstance> created, Metadata metadata, Options options, String minecraft,
                                   ModLoader loader, String loaderVersion) throws IOException {
        LocalInstance existing = created.get();
        if (existing != null) return existing;
        String name = options.name() == null || options.name().isBlank() ? metadata.title() : options.name().strip();
        String version = metadata.version().isBlank() ? "1.0" : metadata.version();
        LocalInstance instance = instances.create(name, truncate(version, LocalInstances.MAX_LENGTH), minecraft, loader, loaderVersion, metadata.owner());
        created.set(instance);
        ObjectNode changes = Json.object();
        if (!metadata.summary().isBlank()) changes.put("summary", truncate(metadata.summary(), 256));
        if (!metadata.description().isBlank()) changes.put("description", truncate(metadata.description(), MAX_DESCRIPTION));
        if (metadata.iconUrl() != null) changes.putObject("style").put("iconUrl", metadata.iconUrl());
        if (metadata.url() != null) changes.put("downloadUrl", metadata.url());
        changes.put("autoUpdate", options.autoUpdate() == null || options.autoUpdate());
        changes.put("editable", options.editable() != null && options.editable());
        try {
            instances.update(instance.id(), changes);
        } catch (IllegalArgumentException e) {
            LOGGER.warn("Some values of the pack weren't taken over: " + e.getMessage());
        }
        return instance;
    }

    /**
     * Links the instance to its project and remembers the platform of its files.
     *
     * @param instance the instance
     * @param base     the link without files
     * @param paths    the files the pack brought
     * @param blocked  the files the user has to download by hand
     * @param sources  the platform by SHA-1 of the downloaded files
     * @return the result
     * @throws IOException if the link can't be written
     */
    private Result finish(LocalInstance instance, PackLink base, List<String> paths, List<PackLink.Blocked> blocked, Map<String, String> sources) throws IOException {
        PackLink link = new PackLink(base.source(), base.projectId(), base.versionId(), base.versionNumber(), base.title(),
                base.url(), base.iconUrl(), System.currentTimeMillis(), List.copyOf(paths), List.copyOf(blocked));
        link.write(instance.directory());
        ContentPreferences preferences = new ContentPreferences(instance.directory());
        sources.forEach(preferences::source);
        preferences.save();
        LOGGER.info("Installed the modpack " + base.title() + " " + base.versionNumber() + " as " + instance.id());
        return new Result(instance.id(), List.copyOf(blocked));
    }

    /**
     * Unpacks a folder of the pack into the game directory.
     *
     * @param zip       the pack
     * @param prefix    the folder in the pack, ending with {@code /}
     * @param directory the game directory
     * @return the paths of the unpacked files, relative to the game directory
     * @throws IOException if a file can't be written or points outside the game directory
     */
    private static List<String> unpack(ZipFile zip, String prefix, Path directory) throws IOException {
        List<String> paths = new ArrayList<>();
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            String name = entry.getName().replace('\\', '/');
            if (!name.startsWith(prefix) || entry.isDirectory() || name.length() == prefix.length()) continue;
            String path = safePath(name.substring(prefix.length()));
            Path target = directory.resolve(path);
            Files.createDirectories(target.getParent());
            try (InputStream input = zip.getInputStream(entry)) {
                Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
            }
            paths.add(path);
        }
        return paths;
    }

    /**
     * @param path a relative path from a pack
     * @return the path with {@code /}, checked
     * @throws IOException if it is absolute, leaves the game directory or is empty
     */
    static String safePath(String path) throws IOException {
        String normalized = path.replace('\\', '/');
        if (normalized.isBlank() || normalized.startsWith("/") || normalized.contains(":")) throw new IOException("Invalid path in pack: " + path);
        for (String part : normalized.split("/")) {
            if (part.equals("..") || part.equals(".")) throw new IOException("Invalid path in pack: " + path);
        }
        return normalized;
    }

    /**
     * @param url an address
     * @return {@code true} if it is https on a host Modrinth packs may download from
     */
    static boolean allowedHost(String url) {
        try {
            URI uri = URI.create(url);
            return "https".equals(uri.getScheme()) && uri.getHost() != null && MODRINTH_HOSTS.contains(uri.getHost().toLowerCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * @param file a file of the CurseForge API
     * @return its SHA-1, {@code null} if it has none
     */
    private static String sha1(JsonNode file) {
        for (JsonNode hash : file.path("hashes")) {
            if (hash.path("algo").asInt() == 1) return nullIfBlank(hash.path("value").asString(""));
        }
        return null;
    }

    /**
     * @param value a text
     * @param max   the most characters
     * @return the text, cut to the limit
     */
    private static String truncate(String value, int max) {
        if (value.length() <= max) return value;
        return value.substring(0, max);
    }

    /**
     * @param value a text
     * @return the text, {@code null} if it is blank
     */
    private static String nullIfBlank(String value) {
        if (value == null || value.isBlank()) return null;
        return value;
    }
}

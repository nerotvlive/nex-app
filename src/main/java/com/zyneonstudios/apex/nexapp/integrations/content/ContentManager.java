package com.zyneonstudios.apex.nexapp.integrations.content;

import com.zyneonstudios.apex.nexapp.downloads.DownloadManager;
import com.zyneonstudios.apex.nexapp.downloads.ResumableDownload;
import com.zyneonstudios.apex.nexapp.integrations.curseforge.CurseforgeApi;
import com.zyneonstudios.apex.nexapp.integrations.modrinth.ModrinthApi;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.stream.Stream;

/**
 * The file content of instances ({@link ContentKind}): lists it with what the files say about themselves and what
 * Modrinth or CurseForge know about them, switches files on and off ({@code .disabled}), deletes and adds files,
 * lists the versions of a recognised project and changes a file to another version through the
 * {@link DownloadManager}, and checks for updates.
 */
public final class ContentManager {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("ContentManager");

    /** The kind of download groups that change content. */
    public static final String DOWNLOAD_KIND = "content";

    /** How many files are hashed or checked at the same time. */
    private static final int PARALLEL = 8;

    /**
     * A content file as the library shows it.
     *
     * @param file        the file name in the folder, with {@code .disabled} if it is switched off
     * @param name        the name to show: the project, else what the file says, else the file name
     * @param enabled     {@code true} if the game loads it
     * @param folder      {@code true} for a pack folder (can't be switched off or recognised)
     * @param size        the size in bytes, {@code 0} for folders
     * @param modified    the modification time in milliseconds
     * @param sha1        the SHA-1, {@code null} for folders
     * @param version     the version to show, {@code null} if unknown
     * @param authors     the authors to show
     * @param description what the file says about itself, {@code null} without
     * @param localIcon   {@code true} if the file brought an icon ({@code content.icon})
     * @param match       what the platform the file is followed on knows about it, {@code null} if nothing (yet)
     * @param sources     the platforms that know exactly this file, the followed one is {@code match.source}
     * @param update      a newer version on the followed platform, {@code null} if none is known
     */
    public record ContentFile(String file, String name, boolean enabled, boolean folder, long size, long modified,
                              String sha1, String version, List<String> authors, String description, boolean localIcon,
                              ContentCache.Identity match, List<String> sources, ContentCache.Update update) {
    }

    /**
     * A version of a recognised project.
     *
     * @param id           the version (Modrinth) or file (CurseForge) id
     * @param name         the name
     * @param number       the version number or file name
     * @param type         {@code release}, {@code beta} or {@code alpha}
     * @param date         when it was published, ISO text
     * @param gameVersions the Minecraft versions
     * @param loaders      the mod loaders
     * @param available    {@code false} if the platform doesn't allow apps to download it
     */
    public record ContentVersion(String id, String name, String number, String type, String date,
                                 List<String> gameVersions, List<String> loaders, boolean available) {
    }

    /**
     * A project on another platform that seems to be the same as the one of a file.
     *
     * @param source    the platform
     * @param projectId the project id
     * @param title     the name
     * @param iconUrl   the icon, {@code null} without one
     * @param url       the page
     */
    public record Counterpart(String source, String projectId, String title, String iconUrl, String url) {
    }

    /**
     * The result of adding files.
     *
     * @param added    the file names that were added
     * @param rejected the file names that don't fit the kind
     */
    public record Added(List<String> added, List<String> rejected) {
    }

    /** The cache of hashes, identities and metadata. */
    private final ContentCache cache;

    /**
     * @param cache the cache of hashes, identities and metadata
     */
    public ContentManager(ContentCache cache) {
        this.cache = cache;
    }

    /**
     * @return the cache
     */
    public ContentCache cache() {
        return cache;
    }

    /**
     * Lists the content of a kind. Hashes are read in parallel and cached; nothing is asked online.
     *
     * @param instance the instance
     * @param kind     the kind
     * @return the content, sorted by name
     * @throws IOException if the folder can't be read
     */
    public List<ContentFile> list(LocalInstance instance, ContentKind kind) throws IOException {
        Path folder = folder(instance, kind);
        if (!Files.isDirectory(folder)) return List.of();
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
            for (Path file : stream) {
                if (kind.accepts(file)) files.add(file);
            }
        }
        long now = System.currentTimeMillis();
        String updateLoader = kind.loaderBound() ? instance.loader().name() : "";
        ContentPreferences preferences = new ContentPreferences(instance.directory());
        List<ContentFile> result = new ArrayList<>();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Semaphore slots = new Semaphore(PARALLEL);
            List<Future<ContentFile>> futures = new ArrayList<>();
            for (Path file : files) {
                futures.add(executor.submit(() -> {
                    slots.acquire();
                    try {
                        return describe(file, instance.minecraftVersion(), updateLoader, now, preferences);
                    } finally {
                        slots.release();
                    }
                }));
            }
            for (Future<ContentFile> future : futures) {
                ContentFile entry = future.get();
                if (entry != null) result.add(entry);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while listing content", e);
        } catch (ExecutionException e) {
            throw new IOException("Couldn't list content: " + e.getCause().getMessage(), e.getCause());
        }
        cache.save();
        result.sort(Comparator.comparing((ContentFile entry) -> entry.name().toLowerCase(Locale.ROOT)).thenComparing(ContentFile::file));
        return result;
    }

    /**
     * @param file        a content file or folder
     * @param gameVersion the Minecraft version of the instance
     * @param loader      the loader the update checks were made for
     * @param now         the current time
     * @param preferences the platforms chosen for files of the instance
     * @return the file as the library shows it, {@code null} if it vanished meanwhile
     * @throws IOException if the file can't be read
     */
    private ContentFile describe(Path file, String gameVersion, String loader, long now, ContentPreferences preferences) throws IOException {
        String fileName = file.getFileName().toString();
        boolean enabled = !fileName.endsWith(ContentKind.DISABLED_SUFFIX);
        String base = ContentKind.baseName(fileName);
        try {
            if (Files.isDirectory(file)) {
                LocalMetadata meta = LocalMetadata.read(file);
                return new ContentFile(fileName, base, true, true, 0, Files.getLastModifiedTime(file).toMillis(), null,
                        null, List.of(), meta.description(), false, null, List.of(), null);
            }
            ContentCache.Hashes hashes = cache.hashes(file);
            ContentCache.Meta meta = cache.metadata(file, hashes.sha1());
            List<String> sources = sources(hashes.sha1());
            ContentCache.Identity match = preferred(hashes.sha1(), sources, preferences);
            ContentCache.Update update = null;
            if (match != null) {
                update = cache.update(ContentCache.updateKey(hashes.sha1(), match.source(), loader, gameVersion), now);
                if (update != null && update.versionId() == null) update = null;
            }
            String name = firstOf(match == null ? null : match.title(), meta.name(), stripExtension(base));
            String version = firstOf(match == null ? null : match.versionNumber(), meta.version(), null);
            List<String> authors = match != null && !match.authors().isEmpty() ? match.authors() : meta.authors();
            return new ContentFile(fileName, name, enabled, false, hashes.size(), hashes.modified(), hashes.sha1(),
                    version, authors == null ? List.of() : authors, meta.description(), meta.icon(), match, sources, update);
        } catch (NoSuchFileException e) {
            return null;
        }
    }

    /**
     * @param sha1 a hash
     * @return the platforms that know it, Modrinth first
     */
    private List<String> sources(String sha1) {
        List<String> sources = new ArrayList<>();
        for (String source : List.of(ContentPlatforms.MODRINTH, ContentPlatforms.CURSEFORGE)) {
            ContentCache.Identity identity = cache.identity(sha1, source);
            if (identity != null && identity.source() != null) sources.add(source);
        }
        return sources;
    }

    /**
     * @param sha1        a hash
     * @param sources     the platforms that know it
     * @param preferences the platforms chosen for files of the instance
     * @return what the chosen platform knows, else the first that knows it, {@code null} if none does
     */
    private ContentCache.Identity preferred(String sha1, List<String> sources, ContentPreferences preferences) {
        if (sources.isEmpty()) return null;
        String chosen = preferences.source(sha1);
        String source = chosen != null && sources.contains(chosen) ? chosen : sources.getFirst();
        return cache.identity(sha1, source);
    }

    /**
     * Follows a file on another platform that knows exactly this file.
     *
     * @param instance the instance
     * @param kind     the kind
     * @param fileName the file name as listed
     * @param source   the platform
     * @throws IOException if the file can't be read or the choice can't be saved
     * @throws IllegalStateException if the platform doesn't know the file
     */
    public void setSource(LocalInstance instance, ContentKind kind, String fileName, String source) throws IOException {
        Path file = child(folder(instance, kind), fileName);
        if (!Files.isRegularFile(file)) throw new NoSuchFileException(fileName);
        String sha1 = cache.hashes(file).sha1();
        if (!sources(sha1).contains(source)) throw new IllegalStateException("The platform doesn't know this file");
        ContentPreferences preferences = new ContentPreferences(instance.directory());
        preferences.source(sha1, source);
        preferences.save();
    }

    /**
     * Looks for the project of a file on another platform, by slug and then by name.
     *
     * @param instance the instance
     * @param kind     the kind
     * @param fileName the file name as listed
     * @param source   the other platform
     * @return the project there, {@code null} if none was found
     * @throws IOException if the platform can't be reached
     * @throws IllegalStateException if the file isn't recognised
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public Counterpart counterpart(LocalInstance instance, ContentKind kind, String fileName, String source) throws IOException, InterruptedException {
        ContentCache.Identity identity = recognised(instance, kind, fileName);
        String title = identity.title() == null ? "" : identity.title();
        if (ContentPlatforms.MODRINTH.equals(source)) {
            JsonNode project = identity.slug() == null || identity.slug().isBlank() ? null : ContentPlatforms.modrinth().project(identity.slug());
            if (project != null && kind.modrinthType().equals(project.path("project_type").asString(""))) {
                return new Counterpart(source, project.path("id").asString(), project.path("title").asString(""),
                        project.path("icon_url").asString(null), "https://modrinth.com/" + kind.modrinthType() + "/" + project.path("slug").asString(""));
            }
            for (JsonNode hit : ContentPlatforms.modrinth().search(title, kind.modrinthType(), 5)) {
                if (sameName(hit.path("title").asString(""), title)) {
                    return new Counterpart(source, hit.path("project_id").asString(), hit.path("title").asString(""),
                            hit.path("icon_url").asString(null), "https://modrinth.com/" + kind.modrinthType() + "/" + hit.path("slug").asString(""));
                }
            }
            return null;
        }
        CurseforgeApi curseforge = ContentPlatforms.curseforge();
        JsonNode project = identity.slug() == null || identity.slug().isBlank() ? null : curseforge.findBySlug(identity.slug(), kind.curseforgeClass());
        if (project == null && !title.isBlank()) {
            for (JsonNode hit : curseforge.search(new CurseforgeApi.Search(title, kind.curseforgeClass(), List.of(), List.of(), List.of(), 2, true, 0, 10)).path("data")) {
                if (sameName(hit.path("name").asString(""), title)) {
                    project = hit;
                    break;
                }
            }
        }
        if (project == null) return null;
        return new Counterpart(source, String.valueOf(project.path("id").asLong()), project.path("name").asString(""),
                project.path("logo").path("thumbnailUrl").asString(null), project.path("websiteUrl").asString(null));
    }

    /**
     * @param a a project name
     * @param b another project name
     * @return {@code true} if they are equal without case, spaces and punctuation
     */
    private static boolean sameName(String a, String b) {
        String left = a.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        String right = b.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return !left.isEmpty() && left.equals(right);
    }

    /**
     * Looks the files of a kind up on Modrinth and CurseForge.
     *
     * @param instance the instance
     * @param kind     the kind
     * @param force    {@code true} to look up files that are already known or unknown again
     * @return how it went
     * @throws IOException if the folder can't be read
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public ContentIdentifier.Result identify(LocalInstance instance, ContentKind kind, boolean force) throws IOException, InterruptedException {
        List<ContentIdentifier.Item> items = new ArrayList<>();
        for (ContentFile entry : list(instance, kind)) {
            if (entry.sha1() != null) {
                items.add(new ContentIdentifier.Item(folder(instance, kind).resolve(entry.file()), entry.sha1()));
            }
        }
        CurseforgeApi curseforge = ContentPlatforms.curseforge();
        return new ContentIdentifier(cache, ContentPlatforms.modrinth(), curseforge).identify(items, force);
    }

    /**
     * Switches a file on or off by adding or removing {@code .disabled}.
     *
     * @param instance the instance
     * @param kind     the kind
     * @param fileName the file name as listed
     * @param enabled  {@code true} to switch it on
     * @return the new file name
     * @throws IOException if the file can't be renamed, {@link FileAlreadyExistsException} if the other name is taken
     * @throws IllegalArgumentException if the name is invalid or the file is a folder
     */
    public String setEnabled(LocalInstance instance, ContentKind kind, String fileName, boolean enabled) throws IOException {
        Path folder = folder(instance, kind);
        Path file = child(folder, fileName);
        if (!Files.exists(file)) throw new NoSuchFileException(fileName);
        if (Files.isDirectory(file)) throw new IllegalArgumentException("Folders can't be switched off");
        String base = ContentKind.baseName(fileName);
        String target = enabled ? base : base + ContentKind.DISABLED_SUFFIX;
        if (target.equals(fileName)) return fileName;
        Path destination = folder.resolve(target);
        if (Files.exists(destination)) throw new FileAlreadyExistsException(target);
        Files.move(file, destination);
        cache.renamed(file, destination);
        cache.save();
        return target;
    }

    /**
     * Deletes files or pack folders.
     *
     * @param instance  the instance
     * @param kind      the kind
     * @param fileNames the file names as listed
     * @return the names that couldn't be deleted, for example because the game uses them
     * @throws IllegalArgumentException if a name is invalid
     */
    public List<String> delete(LocalInstance instance, ContentKind kind, List<String> fileNames) {
        Path folder = folder(instance, kind);
        List<String> failed = new ArrayList<>();
        for (String fileName : fileNames) {
            Path file = child(folder, fileName);
            try {
                deleteTree(file);
                cache.forget(file);
            } catch (IOException e) {
                LOGGER.warn("Couldn't delete " + fileName + ": " + e.getMessage());
                failed.add(fileName);
            }
        }
        cache.save();
        return failed;
    }

    /**
     * Copies files or pack folders into the folder of a kind. A file with the same name is replaced.
     *
     * @param instance the instance
     * @param kind     the kind
     * @param sources  files the user chose or dropped
     * @return what was added and what doesn't fit the kind
     * @throws IOException if a file can't be copied
     */
    public Added add(LocalInstance instance, ContentKind kind, List<Path> sources) throws IOException {
        Path folder = folder(instance, kind);
        Files.createDirectories(folder);
        List<String> added = new ArrayList<>();
        List<String> rejected = new ArrayList<>();
        for (Path source : sources) {
            String name = source.getFileName().toString();
            if (!kind.accepts(source) || name.endsWith(ContentKind.DISABLED_SUFFIX)) {
                rejected.add(name);
                continue;
            }
            Path target = folder.resolve(name);
            if (target.toAbsolutePath().normalize().equals(source.toAbsolutePath().normalize())) continue;
            if (Files.isDirectory(source)) {
                copyTree(source, target);
            } else {
                Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                Files.deleteIfExists(folder.resolve(name + ContentKind.DISABLED_SUFFIX));
            }
            added.add(name);
        }
        return new Added(added, rejected);
    }

    /**
     * Lists the versions of the project a file belongs to.
     *
     * @param instance the instance
     * @param kind     the kind
     * @param fileName  the file name as listed
     * @param source    the platform, {@code null} for the one the file is followed on
     * @param projectId the project on that platform, {@code null} for the one of the file
     * @param all       {@code true} for all versions, {@code false} only for those that fit the instance
     * @return the versions, newest first
     * @throws IOException if the platform can't be reached
     * @throws IllegalStateException if the file isn't recognised
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public List<ContentVersion> versions(LocalInstance instance, ContentKind kind, String fileName, String source, String projectId, boolean all) throws IOException, InterruptedException {
        ContentCache.Identity identity = project(instance, kind, fileName, source, projectId);
        boolean filterLoader = !all && kind.loaderBound() && instance.loader() != ModLoader.VANILLA;
        List<ContentVersion> versions = new ArrayList<>();
        if (ContentPlatforms.MODRINTH.equals(identity.source())) {
            List<String> loaders = filterLoader ? ContentPlatforms.modrinthLoaders(instance.loader()) : List.of();
            List<String> gameVersions = all ? List.of() : List.of(instance.minecraftVersion());
            for (JsonNode version : ContentPlatforms.modrinth().versions(identity.projectId(), loaders, gameVersions)) {
                versions.add(new ContentVersion(version.path("id").asString(), version.path("name").asString(""),
                        version.path("version_number").asString(""), version.path("version_type").asString("release"),
                        version.path("date_published").asString(""), strings(version.path("game_versions")),
                        strings(version.path("loaders")), true));
            }
            return versions;
        }
        String gameVersion = all ? null : instance.minecraftVersion();
        JsonNode files = ContentPlatforms.curseforge().modFiles(Long.parseLong(identity.projectId()), gameVersion, null, 0).path("files");
        for (JsonNode file : files) {
            List<String> names = strings(file.path("gameVersions"));
            if (filterLoader && !ContentPlatforms.curseforgeFits(names, instance.loader())) continue;
            versions.add(curseforgeVersion(file, names));
        }
        versions.sort(Comparator.comparing(ContentVersion::date).reversed());
        return versions;
    }

    /**
     * @param file  a file of the CurseForge API
     * @param names its game versions, which also name loaders and sides
     * @return the version to show
     */
    private static ContentVersion curseforgeVersion(JsonNode file, List<String> names) {
        List<String> gameVersions = new ArrayList<>();
        List<String> loaders = new ArrayList<>();
        for (String name : names) {
            String lower = name.toLowerCase(Locale.ROOT);
            if (List.of("forge", "fabric", "quilt", "neoforge").contains(lower)) {
                loaders.add(lower);
            } else if (!name.isEmpty() && Character.isDigit(name.charAt(0))) {
                gameVersions.add(name);
            }
        }
        String type = switch (file.path("releaseType").asInt(1)) {
            case 2 -> "beta";
            case 3 -> "alpha";
            default -> "release";
        };
        boolean available = file.hasNonNull("downloadUrl") && !file.path("downloadUrl").asString("").isBlank();
        return new ContentVersion(String.valueOf(file.path("id").asLong()), file.path("displayName").asString(""),
                file.path("fileName").asString(""), type, file.path("fileDate").asString(""), gameVersions, loaders, available);
    }

    /**
     * Replaces a file with another version of its project. The new file is downloaded in a download group of kind
     * {@link #DOWNLOAD_KIND}, checked against its SHA-1 and put in place; a switched off file stays switched off.
     *
     * @param instance  the instance
     * @param kind      the kind
     * @param fileName  the file name as listed
     * @param source    the platform, {@code null} for the one the file is followed on
     * @param projectId the project on that platform, {@code null} for the one of the file
     * @param versionId the version (Modrinth) or file (CurseForge) to change to
     * @return the new file name; it is followed on the given platform afterwards
     * @throws IOException if the download fails or the file can't be replaced
     * @throws IllegalStateException if the file isn't recognised or the platform doesn't allow the download
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public String setVersion(LocalInstance instance, ContentKind kind, String fileName, String source, String projectId, String versionId) throws IOException, InterruptedException {
        Path folder = folder(instance, kind);
        Path current = child(folder, fileName);
        ContentCache.Identity identity = project(instance, kind, fileName, source, projectId);
        Target target = target(identity, versionId);
        return download(instance, kind, identity.source(), target, current);
    }

    /**
     * A version to download.
     *
     * @param versionId     the version or file id
     * @param versionNumber the version as people read it
     * @param fileName      the file name
     * @param url           the download address
     * @param sha1          the expected SHA-1, {@code null} if unknown
     * @param size          the size, negative if unknown
     * @param published     when it was published, ISO text
     * @param raw           the version as the platform sent it
     */
    private record Target(String versionId, String versionNumber, String fileName, String url, String sha1, long size,
                          String published, JsonNode raw) {
    }

    /**
     * @param identity  the project
     * @param versionId a version of it
     * @return what to download
     * @throws IOException if the platform can't be reached
     * @throws IllegalStateException if the version belongs to another project or can't be downloaded by apps
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private Target target(ContentCache.Identity identity, String versionId) throws IOException, InterruptedException {
        if (ContentPlatforms.MODRINTH.equals(identity.source())) {
            JsonNode version = ContentPlatforms.modrinth().version(versionId);
            if (!identity.projectId().equals(version.path("project_id").asString(""))) {
                throw new IllegalStateException("The version belongs to another project");
            }
            JsonNode file = null;
            for (JsonNode candidate : version.path("files")) {
                if (file == null || candidate.path("primary").asBoolean(false)) file = candidate;
            }
            if (file == null) throw new IllegalStateException("The version has no file");
            return new Target(version.path("id").asString(), version.path("version_number").asString(""),
                    file.path("filename").asString(""), file.path("url").asString(""),
                    file.path("hashes").path("sha1").asString(null), file.path("size").asLong(-1),
                    version.path("date_published").asString(""), version);
        }
        JsonNode file = ContentPlatforms.curseforge().file(Long.parseLong(identity.projectId()), Long.parseLong(versionId));
        if (file.path("modId").asLong() != Long.parseLong(identity.projectId())) {
            throw new IllegalStateException("The file belongs to another project");
        }
        String url = file.path("downloadUrl").asString("");
        if (url.isBlank()) throw new IllegalStateException("CurseForge doesn't allow apps to download this file");
        String sha1 = null;
        for (JsonNode hash : file.path("hashes")) {
            if (hash.path("algo").asInt() == 1) sha1 = hash.path("value").asString(null);
        }
        return new Target(String.valueOf(file.path("id").asLong()), file.path("displayName").asString(""),
                file.path("fileName").asString(""), url, sha1, file.path("fileLength").asLong(-1), file.path("fileDate").asString(""), file);
    }

    /**
     * The result of installing a project.
     *
     * @param files   the file names that were added, the project and its required dependencies
     * @param skipped the projects that were already installed
     */
    public record Installed(List<String> files, List<String> skipped) {
    }

    /**
     * @param instance the instance
     * @param kind     the kind
     * @return the installed projects per platform, every platform that knows an installed file counts
     * @throws IOException if the folder can't be read
     */
    public Map<String, List<String>> installedProjects(LocalInstance instance, ContentKind kind) throws IOException {
        Map<String, List<String>> projects = new LinkedHashMap<>();
        projects.put(ContentPlatforms.MODRINTH, new ArrayList<>());
        projects.put(ContentPlatforms.CURSEFORGE, new ArrayList<>());
        for (ContentFile entry : list(instance, kind)) {
            if (entry.sha1() == null) continue;
            for (String source : entry.sources()) {
                ContentCache.Identity identity = cache.identity(entry.sha1(), source);
                if (identity != null && identity.projectId() != null && !projects.get(source).contains(identity.projectId())) {
                    projects.get(source).add(identity.projectId());
                }
            }
        }
        return projects;
    }

    /**
     * Installs a project into the folder of a kind with its required dependencies; projects that are installed already
     * are skipped, unless {@code replace} asks to install the project itself again.
     *
     * @param instance  the instance
     * @param kind      the kind
     * @param source    the platform
     * @param projectId the project
     * @param versionId the version, {@code null} for the newest that fits the instance
     * @param replace   {@code true} to replace the file of the project if it is installed already (install again),
     *                  dependencies that are installed stay as they are
     * @return what was added
     * @throws IOException if a download fails
     * @throws IllegalStateException if no version fits or the platform doesn't allow the download
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public Installed install(LocalInstance instance, ContentKind kind, String source, String projectId, String versionId, boolean replace) throws IOException, InterruptedException {
        Map<String, List<String>> installed = installedProjects(instance, kind);
        List<String> files = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        List<String> pending = new ArrayList<>();
        pending.add(projectId + "|" + (versionId == null ? "" : versionId));
        java.util.Set<String> seen = new java.util.HashSet<>();
        boolean first = true;
        while (!pending.isEmpty() && seen.size() < 64) {
            String[] next = pending.removeFirst().split("\\|", -1);
            String project = next[0];
            if (!seen.add(project)) continue;
            Path current = null;
            if (installed.getOrDefault(source, List.of()).contains(project)) {
                current = first && replace ? installedFile(instance, kind, source, project) : null;
                if (current == null) {
                    skipped.add(project);
                    first = false;
                    continue;
                }
            }
            String version = next[1].isEmpty() ? fitting(instance, kind, source, project) : next[1];
            if (version == null) {
                if (first) throw new IllegalStateException("No version fits this instance");
                LOGGER.warn("No fitting version of the dependency " + project);
                continue;
            }
            Target target = target(new ContentCache.Identity(source, project, null, null, null, null, List.of(), null, null, null, 0), version);
            files.add(download(instance, kind, source, target, current));
            for (String dependency : requiredDependencies(source, target.raw())) {
                pending.add(dependency);
            }
            first = false;
        }
        return new Installed(files, skipped);
    }

    /**
     * Installs a world of CurseForge (the only platform with worlds) into the {@code saves} folder: the file is
     * downloaded, checked against its SHA-1 and unpacked like an added zip file, see {@link WorldList#add}. A world that
     * is there already is never replaced, it gets a free folder name like {@code Name (2)}.
     *
     * @param instance  the instance
     * @param projectId the project on CurseForge
     * @param versionId the file, {@code null} for the one that fits the instance best, see {@link #fittingWorld}
     * @return the folder name of the new world
     * @throws IOException if the download fails or the file holds no world
     * @throws IllegalStateException if no file fits or CurseForge doesn't allow the download
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public Installed installWorld(LocalInstance instance, String projectId, String versionId) throws IOException, InterruptedException {
        String version = versionId;
        if (version == null) {
            JsonNode files = ContentPlatforms.curseforge().modFiles(Long.parseLong(projectId), null, null, 0).path("files");
            version = fittingWorld(files, instance.minecraftVersion());
            if (version == null) throw new IllegalStateException("No version fits this instance");
        }
        Target target = target(new ContentCache.Identity(ContentPlatforms.CURSEFORGE, projectId, null, null, null, null, List.of(), null, null, null, 0), version);
        String fileName = target.fileName();
        if (fileName.isBlank() || fileName.contains("/") || fileName.contains("\\") || (OperatingSystem.isWindows() && fileName.contains(":")) || fileName.startsWith(".")) {
            throw new IOException("The platform sent an invalid file name");
        }
        Path staging = Files.createDirectories(LocalInstances.dataFolder(instance.directory()).resolve("downloads"));
        Path downloaded = staging.resolve(fileName);
        DownloadManager.Job job = DownloadManager.INSTANCE.enqueue(DOWNLOAD_KIND, fileName);
        try {
            job.execute(() -> ResumableDownload.download(target.url(), downloaded, null, target.size(), job));
            if (target.sha1() != null && !target.sha1().equalsIgnoreCase(ContentCache.sha1(downloaded))) {
                throw new IOException("The downloaded file doesn't match its checksum");
            }
            Added added;
            synchronized (lock(instance)) {
                added = WorldList.add(instance, List.of(downloaded));
            }
            if (added.added().isEmpty()) throw new IOException("The file holds no world");
            return new Installed(added.added(), List.of());
        } finally {
            Files.deleteIfExists(downloaded);
        }
    }

    /**
     * Picks the file of a world for an instance: the newest file made for exactly its Minecraft version, else the
     * newest file for the newest older version. Minecraft upgrades an older world when it opens it, a world of a newer
     * version can break, so newer files are never picked.
     *
     * @param files     the files of the project as CurseForge sends them
     * @param minecraft the Minecraft version of the instance
     * @return the id of the file, {@code null} if none fits or none may be downloaded
     */
    static String fittingWorld(JsonNode files, String minecraft) {
        int[] wanted = release(minecraft);
        JsonNode exact = null;
        JsonNode older = null;
        int[] olderVersion = null;
        for (JsonNode file : files) {
            if (file.path("downloadUrl").asString("").isBlank()) continue;
            String date = file.path("fileDate").asString("");
            int[] newest = null;
            boolean matches = false;
            for (String gameVersion : strings(file.path("gameVersions"))) {
                if (gameVersion.equals(minecraft)) matches = true;
                int[] parsed = release(gameVersion);
                if (parsed != null && wanted != null && compare(parsed, wanted) <= 0 && (newest == null || compare(parsed, newest) > 0)) newest = parsed;
            }
            if (matches) {
                if (exact == null || date.compareTo(exact.path("fileDate").asString("")) > 0) exact = file;
            } else if (newest != null) {
                int order = olderVersion == null ? 1 : compare(newest, olderVersion);
                if (order > 0 || (order == 0 && date.compareTo(older.path("fileDate").asString("")) > 0)) {
                    older = file;
                    olderVersion = newest;
                }
            }
        }
        JsonNode best = exact != null ? exact : older;
        return best == null ? null : String.valueOf(best.path("id").asLong());
    }

    /**
     * @param version a Minecraft version like {@code 1.21.4}
     * @return its numbers, {@code null} for anything that isn't a release (snapshots, loaders like {@code Forge})
     */
    private static int[] release(String version) {
        if (version == null || !version.matches("\\d+(\\.\\d+){1,3}")) return null;
        String[] parts = version.split("\\.");
        int[] numbers = new int[parts.length];
        for (int index = 0; index < parts.length; index++) {
            try {
                numbers[index] = Integer.parseInt(parts[index]);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return numbers;
    }

    /**
     * @param first  the numbers of a release
     * @param second the numbers of another release
     * @return below zero if the first is older, zero if both are the same, above zero if the first is newer; a missing
     * number counts as zero, so {@code 1.21} is {@code 1.21.0}
     */
    private static int compare(int[] first, int[] second) {
        for (int index = 0; index < Math.max(first.length, second.length); index++) {
            int a = index < first.length ? first[index] : 0;
            int b = index < second.length ? second[index] : 0;
            if (a != b) return Integer.compare(a, b);
        }
        return 0;
    }

    /**
     * @param instance the instance
     * @param kind     the kind
     * @param source   the platform
     * @param project  the project on that platform
     * @return the installed file of the project, {@code null} if none is found
     * @throws IOException if the folder can't be read
     */
    private Path installedFile(LocalInstance instance, ContentKind kind, String source, String project) throws IOException {
        for (ContentFile entry : list(instance, kind)) {
            if (entry.sha1() == null) continue;
            ContentCache.Identity identity = cache.identity(entry.sha1(), source);
            if (identity != null && project.equals(identity.projectId())) {
                return child(folder(instance, kind), entry.file());
            }
        }
        return null;
    }

    /**
     * @param source the platform
     * @param raw    a version (Modrinth) or file (CurseForge) of the API
     * @return the required dependencies as {@code project|version}, the version may be empty
     */
    private static List<String> requiredDependencies(String source, JsonNode raw) {
        List<String> dependencies = new ArrayList<>();
        if (ContentPlatforms.MODRINTH.equals(source)) {
            for (JsonNode dependency : raw.path("dependencies")) {
                if (!"required".equals(dependency.path("dependency_type").asString(""))) continue;
                String project = dependency.path("project_id").asString("");
                if (project.isBlank()) continue;
                dependencies.add(project + "|" + dependency.path("version_id").asString(""));
            }
            return dependencies;
        }
        for (JsonNode dependency : raw.path("dependencies")) {
            if (dependency.path("relationType").asInt() == 3) dependencies.add(dependency.path("modId").asLong() + "|");
        }
        return dependencies;
    }

    /**
     * @param instance  the instance
     * @param kind      the kind
     * @param source    the platform
     * @param projectId the project
     * @return the newest version that fits the instance and may be downloaded, {@code null} if none does
     * @throws IOException if the platform can't be reached
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private String fitting(LocalInstance instance, ContentKind kind, String source, String projectId) throws IOException, InterruptedException {
        boolean filterLoader = kind.loaderBound() && instance.loader() != ModLoader.VANILLA;
        if (ContentPlatforms.MODRINTH.equals(source)) {
            List<String> loaders = filterLoader ? ContentPlatforms.modrinthLoaders(instance.loader()) : List.of();
            JsonNode versions = ContentPlatforms.modrinth().versions(projectId, loaders, List.of(instance.minecraftVersion()));
            JsonNode best = null;
            for (JsonNode version : versions) {
                if ("release".equals(version.path("version_type").asString(""))) {
                    best = version;
                    break;
                }
                if (best == null) best = version;
            }
            return best == null ? null : best.path("id").asString(null);
        }
        JsonNode files = ContentPlatforms.curseforge().modFiles(Long.parseLong(projectId), instance.minecraftVersion(), null, 0).path("files");
        JsonNode best = null;
        for (JsonNode file : files) {
            if (filterLoader && !ContentPlatforms.curseforgeFits(strings(file.path("gameVersions")), instance.loader())) continue;
            if (file.path("downloadUrl").asString("").isBlank()) continue;
            if (best == null || file.path("fileDate").asString("").compareTo(best.path("fileDate").asString("")) > 0) best = file;
        }
        return best == null ? null : String.valueOf(best.path("id").asLong());
    }

    /** One lock per game directory, so parallel downloads into one instance don't overwrite each other's settings. */
    private static final Map<Path, Object> LOCKS = new ConcurrentHashMap<>();

    /**
     * @param instance an instance
     * @return the lock for changes of its content settings
     */
    private static Object lock(LocalInstance instance) {
        return LOCKS.computeIfAbsent(instance.directory().toAbsolutePath().normalize(), _ -> new Object());
    }

    /**
     * Downloads a version into the folder of a kind and follows it on its platform.
     *
     * @param instance the instance
     * @param kind     the kind
     * @param source   the platform
     * @param target   what to download
     * @param replaced a file that the download replaces, {@code null} for none
     * @return the new file name
     * @throws IOException if the download fails or doesn't match its checksum
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private String download(LocalInstance instance, ContentKind kind, String source, Target target, Path replaced) throws IOException, InterruptedException {
        Path folder = folder(instance, kind);
        Files.createDirectories(folder);
        boolean enabled = replaced == null || !replaced.getFileName().toString().endsWith(ContentKind.DISABLED_SUFFIX);
        String newName = target.fileName() + (enabled ? "" : ContentKind.DISABLED_SUFFIX);
        if (target.fileName().isBlank() || newName.contains("/") || newName.contains("\\") || (OperatingSystem.isWindows() && newName.contains(":")) || newName.startsWith(".")) {
            throw new IOException("The platform sent an invalid file name");
        }
        Path staging = Files.createDirectories(LocalInstances.dataFolder(instance.directory()).resolve("downloads"));
        Path downloaded = staging.resolve(target.fileName());
        DownloadManager.Job job = DownloadManager.INSTANCE.enqueue(DOWNLOAD_KIND, target.fileName());
        try {
            job.execute(() -> ResumableDownload.download(target.url(), downloaded, null, target.size(), job));
            String sha1 = ContentCache.sha1(downloaded);
            if (target.sha1() != null && !target.sha1().equalsIgnoreCase(sha1)) {
                throw new IOException("The downloaded file doesn't match its checksum");
            }
            Path destination = folder.resolve(newName);
            Files.move(downloaded, destination, StandardCopyOption.REPLACE_EXISTING);
            if (replaced != null && !destination.equals(replaced)) {
                Files.deleteIfExists(replaced);
                cache.forget(replaced);
            }
            synchronized (lock(instance)) {
                ContentPreferences preferences = new ContentPreferences(instance.directory());
                preferences.source(sha1, source);
                preferences.save();
            }
            new ContentIdentifier(cache, ContentPlatforms.modrinth(), ContentPlatforms.curseforge())
                    .identify(List.of(new ContentIdentifier.Item(destination, sha1)), true);
            return newName;
        } finally {
            Files.deleteIfExists(downloaded);
        }
    }

    /**
     * Checks the recognised files of a kind for newer versions that fit the instance.
     *
     * @param instance the instance
     * @param kind     the kind
     * @param force    {@code true} to check every file, {@code false} only those not checked in the last hours
     * @return how many files have an update
     * @throws IOException if the folder can't be read or no platform can be reached
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public int checkUpdates(LocalInstance instance, ContentKind kind, boolean force) throws IOException, InterruptedException {
        long now = System.currentTimeMillis();
        String loaderKey = kind.loaderBound() ? instance.loader().name() : "";
        List<String> loaders = kind.loaderBound() ? ContentPlatforms.modrinthLoaders(instance.loader()) : List.of();
        Map<String, ContentCache.Identity> modrinth = new LinkedHashMap<>();
        Map<String, List<String>> curseforge = new LinkedHashMap<>();
        Map<String, ContentCache.Identity> curseforgeIdentities = new HashMap<>();
        int found = 0;
        for (ContentFile entry : list(instance, kind)) {
            if (entry.match() == null) continue;
            String key = ContentCache.updateKey(entry.sha1(), entry.match().source(), loaderKey, instance.minecraftVersion());
            if (!force && cache.update(key, now) != null) {
                if (entry.update() != null) found++;
                continue;
            }
            if (ContentPlatforms.MODRINTH.equals(entry.match().source())) {
                modrinth.put(entry.sha1(), entry.match());
            } else {
                curseforge.computeIfAbsent(entry.match().projectId(), ignored -> new ArrayList<>()).add(entry.sha1());
                curseforgeIdentities.put(entry.sha1(), entry.match());
            }
        }
        IOException failure = null;
        if (!modrinth.isEmpty()) {
            try {
                ObjectNode latest = ContentPlatforms.modrinth().latestByHashes(modrinth.keySet(), loaders, List.of(instance.minecraftVersion()));
                for (Map.Entry<String, ContentCache.Identity> entry : modrinth.entrySet()) {
                    JsonNode version = latest.path(entry.getKey());
                    ContentCache.Update update = newer(entry.getValue(), version.path("id").asString(null),
                            version.path("version_number").asString(""), version.path("date_published").asString(""), now);
                    cache.update(ContentCache.updateKey(entry.getKey(), ContentPlatforms.MODRINTH, loaderKey, instance.minecraftVersion()), update);
                    if (update.versionId() != null) found++;
                }
            } catch (ModrinthApi.ModrinthException e) {
                failure = e;
            }
        }
        if (!curseforge.isEmpty()) {
            try {
                found += curseforgeUpdates(instance, kind, curseforge, curseforgeIdentities, loaderKey, now);
            } catch (IOException e) {
                failure = e;
            }
        }
        cache.save();
        if (failure != null && found == 0) throw failure;
        return found;
    }

    /**
     * @param instance   the instance
     * @param kind       the kind
     * @param projects   SHA-1 hashes by CurseForge project
     * @param identities the identities by SHA-1
     * @param loaderKey  the loader of the update key
     * @param now        the current time
     * @return how many files have an update
     * @throws IOException if CurseForge can't be reached
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private int curseforgeUpdates(LocalInstance instance, ContentKind kind, Map<String, List<String>> projects,
                                  Map<String, ContentCache.Identity> identities, String loaderKey, long now) throws IOException, InterruptedException {
        int found = 0;
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Semaphore slots = new Semaphore(PARALLEL);
            Map<String, Future<JsonNode>> answers = new LinkedHashMap<>();
            for (String projectId : projects.keySet()) {
                answers.put(projectId, executor.submit(() -> {
                    slots.acquire();
                    try {
                        return ContentPlatforms.curseforge().modFiles(Long.parseLong(projectId), instance.minecraftVersion(), null, 0).path("files");
                    } finally {
                        slots.release();
                    }
                }));
            }
            for (Map.Entry<String, Future<JsonNode>> answer : answers.entrySet()) {
                JsonNode best = null;
                for (JsonNode file : answer.getValue().get()) {
                    boolean fits = !kind.loaderBound() || ContentPlatforms.curseforgeFits(strings(file.path("gameVersions")), instance.loader());
                    if (!fits) continue;
                    if (best == null || file.path("fileDate").asString("").compareTo(best.path("fileDate").asString("")) > 0) best = file;
                }
                for (String sha1 : projects.get(answer.getKey())) {
                    ContentCache.Update update = best == null
                            ? new ContentCache.Update(null, null, now)
                            : newer(identities.get(sha1), String.valueOf(best.path("id").asLong()), best.path("displayName").asString(""), best.path("fileDate").asString(""), now);
                    cache.update(ContentCache.updateKey(sha1, ContentPlatforms.CURSEFORGE, loaderKey, instance.minecraftVersion()), update);
                    if (update.versionId() != null) found++;
                }
            }
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException io) throw io;
            throw new IOException("CurseForge update check failed", e.getCause());
        }
        return found;
    }

    /**
     * @param current       what the installed file is
     * @param versionId     the newest fitting version, {@code null} if there is none
     * @param versionNumber its number
     * @param published     when it was published
     * @param now           the current time
     * @return an update if the version is another and newer one, else an update without version
     */
    private static ContentCache.Update newer(ContentCache.Identity current, String versionId, String versionNumber, String published, long now) {
        if (versionId == null || versionId.equals(current.versionId())) {
            return new ContentCache.Update(null, null, now);
        }
        if (current.published() != null && !isAfter(published, current.published())) {
            return new ContentCache.Update(null, null, now);
        }
        return new ContentCache.Update(versionId, versionNumber, now);
    }

    /**
     * @param candidate an ISO time
     * @param reference another ISO time
     * @return {@code true} if the candidate is later, or one of them can't be read
     */
    private static boolean isAfter(String candidate, String reference) {
        try {
            return Instant.parse(candidate).isAfter(Instant.parse(reference));
        } catch (DateTimeParseException e) {
            return true;
        }
    }

    /**
     * @param instance the instance
     * @param kind     the kind
     * @param fileName a file name as listed
     * @return what the platform the file is followed on knows about it
     * @throws IOException if the file can't be read
     * @throws IllegalStateException if nobody knows it
     */
    private ContentCache.Identity recognised(LocalInstance instance, ContentKind kind, String fileName) throws IOException {
        Path file = child(folder(instance, kind), fileName);
        if (!Files.isRegularFile(file)) throw new NoSuchFileException(fileName);
        String sha1 = cache.hashes(file).sha1();
        ContentCache.Identity identity = preferred(sha1, sources(sha1), new ContentPreferences(instance.directory()));
        if (identity == null) throw new IllegalStateException("The file isn't recognised");
        return identity;
    }

    /**
     * @param instance  the instance
     * @param kind      the kind
     * @param fileName  a file name as listed
     * @param source    a platform, {@code null} for the one the file is followed on
     * @param projectId a project on it, {@code null} for the one of the file
     * @return the project to list versions of or download from; with an explicit project only source and id are set
     * @throws IOException if the file can't be read
     * @throws IllegalStateException if no project is given and nobody knows the file
     * @throws IllegalArgumentException if the platform is unknown
     */
    private ContentCache.Identity project(LocalInstance instance, ContentKind kind, String fileName, String source, String projectId) throws IOException {
        if (source == null || projectId == null) return recognised(instance, kind, fileName);
        if (!ContentPlatforms.MODRINTH.equals(source) && !ContentPlatforms.CURSEFORGE.equals(source)) {
            throw new IllegalArgumentException("Unknown platform");
        }
        if (!Files.isRegularFile(child(folder(instance, kind), fileName))) throw new NoSuchFileException(fileName);
        return new ContentCache.Identity(source, projectId, null, null, null, null, List.of(), null, null, null, 0);
    }

    /**
     * @param instance the instance
     * @param kind     the kind
     * @return the folder of the kind in the game directory
     */
    public static Path folder(LocalInstance instance, ContentKind kind) {
        return instance.directory().resolve(kind.folder());
    }

    /**
     * @param folder a folder
     * @param name   a file name from the frontend
     * @return the file in the folder
     * @throws IllegalArgumentException if the name isn't a plain file name of that folder
     */
    public static Path child(Path folder, String name) {
        if (name == null || name.isBlank() || name.contains("/") || name.contains("\\") || (OperatingSystem.isWindows() && name.contains(":")) || name.equals(".") || name.equals("..")) {
            throw new IllegalArgumentException("Invalid file name");
        }
        Path file = folder.resolve(name).normalize();
        if (!folder.normalize().equals(file.getParent())) throw new IllegalArgumentException("Invalid file name");
        return file;
    }

    /**
     * @param path a file or folder
     * @throws IOException if something can't be deleted
     */
    public static void deleteTree(Path path) throws IOException {
        if (!Files.exists(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return;
        if (Files.isDirectory(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            try (Stream<Path> walk = Files.walk(path)) {
                List<Path> paths = walk.sorted(Comparator.reverseOrder()).toList();
                for (Path entry : paths) {
                    Files.delete(entry);
                }
            }
            return;
        }
        Files.delete(path);
    }

    /**
     * @param source a folder
     * @param target where the copy goes, replaced if it exists
     * @throws IOException if something can't be copied
     */
    public static void copyTree(Path source, Path target) throws IOException {
        deleteTree(target);
        try (Stream<Path> walk = Files.walk(source)) {
            for (Path entry : walk.toList()) {
                Path destination = target.resolve(source.relativize(entry).toString());
                if (Files.isDirectory(entry)) {
                    Files.createDirectories(destination);
                } else {
                    Files.copy(entry, destination, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    /**
     * @param values candidates
     * @return the first that isn't blank, {@code null} if none
     */
    private static String firstOf(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value;
        }
        return null;
    }

    /**
     * @param name a file name
     * @return the name without {@code .jar} or {@code .zip}
     */
    private static String stripExtension(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".jar") || lower.endsWith(".zip")) return name.substring(0, name.length() - 4);
        return name;
    }

    /**
     * @param array a JSON array of strings
     * @return the strings
     */
    private static List<String> strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(value -> values.add(value.asString("")));
        return values;
    }
}

package com.zyneonstudios.apex.nexapp.integrations.packs;

import com.zyneonstudios.apex.nexapp.downloads.DownloadManager;
import com.zyneonstudios.apex.nexapp.downloads.ResumableDownload;
import com.zyneonstudios.apex.nexapp.integrations.content.ContentCache;
import com.zyneonstudios.apex.nexapp.integrations.content.ContentKind;
import com.zyneonstudios.apex.nexapp.integrations.content.ContentManager;
import com.zyneonstudios.apex.nexapp.integrations.content.ContentPlatforms;
import com.zyneonstudios.apex.nexapp.integrations.content.ContentPreferences;
import com.zyneonstudios.apex.nexapp.integrations.curseforge.CurseforgeApi;
import com.zyneonstudios.apex.nexapp.integrations.nex.RemoteZyndex;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.InstanceChanges;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.InstanceSettings;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.minecraft.Downloader;
import com.zyneonstudios.apex.nexapp.minecraft.InstallListener;
import com.zyneonstudios.apex.nexapp.minecraft.LoaderVersions;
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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Installs, updates and repairs modpacks of Modrinth and CurseForge. A new pack becomes a new instance: the pack is
 * downloaded, the instance is created with its Minecraft version, mod loader, metadata and pictures, its files are
 * downloaded in parallel (checked by SHA-1), the overrides are unpacked and the instance is linked to the project
 * ({@link PackLink}). While that happens the instance is marked as being installed, so it is neither listed nor
 * started. Everything runs in one download group of kind {@link #DOWNLOAD_KIND}; a retry continues where it stopped,
 * a cancelled or failed install removes the half installed instance. An update replaces the files the old version
 * brought and keeps the files the user added; a repair downloads the files of the installed version again.
 */
public final class PackInstaller {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("PackInstaller");

    /** The largest manifest of a pack that is read, in bytes, so a broken or hostile pack can't fill the memory. */
    private static final int MAX_MANIFEST_SIZE = 32 * 1024 * 1024;

    /** The kind of the download group. */
    public static final String DOWNLOAD_KIND = "modpack";

    /** The hosts files of Modrinth packs may come from, as the format allows. */
    private static final Set<String> MODRINTH_HOSTS = Set.of("cdn.modrinth.com", "github.com", "raw.githubusercontent.com", "gitlab.com");

    /** The file types of gallery pictures that are taken over into the screenshots. */
    private static final List<String> PICTURE_TYPES = List.of(".png", ".jpg", ".jpeg", ".webp");

    /** The most gallery pictures that are taken over. */
    private static final int MAX_PICTURES = 12;

    /** The longest text taken over as description. */
    private static final int MAX_DESCRIPTION = 100_000;

    /** The CurseForge class of modpacks. */
    private static final int CURSEFORGE_MODPACKS = 4471;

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
     * The installed, updated or repaired instance.
     *
     * @param instanceId the id of the instance
     * @param blocked    files the user has to download by hand
     */
    public record Result(String instanceId, List<PackLink.Blocked> blocked) {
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
     * @param slug        a short name for file names
     * @param pictures    the gallery pictures, the featured one first
     * @param featured    the picture the project chose to show, {@code null} if it chose none
     * @param extra       further values of a {@code .nexpack} (contributors, tags, environment, style, ...), {@code null}
     *                    for packs of the platforms
     */
    private record Metadata(String title, String version, String summary, String description, String iconUrl, String url,
                            String owner, String slug, List<String> pictures, String featured, ObjectNode extra) {
    }

    /** The values of a {@code .nexpack} taken over besides summary and description, as {@code instances.update} names them. */
    private static final List<String> EXTRA_FIELDS = List.of("contributors", "additionalTags", "environment", "versionType", "downloadUrl");

    /**
     * A version of a pack, ready to download.
     *
     * @param base     the link without files
     * @param metadata the values of the project
     * @param url      the address of the pack file
     * @param sha1     the SHA-1 of the pack file, {@code null} if unknown
     * @param size     the size of the pack file, negative if unknown
     */
    private record Source(PackLink base, Metadata metadata, String url, String sha1, long size) {
    }

    /**
     * A file the pack downloads.
     *
     * @param path the path in the game directory, with {@code /}
     * @param url  the address
     * @param sha1 the expected SHA-1, {@code null} if unknown
     * @param size the size, negative if unknown
     */
    private record Planned(String path, String url, String sha1, long size) {
    }

    /**
     * What a pack contains.
     *
     * @param minecraft     the Minecraft version
     * @param loader        the mod loader
     * @param loaderVersion the version of the mod loader, {@code null} for the recommended one
     * @param files         the files to download
     * @param blocked       the files the user has to download by hand
     * @param overrides     the folders in the pack that are unpacked into the game directory, ending with {@code /}
     * @param sources       the platform by SHA-1 of the downloaded files
     * @param projects      the project of each downloaded file ({@code modrinth:<id>} or {@code curseforge:<id>}), by path
     */
    private record Plan(String minecraft, ModLoader loader, String loaderVersion, List<Planned> files,
                        List<PackLink.Blocked> blocked, List<String> overrides, Map<String, String> sources,
                        Map<String, String> projects) {
    }

    /**
     * The steps inside a download group.
     */
    private interface Steps {

        /**
         * @param job the download group
         * @return the result
         * @throws IOException if a step fails
         * @throws InterruptedException if the thread is interrupted while it waits
         */
        Result run(DownloadManager.Job job) throws IOException, InterruptedException;
    }

    /** The loader names CurseForge mixes into the game versions of a file, in lower case. */
    private static final Set<String> CURSEFORGE_LOADERS = Set.of("fabric", "forge", "neoforge", "quilt");

    /** Matches Minecraft versions such as {@code 1.20.1} or {@code 26.4}. */
    private static final Pattern MINECRAFT_VERSION = Pattern.compile("^\\d+\\.\\d+(\\.\\d+)?(-[\\w.]+)?$");

    /** Finds the project id in a download address of the Modrinth CDN. */
    private static final Pattern MODRINTH_FILE = Pattern.compile("^https://cdn\\.modrinth\\.com/data/([A-Za-z0-9]+)/");

    /** The instances. */
    private final LocalInstances instances;

    /** The folder packs are downloaded to before they are unpacked. */
    private final Path downloads;

    /** The settings of the instances, {@code null} for the built-in ones. */
    private final InstanceSettings settings;

    /** Updates the mods the user added when an update changes the game version, {@code null} to leave them alone. */
    private final ContentManager content;

    /** Learns which mods of the user an update changed or switched off, {@code null} for nobody. */
    private final Consumer<OwnMods> ownModsListener;

    /**
     * @param instances the instances
     * @param downloads the folder packs are downloaded to, for example {@code <app>/cache/packs}
     */
    public PackInstaller(LocalInstances instances, Path downloads) {
        this(instances, downloads, null, null, null);
    }

    /**
     * @param instances       the instances
     * @param downloads       the folder packs are downloaded to, for example {@code <app>/cache/packs}
     * @param settings        the settings of the instances, {@code null} for the built-in ones
     * @param content         updates the mods the user added when an update changes the game version or the mod
     *                        loader, {@code null} to leave them alone
     * @param ownModsListener learns which mods of the user an update changed or switched off, {@code null} for nobody
     */
    public PackInstaller(LocalInstances instances, Path downloads, InstanceSettings settings, ContentManager content,
                         Consumer<OwnMods> ownModsListener) {
        this.instances = instances;
        this.downloads = downloads;
        this.settings = settings;
        this.content = content;
        this.ownModsListener = ownModsListener;
    }

    /**
     * What an update that changed the game version or the mod loader did with the mods the user added.
     *
     * @param instanceId the instance
     * @param updated    the mods that were changed to a version for the new game version, by file name before
     * @param disabled   the mods without a fitting version, switched off
     * @param unknown    the mods no platform knows, left as they are
     */
    public record OwnMods(String instanceId, List<String> updated, List<String> disabled, List<String> unknown) {
    }

    /**
     * Installs a version of a Modrinth modpack as a new instance.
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
        return install(modrinthSource(projectId, versionId), options, null);
    }

    /**
     * Installs a file of a CurseForge modpack as a new instance.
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
        return install(curseforgeSource(projectId, fileId), options, null);
    }

    /**
     * Installs a version of a modpack of NEX or of an added Zyndex as a new instance.
     *
     * @param source    {@code nex} or the id of an added index
     * @param projectId the project
     * @param versionId the version
     * @param options   what the user chose
     * @return the new instance and the files the user has to download by hand
     * @throws IOException if the index or the pack can't be loaded or the pack can't be installed
     * @throws IllegalStateException if the project is unknown or no modpack or the version is unknown or can't be
     *                               downloaded safely
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public Result installZyndex(String source, String projectId, String versionId, Options options) throws IOException, InterruptedException {
        return install(zyndexSource(source, projectId, versionId), options, null);
    }

    /**
     * Links an instance that another launcher installed from a modpack to that pack, so it gets updates. The pack is
     * loaded to know which files it brought; nothing in the instance is changed.
     *
     * @param instanceId the instance
     * @param source     {@code modrinth} or {@code curseforge}
     * @param projectId  the project
     * @param versionId  the installed version (Modrinth) or file (CurseForge)
     * @return the result, {@code null} if the instance doesn't exist
     * @throws IOException if the pack can't be loaded
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public Result adopt(String instanceId, String source, String projectId, String versionId) throws IOException, InterruptedException {
        LocalInstance instance = instances.get(instanceId);
        if (instance == null) return null;
        Source pack = source(source, projectId, versionId);
        return run(pack, job -> {
            Path file = fetch(pack, job);
            try (ZipFile zip = new ZipFile(file.toFile())) {
                Plan plan = plan(zip);
                Set<String> paths = new LinkedHashSet<>();
                plan.files().forEach(entry -> paths.add(entry.path()));
                plan.blocked().forEach(entry -> paths.add(entry.target()));
                for (String prefix : plan.overrides()) {
                    paths.addAll(entries(zip, prefix));
                }
                return finish(instance, pack.base(), new ArrayList<>(paths), plan, Set.of(), null);
            }
        });
    }

    /**
     * The project and version a pack of another launcher is linked to.
     *
     * @param projectId the project
     * @param versionId the version (Modrinth, NEX) or file (CurseForge)
     */
    public record Resolved(String projectId, String versionId) {
    }

    /**
     * Finds the version of a pack another launcher only named by its number: for NEX the project that lists the
     * Zyndex 1 id in its {@code legacyIds} and its version for the Minecraft version and loader (the one with the same
     * number if there is one, else the newest release), for Modrinth the version with the number for the Minecraft
     * version.
     *
     * @param source        {@code nex} or {@code modrinth}
     * @param project       the Zyndex 1 id (NEX) or the project (Modrinth)
     * @param versionNumber the installed version as people read it, {@code null} if unknown
     * @param minecraft     the Minecraft version of the instance
     * @param loader        the mod loader of the instance
     * @return the project and version, {@code null} if none fits
     * @throws IOException if the index or the platform can't be reached
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public static Resolved resolve(String source, String project, String versionNumber, String minecraft, ModLoader loader)
            throws IOException, InterruptedException {
        List<Candidate> candidates = new ArrayList<>();
        String projectId = project;
        if (ContentPlatforms.NEX.equals(source)) {
            RemoteZyndex index = ContentPlatforms.nex();
            projectId = null;
            for (JsonNode resource : index.index(false).path("resources")) {
                for (JsonNode legacy : resource.path("legacyIds")) {
                    if (project.equals(legacy.asString(""))) projectId = resource.path("id").asString(null);
                }
            }
            if (projectId == null) return null;
            candidates = candidates(new PackLink(source, projectId, null, null, null, null, null, 0, List.of(), List.of(), null, null, null, null));
        } else if (ContentPlatforms.MODRINTH.equals(source)) {
            candidates = candidates(new PackLink(source, project, null, null, null, null, null, 0, List.of(), List.of(), null, null, null, null));
        } else {
            return null;
        }
        Candidate same = null;
        Candidate release = null;
        Candidate any = null;
        for (Candidate candidate : candidates) {
            if (!candidate.runsOn(minecraft) || !candidate.fits(loader) || candidate.gameVersions().isEmpty()) continue;
            if (any == null) any = candidate;
            if (release == null && candidate.rank() == 0) release = candidate;
            if (same == null && versionNumber != null && versionNumber.equals(candidate.number())) same = candidate;
        }
        Candidate chosen = same != null ? same : release != null ? release : any;
        return chosen == null ? null : new Resolved(projectId, chosen.id());
    }

    /**
     * Imports a modpack file as a new instance: a Modrinth {@code .mrpack}, a CurseForge {@code .zip} or a NEX
     * {@code .nexpack}. A {@code .nexpack} of a linked instance is linked again, the others are not linked.
     *
     * @param file    the pack file
     * @param options what the user chose
     * @return the new instance and the files the user has to download by hand
     * @throws IOException if the file is no modpack or the install fails
     */
    public Result importArchive(Path file, Options options) throws IOException {
        Source source;
        try (ZipFile zip = new ZipFile(file.toFile())) {
            source = archiveSource(zip, file);
        }
        return install(source, options, file);
    }

    /**
     * @param zip  the pack file
     * @param file its path, for the name if the pack has none
     * @return the values of the pack
     * @throws IOException if the file is no modpack
     */
    private static Source archiveSource(ZipFile zip, Path file) throws IOException {
        String fallback = file.getFileName().toString().replaceFirst("\\.[^.]+$", "");
        String title;
        String version;
        String summary = "";
        String description = "";
        String owner = null;
        ObjectNode extra = null;
        PackLink base;
        if (zip.getEntry(PackExporter.NEXPACK_INDEX) != null) {
            JsonNode index = readJson(zip, PackExporter.NEXPACK_INDEX);
            title = index.path("name").asString(fallback);
            version = index.path("version").asString("");
            summary = index.path("summary").asString("");
            owner = nullIfBlank(index.path("owner").asString(""));
            if (index.path("metadata") instanceof ObjectNode metadata) {
                extra = metadata;
                description = metadata.path("description").asString("");
            }
            JsonNode link = index.path("link");
            String source = link.path("source").asString("");
            if (ContentPlatforms.MODRINTH.equals(source) || ContentPlatforms.CURSEFORGE.equals(source) || ContentPlatforms.isZyndex(source)) {
                base = new PackLink(source, nullIfBlank(link.path("projectId").asString("")), nullIfBlank(link.path("versionId").asString("")),
                        link.path("versionNumber").asString(version), link.path("title").asString(title), nullIfBlank(link.path("url").asString("")),
                        nullIfBlank(link.path("iconUrl").asString("")), System.currentTimeMillis(), List.of(), List.of(), null, null, null, null);
            } else {
                base = unlinked(null, title, version);
            }
        } else if (zip.getEntry("modrinth.index.json") != null) {
            JsonNode index = readJson(zip, "modrinth.index.json");
            title = index.path("name").asString(fallback);
            version = index.path("versionId").asString("");
            summary = index.path("summary").asString("");
            base = unlinked(ContentPlatforms.MODRINTH, title, version);
        } else if (zip.getEntry("manifest.json") != null) {
            JsonNode manifest = readJson(zip, "manifest.json");
            title = manifest.path("name").asString(fallback);
            version = manifest.path("version").asString("");
            owner = nullIfBlank(manifest.path("author").asString(""));
            base = unlinked(ContentPlatforms.CURSEFORGE, title, version);
        } else {
            throw new IOException("The file is no modpack");
        }
        if (title.isBlank()) title = fallback;
        Metadata metadata = new Metadata(title, version, summary, description, base.iconUrl(), base.url(), owner, "modpack", List.of(), null, extra);
        return new Source(base, metadata, file.toUri().toString(), null, -1);
    }

    /**
     * @param source  the platform the files come from, {@code null} if unknown
     * @param title   the name of the pack
     * @param version the version of the pack
     * @return a link without project, it isn't written
     */
    private static PackLink unlinked(String source, String title, String version) {
        return new PackLink(source, null, null, version, title, null, null, System.currentTimeMillis(), List.of(), List.of(), null, null, null, null);
    }

    /**
     * Installs another version of the pack an instance is linked to. The files of the old version are replaced, files
     * the user added stay, files the user disabled stay disabled.
     *
     * @param instanceId the instance
     * @param versionId  the version (Modrinth) or file (CurseForge)
     * @return the instance and the files the user has to download by hand
     * @throws IOException if the pack can't be loaded or installed
     * @throws IllegalStateException if the instance doesn't exist, isn't linked or is being installed
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public Result update(String instanceId, String versionId) throws IOException, InterruptedException {
        LocalInstance instance = linkedInstance(instanceId);
        PackLink link = PackLink.read(instance.directory());
        Source source = source(link.source(), link.projectId(), versionId);
        return change(instance, link, source, true);
    }

    /**
     * Downloads the files of the installed version of the pack again; files that are fine are kept, overrides are
     * only restored where they are missing.
     *
     * @param instanceId the instance
     * @return the instance and the files the user has to download by hand, {@code null} if the instance isn't linked
     * @throws IOException if the pack can't be loaded or installed
     * @throws IllegalStateException if the instance doesn't exist or is being installed
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public Result repair(String instanceId) throws IOException, InterruptedException {
        LocalInstance instance = instances.get(instanceId);
        if (instance == null) throw new IllegalStateException("Unknown instance");
        PackLink link = PackLink.read(instance.directory());
        if (link == null) return null;
        Source source = source(link.source(), link.projectId(), link.versionId());
        return change(instance, link, source, false);
    }

    /**
     * Looks for newer versions of the pack an instance is linked to and remembers them in the link: the update for the
     * installed Minecraft version and loader, and the upgrade to a newer Minecraft version, which is only offered.
     *
     * @param instanceId the instance
     * @return the link with the found update and upgrade, {@code null} if the instance isn't linked
     * @throws IOException if the platform can't be reached
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public PackLink checkUpdate(String instanceId) throws IOException, InterruptedException {
        LocalInstance instance = instances.get(instanceId);
        if (instance == null) return null;
        PackLink link = PackLink.read(instance.directory());
        if (link == null) return null;
        Choice choice = pick(candidates(link), link.versionId(), instance.minecraftVersion(), instance.loader());
        long now = System.currentTimeMillis();
        PackLink.Update update = choice.update() == null || choice.update().id().equals(link.versionId()) ? null
                : new PackLink.Update(choice.update().id(), choice.update().number(), now);
        PackLink.Update upgrade = choice.upgrade() == null ? null
                : new PackLink.Update(choice.upgrade().id(), choice.upgrade().number(), now, choice.upgradeMinecraft());
        PackLink checked = link.withUpdate(update, upgrade);
        checked.write(instance.directory());
        return checked;
    }

    /**
     * @param link a pack link
     * @return the versions of the pack, newest first
     * @throws IOException if the platform can't be reached
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private static List<Candidate> candidates(PackLink link) throws IOException, InterruptedException {
        List<Candidate> candidates = new ArrayList<>();
        if (ContentPlatforms.MODRINTH.equals(link.source())) {
            for (JsonNode version : ContentPlatforms.modrinth().versions(link.projectId(), List.of(), List.of())) {
                int rank = switch (version.path("version_type").asString("release")) {
                    case "beta" -> 1;
                    case "alpha" -> 2;
                    default -> 0;
                };
                candidates.add(new Candidate(version.path("id").asString(), version.path("version_number").asString(""), rank,
                        strings(version.path("game_versions")), lower(strings(version.path("loaders")))));
            }
        } else if (ContentPlatforms.isZyndex(link.source())) {
            RemoteZyndex index = ContentPlatforms.zyndex(link.source());
            ObjectNode project = index == null ? null : index.project(link.projectId());
            if (project == null) return candidates;
            for (RemoteZyndex.Version version : RemoteZyndex.versions(project)) {
                int rank = switch (version.channel()) {
                    case "beta" -> 1;
                    case "alpha" -> 2;
                    default -> 0;
                };
                candidates.add(new Candidate(version.json().path("id").asString(""), version.json().path("version").asString(""), rank,
                        strings(version.json().path("gameVersions")), lower(strings(version.json().path("modLoaders")))));
            }
        } else {
            for (JsonNode file : ContentPlatforms.curseforge().files(Long.parseLong(link.projectId()), 0).path("files")) {
                int rank = Math.max(0, Math.min(2, file.path("releaseType").asInt(1) - 1));
                List<String> minecraft = new ArrayList<>();
                List<String> loaders = new ArrayList<>();
                for (String value : strings(file.path("gameVersions"))) {
                    String name = value.toLowerCase(Locale.ROOT);
                    if (CURSEFORGE_LOADERS.contains(name)) loaders.add(name);
                    else if (MINECRAFT_VERSION.matcher(value).matches()) minecraft.add(value);
                }
                candidates.add(new Candidate(String.valueOf(file.path("id").asLong()), file.path("displayName").asString(""), rank, minecraft, loaders));
            }
        }
        return candidates;
    }

    /**
     * @param array a JSON array of texts
     * @return the texts
     */
    private static List<String> strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        for (JsonNode value : array) {
            if (value.isString()) values.add(value.asString());
        }
        return values;
    }

    /**
     * @param values texts
     * @return the texts in lower case
     */
    private static List<String> lower(List<String> values) {
        return values.stream().map(value -> value.toLowerCase(Locale.ROOT)).toList();
    }

    /**
     * A version of a pack.
     *
     * @param id           the version (Modrinth, NEX) or file (CurseForge)
     * @param number       the version as people read it
     * @param rank         0 for a release, 1 for a beta, 2 for an alpha
     * @param gameVersions the Minecraft versions, empty if unknown
     * @param loaders      the mod loaders in lower case, empty if unknown
     */
    record Candidate(String id, String number, int rank, List<String> gameVersions, List<String> loaders) {

        /**
         * @param loader a mod loader
         * @return {@code true} if the version is for it or names no loader
         */
        boolean fits(ModLoader loader) {
            return loaders.isEmpty() || loader == null || loaders.contains(loader.name().toLowerCase(Locale.ROOT));
        }

        /**
         * @param minecraft a Minecraft version
         * @return {@code true} if the version is for it or names no Minecraft version
         */
        boolean runsOn(String minecraft) {
            return gameVersions.isEmpty() || minecraft == null || gameVersions.contains(minecraft);
        }

        /**
         * @return the newest Minecraft version it names, {@code null} if it names none
         */
        String newestMinecraft() {
            String newest = null;
            for (String version : gameVersions) {
                if (newest == null || LoaderVersions.compare(version, newest) > 0) newest = version;
            }
            return newest;
        }
    }

    /**
     * What a check found.
     *
     * @param update           the version for the installed Minecraft version and loader, the installed one if none is
     *                         newer, {@code null} if there is none
     * @param upgrade          the newest version for a newer Minecraft version, {@code null} if there is none
     * @param upgradeMinecraft the Minecraft version of the upgrade, {@code null} without one
     */
    record Choice(Candidate update, Candidate upgrade, String upgradeMinecraft) {
    }

    /**
     * Chooses the update and the upgrade in the channel of the installed version: an instance on a release only gets
     * releases, one on a beta gets betas and releases, one on an alpha gets everything. The update stays on the
     * installed Minecraft version and loader and is never older than the installed version; the upgrade is the newest
     * version for the newest Minecraft version above the installed one.
     *
     * @param candidates the versions, newest first
     * @param installed  the installed version, {@code null} if unknown
     * @param minecraft  the Minecraft version of the instance, {@code null} to accept every one
     * @param loader     the mod loader of the instance, {@code null} to accept every one
     * @return the update and the upgrade
     */
    static Choice pick(List<Candidate> candidates, String installed, String minecraft, ModLoader loader) {
        Candidate current = null;
        for (Candidate candidate : candidates) {
            if (candidate.id().equals(installed)) current = candidate;
        }
        int allowed = current == null ? 0 : current.rank();
        Candidate update = null;
        Candidate fallback = null;
        for (Candidate candidate : candidates) {
            if (candidate == current) {
                update = current;
                break;
            }
            if (!candidate.fits(loader) || !candidate.runsOn(minecraft)) continue;
            if (fallback == null) fallback = candidate;
            if (candidate.rank() <= allowed) {
                update = candidate;
                break;
            }
        }
        if (update == null && current == null) update = fallback;
        Candidate upgrade = null;
        String upgradeMinecraft = null;
        if (minecraft != null) {
            for (Candidate candidate : candidates) {
                if (candidate.rank() > allowed || !candidate.fits(loader) || candidate.runsOn(minecraft)) continue;
                String version = candidate.newestMinecraft();
                if (version == null || LoaderVersions.compare(version, minecraft) <= 0) continue;
                if (upgradeMinecraft == null || LoaderVersions.compare(version, upgradeMinecraft) > 0) {
                    upgrade = candidate;
                    upgradeMinecraft = version;
                }
            }
        }
        return new Choice(update, upgrade, upgradeMinecraft);
    }

    /**
     * @param instanceId an instance
     * @return the instance
     * @throws IllegalStateException if it doesn't exist or isn't linked to a pack
     */
    private LocalInstance linkedInstance(String instanceId) {
        LocalInstance instance = instances.get(instanceId);
        if (instance == null) throw new IllegalStateException("Unknown instance");
        if (PackLink.read(instance.directory()) == null) throw new IllegalStateException("The instance isn't linked to a pack");
        return instance;
    }

    /**
     * @param source    {@code modrinth}, {@code curseforge} or {@code nex}
     * @param projectId the project
     * @param versionId the version (Modrinth, NEX) or file (CurseForge)
     * @return the version, ready to download
     * @throws IOException if the platform can't be reached
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private static Source source(String source, String projectId, String versionId) throws IOException, InterruptedException {
        if (ContentPlatforms.MODRINTH.equals(source)) return modrinthSource(projectId, versionId);
        if (ContentPlatforms.isZyndex(source)) return zyndexSource(source, projectId, versionId);
        try {
            return curseforgeSource(Long.parseLong(projectId), Long.parseLong(versionId));
        } catch (NumberFormatException e) {
            throw new IllegalStateException("Invalid CurseForge id");
        }
    }

    /**
     * @param projectId the project
     * @param versionId the version
     * @return the version, ready to download
     * @throws IOException if Modrinth can't be reached
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private static Source modrinthSource(String projectId, String versionId) throws IOException, InterruptedException {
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
        PackLink base = new PackLink(ContentPlatforms.MODRINTH, project.path("id").asString(), version.path("id").asString(),
                versionNumber, title, "https://modrinth.com/modpack/" + project.path("slug").asString(""),
                nullIfBlank(project.path("icon_url").asString("")), System.currentTimeMillis(), List.of(), List.of(), null, null, null, null);
        List<String> pictures = new ArrayList<>();
        String featured = null;
        for (JsonNode picture : project.path("gallery")) {
            String url = nullIfBlank(picture.path("raw_url").asString(picture.path("url").asString("")));
            if (url == null) continue;
            if (picture.path("featured").asBoolean(false) && featured == null) {
                featured = url;
                pictures.addFirst(url);
            } else {
                pictures.add(url);
            }
        }
        Metadata metadata = new Metadata(title, versionNumber, project.path("description").asString(""),
                project.path("body").asString(""), base.iconUrl(), base.url(), null, project.path("slug").asString("modpack"), pictures, featured, null);
        return new Source(base, metadata, file.path("url").asString(""), nullIfBlank(file.path("hashes").path("sha1").asString("")),
                file.path("size").asLong(-1));
    }

    /**
     * @param source    {@code nex} or the id of an added index
     * @param projectId the id or slug of a project of the index
     * @param versionId the version
     * @return the version, ready to download
     * @throws IOException if the index can't be loaded
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private static Source zyndexSource(String source, String projectId, String versionId) throws IOException, InterruptedException {
        RemoteZyndex index = ContentPlatforms.zyndex(source);
        if (index == null) throw new IllegalStateException("Unknown search source");
        ObjectNode project = index.project(projectId);
        if (project == null) throw new IllegalStateException("Unknown project");
        if (!"MOD_PACK".equals(project.path("type").asString(""))) throw new IllegalStateException("The project is no modpack");
        RemoteZyndex.Version version = RemoteZyndex.version(project, versionId);
        if (version == null) throw new IllegalStateException("Unknown version");
        JsonNode file = version.json();
        String url = file.path("downloadUrl").asString("");
        if (!url.startsWith("https://")) throw new IllegalStateException("The version has no secure download address");
        String sha1 = "SHA-1".equalsIgnoreCase(file.path("fileHashAlgorithm").asString("SHA-1")) ? nullIfBlank(file.path("fileHash").asString("")) : null;
        String title = project.path("title").asString("Modpack");
        String versionNumber = file.path("version").asString("");
        ObjectNode extra = Json.object();
        for (String field : List.of("contributors", "additionalTags", "environment")) {
            JsonNode value = project.get(field);
            if (value != null && !value.isNull()) extra.set(field, value);
        }
        ObjectNode style = extra.putObject("style");
        project.path("style").properties().forEach(entry -> {
            if (entry.getValue().isString() && entry.getValue().asString().startsWith("https://")) style.put(entry.getKey(), entry.getValue().asString());
        });
        String iconUrl = nullIfBlank(style.path("iconUrl").asString(""));
        PackLink base = new PackLink(source, project.path("id").asString(), file.path("id").asString(), versionNumber, title,
                null, iconUrl, System.currentTimeMillis(), List.of(), List.of(), null, null, null, null);
        Metadata metadata = new Metadata(title, versionNumber, project.path("summary").asString(""), project.path("description").asString(""),
                iconUrl, null, nullIfBlank(project.path("owner").asString("")), project.path("slug").asString("modpack"), List.of(), null, extra);
        return new Source(base, metadata, url, sha1, file.path("fileSize").asLong(-1));
    }

    /**
     * @param projectId the project
     * @param fileId    the file
     * @return the file, ready to download
     * @throws IOException if CurseForge can't be reached
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private static Source curseforgeSource(long projectId, long fileId) throws IOException, InterruptedException {
        CurseforgeApi api = ContentPlatforms.curseforge();
        ObjectNode project = api.project(projectId);
        if (project.path("classId").asInt() != CURSEFORGE_MODPACKS) throw new IllegalStateException("The project is no modpack");
        JsonNode file = api.file(projectId, fileId);
        if (file.path("modId").asLong() != projectId) throw new IllegalStateException("The file belongs to another project");
        String url = file.path("downloadUrl").asString("");
        if (url.isBlank()) throw new IllegalStateException("CurseForge doesn't allow apps to download this modpack");
        String title = project.path("name").asString("Modpack");
        String versionNumber = file.path("displayName").asString("");
        List<String> authors = new ArrayList<>();
        project.path("authors").forEach(author -> authors.add(author.path("name").asString("")));
        PackLink base = new PackLink(ContentPlatforms.CURSEFORGE, String.valueOf(projectId), String.valueOf(fileId), versionNumber,
                title, nullIfBlank(project.path("links").path("websiteUrl").asString("")),
                nullIfBlank(project.path("logo").path("url").asString("")), System.currentTimeMillis(), List.of(), List.of(), null, null, null, null);
        List<String> pictures = new ArrayList<>();
        for (JsonNode picture : project.path("screenshots")) {
            String address = nullIfBlank(picture.path("url").asString(""));
            if (address != null) pictures.add(address);
        }
        String owner = authors.isEmpty() || authors.getFirst().isBlank() ? null : authors.getFirst();
        Metadata metadata = new Metadata(title, versionNumber, project.path("summary").asString(""),
                project.path("description").asString(""), base.iconUrl(), base.url(), owner, project.path("slug").asString("modpack"), pictures, null, null);
        return new Source(base, metadata, url, sha1(file), file.path("fileLength").asLong(-1));
    }

    /**
     * Installs a pack as a new instance and removes the instance again if the install is cancelled or fails.
     *
     * @param source  the version
     * @param options what the user chose
     * @param local   the pack file on this computer, {@code null} to download it
     * @return the result
     * @throws IOException if the install fails or is cancelled
     */
    private Result install(Source source, Options options, Path local) throws IOException {
        AtomicReference<LocalInstance> created = new AtomicReference<>();
        try {
            return run(source, job -> {
                Path pack = local != null ? local : fetch(source, job);
                try (ZipFile zip = new ZipFile(pack.toFile())) {
                    Plan plan = plan(zip);
                    LocalInstance instance = instance(created, source.metadata(), options, plan);
                    List<String> paths = apply(zip, plan, instance.directory(), null, true, Set.of(), job);
                    stylePictures(instance, source.metadata(), pictures(instance.directory(), source.metadata()));
                    return finish(instance, source.base(), paths, plan, Set.of(), null);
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
        } finally {
            LocalInstance instance = created.get();
            if (instance != null) instances.installing(instance.id(), false);
        }
    }

    /**
     * Updates or repairs an instance that is linked to a pack.
     *
     * @param instance the instance
     * @param previous the link of the installed version
     * @param source   the version to install
     * @param update   {@code true} for an update (overrides are written, the game version follows the pack),
     *                 {@code false} for a repair (overrides are only restored where they are missing)
     * @return the result
     * @throws IOException if the update fails or is cancelled
     */
    private Result change(LocalInstance instance, PackLink previous, Source source, boolean update) throws IOException {
        if (instances.isInstalling(instance.id())) throw new IllegalStateException("The instance is being installed");
        instances.updating(instance.id(), true);
        try {
            Result result = run(source, job -> {
                Path pack = fetch(source, job);
                try (ZipFile zip = new ZipFile(pack.toFile())) {
                    Plan plan = plan(zip);
                    Set<String> removed = removedFiles(instance, previous, update);
                    Backup backup = update && setting(instance, "backupBeforeUpdate", true) ? Backup.create(instance.directory(), roots(zip, plan, previous)) : null;
                    try {
                        List<String> paths = apply(zip, plan, instance.directory(), previous, update, removed, job);
                        if (update) adoptVersion(instance, plan, source);
                        instances.setInstalledVersion(instance.id(), null);
                        Result done = finish(instance, source.base(), paths, plan, removed, previous);
                        if (backup != null) backup.delete();
                        return done;
                    } catch (IOException | RuntimeException e) {
                        if (backup != null) backup.restore();
                        throw e;
                    }
                }
            });
            if (update) {
                LocalInstance updated = instances.get(instance.id());
                if (updated != null && (!updated.minecraftVersion().equals(instance.minecraftVersion()) || updated.loader() != instance.loader())) {
                    updateOwnMods(updated);
                }
            }
            return result;
        } finally {
            instances.updating(instance.id(), false);
        }
    }

    /**
     * Takes over the game version, the mod loader and the version number of the pack.
     *
     * @param instance the instance
     * @param plan     what the pack contains
     * @param source   the version of the pack
     * @throws IOException if the instance can't be saved
     */
    private void adoptVersion(LocalInstance instance, Plan plan, Source source) throws IOException {
        ObjectNode changes = Json.object();
        changes.put("minecraftVersion", plan.minecraft());
        changes.put("loader", plan.loader().name());
        if (plan.loaderVersion() != null) changes.put("loaderVersion", plan.loaderVersion());
        if (!source.metadata().version().isBlank()) {
            changes.put("version", truncate(source.metadata().version(), LocalInstances.MAX_LENGTH));
        }
        try {
            instances.update(instance.id(), changes);
        } catch (IllegalArgumentException e) {
            LOGGER.warn("Some values of the pack weren't taken over: " + e.getMessage());
        }
    }

    /**
     * Works out which pack files the user deleted, so an update doesn't bring them back: the ones remembered from
     * earlier updates and, for an update, those of the installed version that are gone now. Nothing is left out if the
     * instance setting {@code restoreRemovedPackFiles} is on.
     *
     * @param instance the instance
     * @param previous the link of the installed version
     * @param update   {@code true} for an update, {@code false} for a repair
     * @return the projects (or paths) of the deleted pack files
     */
    private Set<String> removedFiles(LocalInstance instance, PackLink previous, boolean update) {
        Set<String> removed = new LinkedHashSet<>();
        if (previous == null || setting(instance, "restoreRemovedPackFiles", false)) return removed;
        removed.addAll(previous.removedFiles());
        if (!update) return removed;
        for (String file : previous.files()) {
            Path path = instance.directory().resolve(file);
            if (!Files.exists(path) && !Files.exists(path.resolveSibling(path.getFileName() + ".disabled"))) {
                removed.add(previous.projectOf(file));
            }
        }
        return removed;
    }

    /**
     * @param instance the instance
     * @param field    a boolean instance setting
     * @param fallback the value without settings
     * @return the value the instance uses
     */
    private boolean setting(LocalInstance instance, String field, boolean fallback) {
        if (settings == null) return fallback;
        return settings.effective(instance.settings()).path(field).asBoolean(fallback);
    }

    /**
     * @param zip      the pack
     * @param plan     what the pack contains
     * @param previous the link of the installed version
     * @return the top level files and folders of the game directory an update may change
     * @throws IOException if the pack is broken
     */
    private static Set<String> roots(ZipFile zip, Plan plan, PackLink previous) throws IOException {
        Set<String> roots = new LinkedHashSet<>();
        roots.add("mods");
        plan.files().forEach(file -> roots.add(root(file.path())));
        plan.blocked().forEach(file -> roots.add(root(file.target())));
        for (String prefix : plan.overrides()) {
            entries(zip, prefix).forEach(path -> roots.add(root(path)));
        }
        if (previous != null) previous.files().forEach(path -> roots.add(root(path)));
        return roots;
    }

    /**
     * @param path a path in the game directory with {@code /}
     * @return its first part
     */
    private static String root(String path) {
        int slash = path.indexOf('/');
        return slash < 0 ? path : path.substring(0, slash);
    }

    /**
     * A copy of the files an update may change, in {@code .nex/backup}, put back if the update fails.
     *
     * @param directory the game directory
     * @param folder    the folder of the copy
     * @param roots     the top level files and folders that were copied
     * @param missing   the top level files and folders that didn't exist before the update
     */
    record Backup(Path directory, Path folder, List<String> roots, List<String> missing) {

        /**
         * Copies the files and folders.
         *
         * @param directory the game directory
         * @param roots     the top level files and folders an update may change
         * @return the backup
         * @throws IOException if the copy fails
         */
        static Backup create(Path directory, Set<String> roots) throws IOException {
            Path folder = LocalInstances.dataFolder(directory).resolve("backup");
            ContentManager.deleteTree(folder);
            Files.createDirectories(folder);
            List<String> copied = new ArrayList<>();
            List<String> missing = new ArrayList<>();
            for (String root : roots) {
                Path source = directory.resolve(safePath(root));
                if (!Files.exists(source)) {
                    missing.add(root);
                } else {
                    ContentManager.copyTree(source, folder.resolve(root));
                    copied.add(root);
                }
            }
            LOGGER.info("Backed up " + copied.size() + " folders of " + directory.getFileName() + " before the update");
            return new Backup(directory, folder, copied, missing);
        }

        /**
         * Puts the copied files back and removes what the update created, then deletes the copy.
         */
        void restore() {
            try {
                for (String root : missing) ContentManager.deleteTree(directory.resolve(root));
                for (String root : roots) {
                    Path target = directory.resolve(root);
                    ContentManager.deleteTree(target);
                    ContentManager.copyTree(folder.resolve(root), target);
                }
                LOGGER.info("Restored " + directory.getFileName() + " after the failed update");
                delete();
            } catch (IOException e) {
                LOGGER.error("The backup of " + directory.getFileName() + " couldn't be restored, it is kept in " + folder + ": " + e.getMessage());
            }
        }

        /**
         * Deletes the copy.
         */
        void delete() {
            try {
                ContentManager.deleteTree(folder);
            } catch (IOException e) {
                LOGGER.warn("The backup " + folder + " couldn't be deleted: " + e.getMessage());
            }
        }
    }

    /**
     * Brings the mods the user added to the game version and mod loader of the instance after an update changed them:
     * recognised mods get the newest fitting version (a release if there is one), mods without a fitting version are
     * switched off, mods no platform knows stay as they are. Failures are only logged.
     *
     * @param instance the instance with the new game version
     */
    private void updateOwnMods(LocalInstance instance) {
        if (content == null) return;
        PackLink link = PackLink.read(instance.directory());
        Set<String> packFiles = link == null ? Set.of() : Set.copyOf(link.files());
        List<String> updated = new ArrayList<>();
        List<String> disabled = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        try {
            content.identify(instance, ContentKind.MODS, false);
            for (ContentManager.ContentFile file : content.list(instance, ContentKind.MODS)) {
                String name = file.file().endsWith(ContentKind.DISABLED_SUFFIX)
                        ? file.file().substring(0, file.file().length() - ContentKind.DISABLED_SUFFIX.length()) : file.file();
                if (file.folder() || !file.enabled() || packFiles.contains("mods/" + name)) continue;
                if (file.match() == null) {
                    unknown.add(name);
                    continue;
                }
                try {
                    List<ContentManager.ContentVersion> versions = content.versions(instance, ContentKind.MODS, file.file(), null, null, false);
                    if (versions.stream().anyMatch(version -> version.id().equals(file.match().versionId()))) continue;
                    ContentManager.ContentVersion newest = versions.stream().filter(ContentManager.ContentVersion::available)
                            .filter(version -> "release".equals(version.type())).findFirst()
                            .orElse(versions.stream().filter(ContentManager.ContentVersion::available).findFirst().orElse(null));
                    if (newest == null) {
                        content.setEnabled(instance, ContentKind.MODS, file.file(), false);
                        disabled.add(name);
                    } else {
                        content.setVersion(instance, ContentKind.MODS, file.file(), null, null, newest.id());
                        updated.add(name);
                    }
                } catch (IOException | RuntimeException e) {
                    LOGGER.warn("The mod " + name + " couldn't be brought to the new game version: " + e.getMessage());
                    unknown.add(name);
                }
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("The own mods of " + instance.id() + " couldn't be checked: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        LOGGER.info("Own mods after the update of " + instance.id() + ": " + updated.size() + " updated, " + disabled.size()
                + " switched off, " + unknown.size() + " unknown");
        if (ownModsListener != null && (!updated.isEmpty() || !disabled.isEmpty() || !unknown.isEmpty())) {
            ownModsListener.accept(new OwnMods(instance.id(), List.copyOf(updated), List.copyOf(disabled), List.copyOf(unknown)));
        }
    }

    /**
     * Runs steps in a download group.
     *
     * @param source the version, for the label
     * @param steps  the steps
     * @return the result
     * @throws IOException if a step fails or the group is cancelled
     */
    private static Result run(Source source, Steps steps) throws IOException {
        String label = (source.metadata().title() + " " + source.metadata().version()).strip();
        DownloadManager.Job job = DownloadManager.INSTANCE.enqueue(DOWNLOAD_KIND, label);
        return job.execute(() -> {
            try {
                return steps.run(job);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("Interrupted");
            }
        });
    }

    /**
     * Downloads a pack file, or uses the copy of an earlier try.
     *
     * @param source the version
     * @param job    the download group
     * @return the pack file
     * @throws IOException if the download fails or the file doesn't match its checksum
     */
    private Path fetch(Source source, DownloadManager.Job job) throws IOException {
        Files.createDirectories(downloads);
        String sha1 = source.sha1();
        String name = sha1 == null ? Integer.toHexString(source.url().hashCode()) : sha1;
        Path target = downloads.resolve(name + ".pack");
        if (sha1 != null && Files.isRegularFile(target) && sha1.equalsIgnoreCase(ContentCache.sha1(target))) {
            return target;
        }
        ResumableDownload.download(source.url(), target, null, source.size(), job);
        if (sha1 != null && !sha1.equalsIgnoreCase(ContentCache.sha1(target))) {
            Files.deleteIfExists(target);
            throw new IOException("The pack doesn't match its checksum");
        }
        return target;
    }

    /**
     * @param zip the pack, a {@code .nexpack}, a {@code .mrpack} or a CurseForge zip
     * @return what the pack contains
     * @throws IOException if the pack is broken or the platform can't be reached
     */
    private static Plan plan(ZipFile zip) throws IOException {
        try {
            if (zip.getEntry(PackExporter.NEXPACK_INDEX) != null) return planNexpack(zip);
            if (zip.getEntry("modrinth.index.json") != null) return planMrpack(zip);
            return planCurseforge(zip);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Interrupted");
        }
    }

    /**
     * @param zip the {@code .mrpack}
     * @return what the pack contains
     * @throws IOException if the pack is broken
     */
    private static Plan planMrpack(ZipFile zip) throws IOException {
        JsonNode index = readJson(zip, "modrinth.index.json");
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
        List<Planned> files = new ArrayList<>();
        Map<String, String> sources = new HashMap<>();
        Map<String, String> projects = new HashMap<>();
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
            String sha1 = nullIfBlank(file.path("hashes").path("sha1").asString(""));
            files.add(new Planned(path, url, sha1, file.path("fileSize").asLong(-1)));
            if (sha1 != null) sources.put(sha1, ContentPlatforms.MODRINTH);
            String project = modrinthProject(url);
            if (project != null) projects.put(path, project);
        }
        return new Plan(minecraft, loader, loaderVersion, files, List.of(), List.of("overrides/", "client-overrides/"), sources, projects);
    }

    /**
     * Reads a {@code .nexpack}. Its CurseForge files are resolved like those of a CurseForge pack.
     *
     * @param zip the {@code .nexpack}
     * @return what the pack contains
     * @throws IOException if the pack is broken or CurseForge can't be reached
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private static Plan planNexpack(ZipFile zip) throws IOException, InterruptedException {
        JsonNode index = readJson(zip, PackExporter.NEXPACK_INDEX);
        if (index.path("format").asInt(0) > PackExporter.NEXPACK_FORMAT) throw new IOException("The pack needs a newer NEX App");
        String minecraft = index.path("minecraft").asString("");
        if (minecraft.isBlank()) throw new IOException("The pack names no Minecraft version");
        ModLoader loader;
        try {
            loader = ModLoader.valueOf(index.path("loader").asString("VANILLA").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IOException("The pack names an unknown mod loader");
        }
        String loaderVersion = nullIfBlank(index.path("loaderVersion").asString(""));
        List<Planned> files = new ArrayList<>();
        List<PackLink.Blocked> blocked = new ArrayList<>();
        Map<String, String> sources = new HashMap<>();
        Map<String, String> projects = new HashMap<>();
        Map<Long, String> curseforgePaths = new HashMap<>();
        for (JsonNode file : index.path("files")) {
            String path = safePath(file.path("path").asString(""));
            String sha1 = nullIfBlank(file.path("sha1").asString(""));
            String source = file.path("source").asString("");
            if (ContentPlatforms.MODRINTH.equals(source)) {
                String url = file.path("url").asString("");
                if (!allowedHost(url)) throw new IOException("The pack downloads " + path + " from a host that isn't allowed");
                files.add(new Planned(path, url, sha1, file.path("size").asLong(-1)));
                if (sha1 != null) sources.put(sha1, ContentPlatforms.MODRINTH);
                String project = modrinthProject(url);
                if (project != null) projects.put(path, project);
            } else if (ContentPlatforms.CURSEFORGE.equals(source)) {
                curseforgePaths.put(file.path("versionId").asLong(), path);
            }
        }
        if (!curseforgePaths.isEmpty()) {
            CurseforgeApi api = ContentPlatforms.curseforge();
            for (JsonNode file : api.filesById(curseforgePaths.keySet())) {
                String path = curseforgePaths.get(file.path("id").asLong());
                if (path == null) continue;
                if (file.hasNonNull("modId")) projects.put(path, ContentPlatforms.CURSEFORGE + ":" + file.path("modId").asLong());
                String sha1 = sha1(file);
                if (sha1 != null) sources.put(sha1, ContentPlatforms.CURSEFORGE);
                String url = file.path("downloadUrl").asString("");
                if (url.isBlank()) {
                    String name = path.substring(path.lastIndexOf('/') + 1);
                    blocked.add(new PackLink.Blocked(name, name, null, path, sha1));
                } else {
                    files.add(new Planned(path, url, sha1, file.path("fileLength").asLong(-1)));
                }
            }
        }
        return new Plan(minecraft, loader, loaderVersion, files, fromModrinth(blocked, files, projects), List.of("overrides/"), sources, projects);
    }

    /**
     * Reads a CurseForge pack. Files CurseForge doesn't let apps download are taken from Modrinth if it has exactly
     * the same file; the rest has to be downloaded by hand.
     *
     * @param zip the zip with {@code manifest.json}
     * @return what the pack contains
     * @throws IOException if the pack is broken or CurseForge can't be reached
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private static Plan planCurseforge(ZipFile zip) throws IOException, InterruptedException {
        JsonNode manifest = readJson(zip, "manifest.json");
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
        api.filesById(fileIds).forEach(resolved::add);
        Set<Long> modIds = new LinkedHashSet<>();
        resolved.forEach(file -> modIds.add(file.path("modId").asLong()));
        Map<Long, JsonNode> mods = new HashMap<>();
        api.mods(modIds).forEach(mod -> mods.put(mod.path("id").asLong(), mod));

        List<Planned> files = new ArrayList<>();
        List<PackLink.Blocked> blocked = new ArrayList<>();
        Map<String, String> sources = new HashMap<>();
        Map<String, String> projects = new HashMap<>();
        for (JsonNode file : resolved) {
            JsonNode mod = mods.get(file.path("modId").asLong());
            String folder = folderOf(mod == null ? 6 : mod.path("classId").asInt(6));
            String fileName = file.path("fileName").asString("");
            if (fileName.isBlank() || fileName.contains("/") || fileName.contains("\\") || fileName.contains(":")
                    || fileName.equals(".") || fileName.equals("..")) continue;
            String path = folder + "/" + fileName;
            projects.put(path, ContentPlatforms.CURSEFORGE + ":" + file.path("modId").asLong());
            String sha1 = sha1(file);
            if (sha1 != null) sources.put(sha1, ContentPlatforms.CURSEFORGE);
            String url = file.path("downloadUrl").asString("");
            if (url.isBlank()) {
                String page = mod == null ? null : nullIfBlank(mod.path("links").path("websiteUrl").asString(""));
                blocked.add(new PackLink.Blocked(fileName, mod == null ? fileName : mod.path("name").asString(fileName),
                        page == null ? null : page + "/files/" + file.path("id").asLong(), path, sha1));
                continue;
            }
            files.add(new Planned(path, url, sha1, file.path("fileLength").asLong(-1)));
        }
        List<PackLink.Blocked> remaining = fromModrinth(blocked, files, projects);
        String overrides = manifest.path("overrides").asString("overrides");
        return new Plan(minecraft, loader, loaderVersion, files, remaining, List.of(overrides.endsWith("/") ? overrides : overrides + "/"), sources, projects);
    }

    /**
     * Looks up files CurseForge doesn't let apps download on Modrinth by their SHA-1 and downloads the identical file
     * from there.
     *
     * @param blocked  the files CurseForge doesn't let apps download
     * @param files    receives the files Modrinth has
     * @param projects receives the Modrinth project of those files unless their project is known
     * @return the files that still have to be downloaded by hand
     */
    private static List<PackLink.Blocked> fromModrinth(List<PackLink.Blocked> blocked, List<Planned> files, Map<String, String> projects) {
        List<String> hashes = new ArrayList<>();
        for (PackLink.Blocked file : blocked) {
            if (file.sha1() != null) hashes.add(file.sha1().toLowerCase(Locale.ROOT));
        }
        if (hashes.isEmpty()) return blocked;
        JsonNode versions;
        try {
            versions = ContentPlatforms.modrinth().versionsByHashes(hashes);
        } catch (IOException e) {
            LOGGER.warn("Modrinth couldn't be asked for the blocked files: " + e.getMessage());
            return blocked;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return blocked;
        }
        List<PackLink.Blocked> remaining = new ArrayList<>();
        for (PackLink.Blocked file : blocked) {
            String sha1 = file.sha1() == null ? null : file.sha1().toLowerCase(Locale.ROOT);
            Planned found = null;
            if (sha1 != null) {
                for (JsonNode candidate : versions.path(sha1).path("files")) {
                    String url = candidate.path("url").asString("");
                    if (sha1.equalsIgnoreCase(candidate.path("hashes").path("sha1").asString("")) && allowedHost(url)) {
                        found = new Planned(file.target(), url, sha1, candidate.path("size").asLong(-1));
                        break;
                    }
                }
            }
            if (found == null) {
                remaining.add(file);
            } else {
                files.add(found);
                String project = modrinthProject(found.url());
                if (project != null) projects.putIfAbsent(found.path(), project);
            }
        }
        if (remaining.size() < blocked.size()) {
            LOGGER.info((blocked.size() - remaining.size()) + " files CurseForge doesn't share were taken from Modrinth");
        }
        return remaining;
    }

    /**
     * @param zip  the pack
     * @param name the name of a JSON file in it
     * @return the parsed file
     * @throws IOException if it is missing, broken or larger than {@link #MAX_MANIFEST_SIZE}
     */
    private static JsonNode readJson(ZipFile zip, String name) throws IOException {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null) throw new IOException("The pack has no " + name);
        if (entry.getSize() > MAX_MANIFEST_SIZE) throw new IOException("The " + name + " of the pack is too large");
        try (InputStream input = zip.getInputStream(entry)) {
            byte[] bytes = input.readNBytes(MAX_MANIFEST_SIZE + 1);
            if (bytes.length > MAX_MANIFEST_SIZE) throw new IOException("The " + name + " of the pack is too large");
            return Json.mapper().readTree(bytes);
        }
    }

    /**
     * Puts the files of a pack into a game directory. Files of the previous version that the new one doesn't have are
     * removed; files the user disabled stay disabled.
     *
     * @param zip       the pack
     * @param plan      what the pack contains
     * @param directory the game directory
     * @param previous  the link of the installed version, {@code null} for a new instance
     * @param overwrite {@code true} to write all overrides, {@code false} to only restore missing ones
     * @param removed   the projects (or paths) of pack files the user deleted, they aren't downloaded
     * @param job       the download group, for the progress
     * @return the paths of the files the pack brought
     * @throws IOException if a file fails
     */
    private static List<String> apply(ZipFile zip, Plan plan, Path directory, PackLink previous, boolean overwrite,
                                      Set<String> removed, DownloadManager.Job job) throws IOException {
        List<Planned> wanted = plan.files().stream()
                .filter(file -> !removed.contains(file.path()) && !removed.contains(plan.projects().getOrDefault(file.path(), file.path())))
                .toList();
        Set<String> paths = new LinkedHashSet<>();
        wanted.forEach(file -> paths.add(file.path()));
        plan.blocked().forEach(file -> paths.add(file.target()));
        Set<String> overridden = new LinkedHashSet<>();
        for (String prefix : plan.overrides()) {
            overridden.addAll(entries(zip, prefix));
        }
        if (previous != null) {
            for (String old : previous.files()) {
                if (paths.contains(old) || overridden.contains(old)) continue;
                Path file = directory.resolve(safePath(old));
                Files.deleteIfExists(file);
                Files.deleteIfExists(file.resolveSibling(file.getFileName() + ".disabled"));
            }
        }
        List<Downloader.Download> downloads = new ArrayList<>();
        for (Planned file : wanted) {
            Path target = directory.resolve(file.path());
            Path disabled = target.resolveSibling(target.getFileName() + ".disabled");
            if (!Files.exists(target) && Files.exists(disabled)) target = disabled;
            downloads.add(new Downloader.Download(file.url(), target, file.sha1(), file.size()));
        }
        Downloader.downloadAll(downloads, new InstallListener() {

            @Override
            public void onProgress(long done, long total) {
                job.progress(done, total);
            }
        }, false);
        for (String prefix : plan.overrides()) {
            unpack(zip, prefix, directory, overwrite);
        }
        paths.addAll(overridden);
        return new ArrayList<>(paths);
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
     * Creates the instance on the first try and reuses it on later ones. It stays marked as being installed until the
     * install ends.
     *
     * @param created  the instance once it exists
     * @param metadata the values of the project
     * @param options  what the user chose
     * @param plan     what the pack contains
     * @return the instance
     * @throws IOException if it can't be created
     */
    private LocalInstance instance(AtomicReference<LocalInstance> created, Metadata metadata, Options options, Plan plan) throws IOException {
        LocalInstance existing = created.get();
        if (existing != null) return existing;
        String name = options.name() == null || options.name().isBlank() ? metadata.title() : options.name().strip();
        String version = metadata.version().isBlank() ? "1.0" : metadata.version();
        LocalInstance instance = instances.create(name, truncate(version, LocalInstances.MAX_LENGTH), plan.minecraft(), plan.loader(),
                plan.loaderVersion(), metadata.owner());
        instances.installing(instance.id(), true);
        created.set(instance);
        ObjectNode changes = Json.object();
        if (!metadata.summary().isBlank()) changes.put("summary", truncate(metadata.summary(), 256));
        if (!metadata.description().isBlank()) changes.put("description", truncate(metadata.description(), MAX_DESCRIPTION));
        ObjectNode style = changes.putObject("style");
        if (metadata.iconUrl() != null) style.put("iconUrl", metadata.iconUrl());
        String background = metadata.featured() != null ? metadata.featured() : firstOrNull(metadata.pictures());
        if (background != null) style.put("backgroundUrl", background);
        String thumbnail = metadata.featured() != null ? metadata.featured() : metadata.iconUrl();
        if (thumbnail != null) style.put("thumbnailUrl", thumbnail);
        if (metadata.url() != null) changes.put("downloadUrl", metadata.url());
        changes.put("autoUpdate", options.autoUpdate() == null || options.autoUpdate());
        changes.put("editable", options.editable() != null && options.editable());
        if (metadata.extra() != null) {
            for (String field : EXTRA_FIELDS) {
                JsonNode value = metadata.extra().get(field);
                if (value != null && !value.isNull()) changes.set(field, value);
            }
            if (metadata.extra().path("style") instanceof ObjectNode extraStyle) {
                for (String field : InstanceChanges.STYLE_FIELDS) {
                    if (extraStyle.path(field).isString()) style.put(field, extraStyle.path(field).asString());
                }
            }
        }
        try {
            instances.update(instance.id(), changes);
        } catch (IllegalArgumentException e) {
            LOGGER.warn("Some values of the pack weren't taken over: " + e.getMessage());
        }
        return instance;
    }

    /**
     * @param values a list
     * @return its first value, {@code null} if it is empty
     */
    private static String firstOrNull(List<String> values) {
        if (values.isEmpty()) return null;
        return values.getFirst();
    }

    /**
     * Takes the gallery pictures of the project over into the screenshots of the instance. A picture that fails is
     * skipped.
     *
     * @param directory the game directory
     * @param metadata  the values of the project
     * @return the pictures that exist afterwards, in the order of the project, the featured one first
     */
    private static List<Path> pictures(Path directory, Metadata metadata) {
        List<Downloader.Download> pictures = new ArrayList<>();
        List<Path> targets = new ArrayList<>();
        String slug = metadata.slug().replaceAll("[^A-Za-z0-9_-]", "");
        if (slug.isBlank()) slug = "modpack";
        int number = 1;
        for (String url : metadata.pictures()) {
            if (pictures.size() >= MAX_PICTURES) break;
            String type = pictureType(url);
            if (type == null || !url.startsWith("https://")) continue;
            Path target = directory.resolve("screenshots").resolve(slug + "-" + number + type);
            number++;
            targets.add(target);
            if (!Files.exists(target)) pictures.add(new Downloader.Download(url, target, null, -1));
        }
        if (!pictures.isEmpty()) {
            try {
                Downloader.downloadAll(pictures, InstallListener.NONE, false);
            } catch (IOException e) {
                LOGGER.warn("Some gallery pictures of the pack couldn't be taken over: " + e.getMessage());
            }
        }
        targets.removeIf(target -> !Files.isRegularFile(target));
        return targets;
    }

    /**
     * Uses the first gallery picture as the background of the instance, and as its thumbnail if the project featured
     * it. The pictures are copied into the instance, so they show without the server.
     *
     * @param instance the instance
     * @param metadata the values of the project
     * @param pictures the pictures that were taken over, the featured one first
     */
    private void stylePictures(LocalInstance instance, Metadata metadata, List<Path> pictures) {
        styleIcon(instance, metadata);
        if (pictures.isEmpty()) return;
        Path first = pictures.getFirst();
        try {
            instances.setStyleImage(instance.id(), "background", first);
            if (metadata.featured() != null) instances.setStyleImage(instance.id(), "thumbnail", first);
        } catch (IOException | IllegalArgumentException e) {
            LOGGER.warn("The gallery picture of the pack couldn't be used as background: " + e.getMessage());
        }
    }

    /**
     * Keeps the icon of the pack in the instance ({@link LocalInstances#styleFolder}), so the design shows without the server and is
     * exported with the instance. Without a picture of its own the icon is also the thumbnail.
     *
     * @param instance the instance
     * @param metadata the values of the project
     */
    private void styleIcon(LocalInstance instance, Metadata metadata) {
        String url = metadata.iconUrl();
        String type = url == null || !url.startsWith("https://") ? null : pictureType(url);
        if (type == null) return;
        Path target = instance.directory().resolve(LocalInstances.DATA_FOLDER).resolve("pack-icon" + type);
        try {
            LocalInstances.dataFolder(instance.directory());
            Downloader.downloadAll(List.of(new Downloader.Download(url, target, null, -1)), InstallListener.NONE, false);
            instances.setStyleImage(instance.id(), "icon", target);
            if (metadata.featured() == null && metadata.pictures().isEmpty()) instances.setStyleImage(instance.id(), "thumbnail", target);
        } catch (IOException | IllegalArgumentException e) {
            LOGGER.warn("The icon of the pack couldn't be kept in the instance: " + e.getMessage());
        } finally {
            try {
                Files.deleteIfExists(target);
            } catch (IOException e) {
                LOGGER.debug("The downloaded icon stays in " + target);
            }
        }
    }

    /**
     * @param url the address of a picture
     * @return its file type with the dot, {@code null} if it isn't one the gallery shows
     */
    private static String pictureType(String url) {
        String path = url.toLowerCase(Locale.ROOT);
        int query = path.indexOf('?');
        if (query >= 0) path = path.substring(0, query);
        for (String type : PICTURE_TYPES) {
            if (path.endsWith(type)) return type.equals(".jpeg") ? ".jpg" : type;
        }
        return null;
    }

    /**
     * Links the instance to its project and remembers the platform of its files; the platform of the pack becomes the
     * default platform of the instance.
     *
     * @param instance the instance
     * @param base     the link without files
     * @param paths    the files the pack brought
     * @param plan     what the pack contains: the files to download by hand, the platforms and projects of the files
     * @param removed  the projects (or paths) of pack files the user deleted, remembered for the next update
     * @param previous the link before, its update mode is kept; {@code null} for a new instance
     * @return the result
     * @throws IOException if the link can't be written
     */
    private static Result finish(LocalInstance instance, PackLink base, List<String> paths, Plan plan, Set<String> removed,
                                 PackLink previous) throws IOException {
        List<PackLink.Blocked> missing = new ArrayList<>();
        for (PackLink.Blocked file : plan.blocked()) {
            Path target = instance.directory().resolve(file.target());
            boolean present = Files.isRegularFile(target) && (file.sha1() == null || file.sha1().equalsIgnoreCase(ContentCache.sha1(target)));
            if (!present) missing.add(file);
        }
        Map<String, String> projects = new LinkedHashMap<>();
        for (String path : paths) {
            String project = plan.projects().get(path);
            if (project != null) projects.put(path, project);
        }
        PackLink link = new PackLink(base.source(), base.projectId(), base.versionId(), base.versionNumber(), base.title(),
                base.url(), base.iconUrl(), System.currentTimeMillis(), List.copyOf(paths), List.copyOf(missing), null,
                previous == null ? null : previous.updateMode(), projects, List.copyOf(removed));
        if (base.projectId() != null) link.write(instance.directory());
        ContentPreferences preferences = new ContentPreferences(instance.directory());
        if (base.source() != null && !ContentPlatforms.isZyndex(base.source())) preferences.defaultSource(base.source());
        plan.sources().forEach(preferences::source);
        preferences.save();
        LOGGER.info("Installed the modpack " + base.title() + " " + base.versionNumber() + " into " + instance.id());
        return new Result(instance.id(), List.copyOf(missing));
    }

    /**
     * @param zip    the pack
     * @param prefix the folder in the pack, ending with {@code /}
     * @return the paths of its files, relative to the folder
     * @throws IOException if a path points outside the game directory
     */
    private static List<String> entries(ZipFile zip, String prefix) throws IOException {
        List<String> paths = new ArrayList<>();
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            String name = entry.getName().replace('\\', '/');
            if (!name.startsWith(prefix) || entry.isDirectory() || name.length() == prefix.length()) continue;
            paths.add(safePath(name.substring(prefix.length())));
        }
        return paths;
    }

    /**
     * Unpacks a folder of the pack into the game directory.
     *
     * @param zip       the pack
     * @param prefix    the folder in the pack, ending with {@code /}
     * @param directory the game directory
     * @param overwrite {@code true} to replace existing files, {@code false} to only write missing ones
     * @throws IOException if a file can't be written or points outside the game directory
     */
    private static void unpack(ZipFile zip, String prefix, Path directory, boolean overwrite) throws IOException {
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            String name = entry.getName().replace('\\', '/');
            if (!name.startsWith(prefix) || entry.isDirectory() || name.length() == prefix.length()) continue;
            Path target = directory.resolve(safePath(name.substring(prefix.length())));
            if (!overwrite && Files.exists(target)) continue;
            Files.createDirectories(target.getParent());
            try (InputStream input = zip.getInputStream(entry)) {
                Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    /**
     * @param url the download address of a file
     * @return its Modrinth project ({@code modrinth:<id>}) if it comes from the Modrinth CDN, {@code null} otherwise
     */
    static String modrinthProject(String url) {
        Matcher matcher = MODRINTH_FILE.matcher(url == null ? "" : url);
        return matcher.find() ? ContentPlatforms.MODRINTH + ":" + matcher.group(1) : null;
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

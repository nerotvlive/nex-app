package com.zyneonstudios.apex.nexapp.integrations.nex.manager;

import com.zyneonstudios.apex.nexapp.integrations.content.ContentCache;
import com.zyneonstudios.apex.nexapp.integrations.nex.RemoteZyndex;
import com.zyneonstudios.apex.nexapp.integrations.packs.PackExporter;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceEnvironment;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * A Zyndex 2 index of a GitHub repository while the user edits it: the index and the project files as they were
 * loaded, the changes, and the packs and pictures that still have to be uploaded. {@link #publish(String)} uploads the
 * packs as release files and writes everything with one commit.
 */
public final class ZyndexDraft {

    /** The id or slug of a project. */
    static final Pattern PROJECT_ID = Pattern.compile("[a-z0-9][a-z0-9_-]{0,63}");

    /** The channels with the lists of versions and the version types. */
    static final Map<String, String> CHANNELS = Map.of("release", "versions", "beta", "betaVersions", "alpha", "alphaVersions");

    /** The fields of a project that are taken into the index, besides the derived ones. */
    static final List<String> INDEX_FIELDS = List.of("id", "slug", "title", "summary", "owner", "type", "additionalTags", "style",
            "environment", "hidden");

    /** The pictures of a pack, by the kinds a style knows. */
    private static final Pattern PICTURE = Pattern.compile("^overrides/nexStyle/(icon|logo|thumbnail|background)\\.(png|jpe?g|gif|webp)$", Pattern.CASE_INSENSITIVE);

    /** The fields of a style. */
    private static final Map<String, String> STYLE_FIELDS = Map.of("icon", "iconUrl", "logo", "logoUrl", "thumbnail", "thumbnailUrl", "background", "backgroundUrl");

    /** The largest picture taken from a pack, in bytes. */
    private static final long MAX_PICTURE = 8L * 1024 * 1024;

    /** The logger. */
    private static final Logger LOGGER = Logger.get("ZyndexManager");

    /**
     * A pack that still has to be uploaded.
     *
     * @param project the project
     * @param version the version id
     * @param file    the pack, a temporary file the draft owns
     * @param tag     the tag of the release
     * @param asset   the file name in the release
     * @param title   the title of the release
     */
    record Upload(String project, String version, Path file, String tag, String asset, String title) {
    }

    /** The repository. */
    private final ZyndexConnections.Connection connection;

    /** The GitHub client with the token of the repository. */
    private final GitHubClient client;

    /** The current time in milliseconds. */
    private final LongSupplier clock;

    /** The commit the draft is based on. */
    private String head;

    /** The values of the index besides its projects. */
    private final ObjectNode index;

    /** The project files by id, in the order of the index. */
    private final Map<String, ObjectNode> projects = new LinkedHashMap<>();

    /** The paths of the project files relative to the folder, by id. */
    private final Map<String, String> paths = new LinkedHashMap<>();

    /** The changed projects. */
    private final Set<String> changed = new LinkedHashSet<>();

    /** The removed projects with the path of their file. */
    private final Map<String, String> removed = new LinkedHashMap<>();

    /** The pictures to write, by path relative to the folder. */
    private final Map<String, byte[]> pictures = new LinkedHashMap<>();

    /** The packs to upload. */
    private final List<Upload> uploads = new ArrayList<>();

    /** {@code true} if the values of the index changed or there was no index. */
    private boolean indexChanged;

    /**
     * @param connection the repository
     * @param client     the GitHub client
     * @param clock      the current time in milliseconds
     * @param head       the commit the draft is based on
     * @param index      the values of the index
     */
    private ZyndexDraft(ZyndexConnections.Connection connection, GitHubClient client, LongSupplier clock, String head, ObjectNode index) {
        this.connection = connection;
        this.client = client;
        this.clock = clock;
        this.head = head;
        this.index = index;
    }

    /**
     * Loads the index and its project files from the branch.
     *
     * @param connection the repository
     * @param client     the GitHub client
     * @param clock      the current time in milliseconds
     * @return the draft without changes; a folder without {@code index.json} gives an empty index
     * @throws IOException if the branch doesn't exist, GitHub can't be reached or a file isn't in the Zyndex 2 format
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public static ZyndexDraft load(ZyndexConnections.Connection connection, GitHubClient client, LongSupplier clock) throws IOException, InterruptedException {
        String owner = connection.owner();
        String repo = connection.repo();
        String head = client.head(owner, repo, connection.branch());
        if (head == null) throw new GitHubClient.GitHubException(404, "The branch doesn't exist");
        byte[] indexFile = client.file(owner, repo, head, connection.path("index.json"));
        if (indexFile == null) {
            ObjectNode index = Json.object().put("formatVersion", RemoteZyndex.FORMAT_VERSION)
                    .put("id", repo.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "-")).put("title", repo).put("owner", owner);
            ZyndexDraft draft = new ZyndexDraft(connection, client, clock, head, index);
            draft.indexChanged = true;
            return draft;
        }
        ObjectNode read = parse(indexFile, "index.json");
        ObjectNode index = Json.object().put("formatVersion", RemoteZyndex.FORMAT_VERSION).put("id", read.path("id").asString(""))
                .put("title", read.path("title").asString("")).put("owner", read.path("owner").asString(""));
        if (read.hasNonNull("slug")) index.put("slug", read.path("slug").asString());
        ZyndexDraft draft = new ZyndexDraft(connection, client, clock, head, index);
        for (JsonNode resource : read.path("resources")) {
            String id = resource.path("id").asString("");
            String path = resource.path("project").asString("");
            if (!PROJECT_ID.matcher(id).matches() || !safePath(path)) {
                LOGGER.warn("Skipped the project " + id + " of " + owner + "/" + repo + ", its id or file is not supported");
                continue;
            }
            byte[] projectFile = client.file(owner, repo, head, connection.path(path));
            if (projectFile == null) {
                LOGGER.warn("The file of the project " + id + " is missing");
                continue;
            }
            ObjectNode project = parse(projectFile, path);
            if (!id.equals(project.path("id").asString(""))) throw new IOException("The file " + path + " names another project");
            draft.projects.put(id, project);
            draft.paths.put(id, path);
        }
        return draft;
    }

    /**
     * @param path a path from an index
     * @return {@code true} if it stays inside the folder
     */
    static boolean safePath(String path) {
        return path.matches("[A-Za-z0-9_-][A-Za-z0-9_./-]*") && !path.contains("..") && !path.contains("//");
    }

    /**
     * @param bytes a file
     * @param name  its name, for the message
     * @return its JSON
     * @throws IOException if it isn't a Zyndex 2 file
     */
    private static ObjectNode parse(byte[] bytes, String name) throws IOException {
        try {
            if (Json.mapper().readTree(bytes) instanceof ObjectNode node && node.path("formatVersion").asInt(0) == RemoteZyndex.FORMAT_VERSION) return node;
        } catch (JacksonException e) {
            throw new IOException(name + " is no JSON");
        }
        throw new IOException(name + " isn't in the Zyndex 2 format");
    }

    /**
     * @return the repository
     */
    public ZyndexConnections.Connection connection() {
        return connection;
    }

    /**
     * @return {@code true} if there is something to publish
     */
    public synchronized boolean dirty() {
        return indexChanged || !changed.isEmpty() || !removed.isEmpty() || !pictures.isEmpty() || !uploads.isEmpty();
    }

    /**
     * @return what the manager window shows: the index, the projects and the changes
     */
    public synchronized ObjectNode state() {
        ObjectNode state = Json.object();
        state.set("index", index.deepCopy());
        state.put("indexUrl", connection.indexUrl());
        state.put("head", head);
        ArrayNode list = state.putArray("projects");
        projects.values().forEach(project -> list.add(project.deepCopy()));
        ObjectNode pending = state.putObject("pending");
        pending.put("index", indexChanged);
        ArrayNode changedList = pending.putArray("changed");
        changed.forEach(changedList::add);
        ArrayNode removedList = pending.putArray("removed");
        removed.keySet().forEach(removedList::add);
        ArrayNode uploadList = pending.putArray("uploads");
        for (Upload upload : uploads) {
            long size;
            try {
                size = Files.size(upload.file());
            } catch (IOException e) {
                size = -1;
            }
            uploadList.addObject().put("project", upload.project()).put("version", upload.version()).put("size", size);
        }
        pending.put("pictures", pictures.size());
        state.put("dirty", dirty());
        return state;
    }

    /**
     * Changes the values of the index.
     *
     * @param id    the id, also the first part of the addresses of hidden projects
     * @param title the title
     * @param owner the owner
     * @throws IllegalArgumentException if a value is invalid
     */
    public synchronized void setIndex(String id, String title, String owner) {
        if (id == null || !PROJECT_ID.matcher(id).matches()) throw new IllegalArgumentException("Invalid index id");
        index.put("id", id).put("title", text(title, 1, 100, "title")).put("owner", text(owner, 0, 100, "owner"));
        indexChanged = true;
    }

    /**
     * Takes over the values the user edited; versions are changed with their own methods.
     *
     * @param values the project with {@code id} and the changed values: {@code slug}, {@code title}, {@code summary},
     *               {@code description}, {@code owner}, {@code contributors}, {@code additionalTags},
     *               {@code environment}, {@code hidden}, {@code style} and {@code legacyIds}
     * @throws IllegalArgumentException if the project is unknown or a value is invalid
     */
    public synchronized void saveProject(JsonNode values) {
        ObjectNode project = project(values.path("id").asString(""));
        ObjectNode copy = project.deepCopy();
        if (values.has("slug")) {
            String slug = values.path("slug").asString("");
            if (!PROJECT_ID.matcher(slug).matches()) throw new IllegalArgumentException("Invalid slug");
            for (ObjectNode other : projects.values()) {
                if (other != project && (slug.equals(other.path("slug").asString(null)) || slug.equals(other.path("id").asString(null)))) {
                    throw new IllegalArgumentException("The slug is used already");
                }
            }
            copy.put("slug", slug);
        }
        if (values.has("title")) copy.put("title", text(values.path("title").asString(null), 1, 100, "title"));
        if (values.has("summary")) copy.put("summary", text(values.path("summary").asString(null), 0, 300, "summary"));
        if (values.has("description")) copy.put("description", text(values.path("description").asString(null), 0, 100_000, "description"));
        if (values.has("owner")) copy.put("owner", text(values.path("owner").asString(null), 0, 100, "owner"));
        if (values.has("contributors")) copy.set("contributors", texts(values.path("contributors"), 50, 100));
        if (values.has("additionalTags")) copy.set("additionalTags", texts(values.path("additionalTags"), 30, 40));
        if (values.has("legacyIds")) copy.set("legacyIds", texts(values.path("legacyIds"), 100, 200));
        if (values.has("environment")) {
            try {
                copy.put("environment", ZyndexResourceEnvironment.valueOf(values.path("environment").asString("")).name());
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Invalid environment");
            }
        }
        if (values.has("hidden")) copy.put("hidden", values.path("hidden").asBoolean(false));
        if (values.has("style")) {
            ObjectNode style = Json.object();
            for (String field : STYLE_FIELDS.values()) {
                String url = values.path("style").path(field).asString("").strip();
                if (url.isEmpty()) continue;
                if (!url.startsWith("https://") || url.length() > 500) throw new IllegalArgumentException("Pictures need https addresses");
                style.put(field, url);
            }
            copy.set("style", style);
        }
        projects.put(project.path("id").asString(), copy);
        changed.add(project.path("id").asString());
    }

    /**
     * @param value  a text
     * @param min    the shortest length
     * @param max    the longest length
     * @param field  the name of the field, for the message
     * @return the text without spaces around it
     * @throws IllegalArgumentException if it is missing, too short or too long
     */
    private static String text(String value, int min, int max, String field) {
        String text = value == null ? "" : value.strip();
        if (text.length() < min || text.length() > max) throw new IllegalArgumentException("Invalid " + field);
        return text;
    }

    /**
     * @param values a JSON array of texts
     * @param count  the most entries
     * @param length the longest entry
     * @return the texts without empty ones and duplicates
     * @throws IllegalArgumentException if it is no array, has too many entries or too long ones
     */
    private static ArrayNode texts(JsonNode values, int count, int length) {
        if (!values.isArray() || values.size() > count) throw new IllegalArgumentException("Invalid list");
        Set<String> unique = new LinkedHashSet<>();
        for (JsonNode value : values) {
            String text = value.asString("").strip();
            if (text.length() > length) throw new IllegalArgumentException("A value is too long");
            if (!text.isEmpty()) unique.add(text);
        }
        ArrayNode array = Json.array();
        unique.forEach(array::add);
        return array;
    }

    /**
     * @param id a project
     * @return its file
     * @throws IllegalArgumentException if it is unknown
     */
    private ObjectNode project(String id) {
        ObjectNode project = projects.get(id);
        if (project == null) throw new IllegalArgumentException("Unknown project");
        return project;
    }

    /**
     * Adds a version from a {@code .nexpack}. A project that doesn't exist yet is created from the values of the pack.
     * Pictures of the pack ({@code nexStyle}) are taken for the project where it has none yet.
     *
     * @param projectId the project
     * @param title     the title of a new project, {@code null} or blank for the name of the pack
     * @param pack      the pack, a temporary file the draft takes over (it is deleted after the publish)
     * @param channel   {@code release}, {@code beta} or {@code alpha}
     * @param changelog what changed, may be empty
     * @return the id of the new version
     * @throws IOException if the pack can't be read or is no {@code .nexpack}
     * @throws IllegalArgumentException if a value is invalid or the version exists already
     */
    public synchronized String addVersion(String projectId, String title, Path pack, String channel, String changelog) throws IOException {
        if (projectId == null || !PROJECT_ID.matcher(projectId).matches()) throw new IllegalArgumentException("Invalid project id");
        String list = CHANNELS.get(channel);
        if (list == null) throw new IllegalArgumentException("Invalid channel");
        String notes = text(changelog, 0, 20_000, "changelog");
        JsonNode metadata;
        Map<String, byte[]> found = new LinkedHashMap<>();
        try (ZipFile zip = new ZipFile(pack.toFile())) {
            ZipEntry entry = zip.getEntry(PackExporter.NEXPACK_INDEX);
            if (entry == null) throw new IOException("The file is no .nexpack");
            try (InputStream input = zip.getInputStream(entry)) {
                metadata = Json.mapper().readTree(input);
            } catch (JacksonException e) {
                throw new IOException("The pack is broken");
            }
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry candidate = entries.nextElement();
                Matcher matcher = PICTURE.matcher(candidate.getName());
                if (!matcher.matches() || candidate.getSize() > MAX_PICTURE) continue;
                try (InputStream input = zip.getInputStream(candidate)) {
                    byte[] bytes = input.readNBytes((int) MAX_PICTURE + 1);
                    if (bytes.length <= MAX_PICTURE) found.put(matcher.group(1).toLowerCase(Locale.ROOT) + "." + matcher.group(2).toLowerCase(Locale.ROOT), bytes);
                }
            }
        }
        String version = metadata.path("version").asString("").strip();
        String minecraft = metadata.path("minecraft").asString("").strip();
        String loader = metadata.path("loader").asString("VANILLA").strip().toUpperCase(Locale.ROOT);
        if (version.isEmpty() || minecraft.isEmpty()) throw new IOException("The pack names no version or Minecraft version");
        String versionId = clean(version + "-" + minecraft + "-" + loader.toLowerCase(Locale.ROOT));
        ObjectNode project = projects.get(projectId);
        if (project == null) {
            if (removed.containsKey(projectId)) throw new IllegalArgumentException("The project was just removed, publish first");
            project = newProject(projectId, title, metadata);
        } else if (RemoteZyndex.version(project, versionId) != null) {
            throw new IllegalArgumentException("The version exists already");
        }
        String tag = clean(projectId + "-" + version + "-" + minecraft);
        String asset = tag + ".nexpack";
        ObjectNode entry = Json.object().put("id", versionId).put("version", version).put("versionType", channel.toUpperCase(Locale.ROOT))
                .put("type", "MOD_PACK").put("published", Instant.ofEpochMilli(clock.getAsLong()).toString()).put("changelog", notes);
        entry.putArray("gameVersions").add(minecraft);
        entry.putArray("modLoaders").add(loader);
        ArrayNode loaderVersions = entry.putArray("modLoaderVersions");
        if (!metadata.path("loaderVersion").asString("").isBlank()) loaderVersions.add(metadata.path("loaderVersion").asString());
        entry.put("downloadUrl", "https://github.com/" + connection.owner() + "/" + connection.repo() + "/releases/download/"
                + GitHubClient.encode(tag) + "/" + GitHubClient.encode(asset));
        entry.put("fileName", asset).put("fileHash", ContentCache.sha1(pack)).put("fileHashAlgorithm", "SHA-1")
                .put("fileSize", Files.size(pack)).put("archiveFormat", "nexpack");
        ArrayNode versions = array(project, list);
        versions.insert(0, entry);
        ObjectNode style = project.path("style") instanceof ObjectNode existing ? existing : project.putObject("style");
        for (Map.Entry<String, byte[]> picture : found.entrySet()) {
            String kind = picture.getKey().substring(0, picture.getKey().indexOf('.'));
            String field = STYLE_FIELDS.get(kind);
            if (style.hasNonNull(field) && !style.path(field).asString("").isBlank()) continue;
            String path = "images/" + projectId + "/" + picture.getKey();
            pictures.put(path, picture.getValue());
            style.put(field, connection.publicUrl() + path);
        }
        projects.put(projectId, project);
        paths.putIfAbsent(projectId, "projects/" + projectId + ".json");
        changed.add(projectId);
        uploads.add(new Upload(projectId, versionId, pack, tag, asset, project.path("title").asString(projectId) + " " + version + " (" + minecraft + ")"));
        return versionId;
    }

    /**
     * @param project a project file
     * @param field   the name of a list of versions
     * @return the list, created if it is missing
     */
    private static ArrayNode array(ObjectNode project, String field) {
        return project.path(field) instanceof ArrayNode existing ? existing : project.putArray(field);
    }

    /**
     * @param text a name
     * @return the name with characters other than letters, digits and {@code . _ + -} replaced by {@code -}
     */
    static String clean(String text) {
        return text.replaceAll("[^A-Za-z0-9._+-]", "-").replaceAll("\\.\\.+", ".");
    }

    /**
     * @param id       the project
     * @param title    the title, {@code null} or blank for the name of the pack
     * @param metadata the {@code nexpack.json} of the pack
     * @return a project without versions
     */
    private ObjectNode newProject(String id, String title, JsonNode metadata) {
        JsonNode extra = metadata.path("metadata");
        String name = title == null || title.isBlank() ? metadata.path("name").asString(id) : title.strip();
        ObjectNode project = Json.object().put("formatVersion", RemoteZyndex.FORMAT_VERSION).put("id", id).put("slug", id)
                .put("title", name.length() > 100 ? name.substring(0, 100) : name)
                .put("summary", metadata.path("summary").asString(""))
                .put("description", extra.path("description").asString(""))
                .put("owner", metadata.path("owner").asString(index.path("owner").asString("")));
        project.set("contributors", extra.path("contributors").isArray() ? extra.path("contributors").deepCopy() : Json.array());
        project.set("additionalTags", extra.path("additionalTags").isArray() ? extra.path("additionalTags").deepCopy() : Json.array());
        String environment = extra.path("environment").asString("CLIENT_ONLY");
        try {
            environment = ZyndexResourceEnvironment.valueOf(environment).name();
        } catch (IllegalArgumentException e) {
            environment = "CLIENT_ONLY";
        }
        project.put("environment", environment).put("type", "MOD_PACK").put("hidden", false);
        ObjectNode style = project.putObject("style");
        extra.path("style").properties().forEach(entry -> {
            if (STYLE_FIELDS.containsValue(entry.getKey()) && entry.getValue().asString("").startsWith("https://")) style.put(entry.getKey(), entry.getValue().asString());
        });
        project.putArray("legacyIds");
        project.putArray("versions");
        project.putArray("betaVersions");
        project.putArray("alphaVersions");
        return project;
    }

    /**
     * Removes a version from the index; a published pack file stays in its release, so installed instances can still
     * be repaired.
     *
     * @param projectId the project
     * @param versionId the version
     * @throws IllegalArgumentException if the project or version is unknown
     */
    public synchronized void removeVersion(String projectId, String versionId) {
        ObjectNode project = project(projectId);
        boolean found = false;
        for (String list : CHANNELS.values()) {
            ArrayNode versions = array(project, list);
            for (int i = versions.size() - 1; i >= 0; i--) {
                if (versions.get(i).path("id").asString("").equals(versionId)) {
                    versions.remove(i);
                    found = true;
                }
            }
        }
        if (!found) throw new IllegalArgumentException("Unknown version");
        dropUploads(upload -> upload.project().equals(projectId) && upload.version().equals(versionId));
        changed.add(projectId);
    }

    /**
     * Removes a project from the index and its file from the repository; published pack files stay in their releases.
     *
     * @param projectId the project
     * @throws IllegalArgumentException if it is unknown
     */
    public synchronized void removeProject(String projectId) {
        project(projectId);
        projects.remove(projectId);
        String path = paths.remove(projectId);
        changed.remove(projectId);
        pictures.keySet().removeIf(picture -> picture.startsWith("images/" + projectId + "/"));
        dropUploads(upload -> upload.project().equals(projectId));
        if (path != null) removed.put(projectId, path);
    }

    /**
     * Forgets packs that no longer have to be uploaded and deletes their files.
     *
     * @param which the packs to forget
     */
    private void dropUploads(java.util.function.Predicate<Upload> which) {
        uploads.removeIf(upload -> {
            if (!which.test(upload)) return false;
            delete(upload.file());
            return true;
        });
    }

    /**
     * Deletes the temporary files of the packs that weren't uploaded.
     */
    public synchronized void discard() {
        dropUploads(_ -> true);
    }

    /**
     * @param file a temporary file
     */
    private static void delete(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            LOGGER.debug("Couldn't delete " + file.getFileName());
        }
    }

    /**
     * Builds {@code index.json} from the values of the index and the project files.
     *
     * @return the index
     */
    synchronized ObjectNode buildIndex() {
        ObjectNode built = index.deepCopy();
        built.put("formatVersion", RemoteZyndex.FORMAT_VERSION);
        built.put("updated", Instant.ofEpochMilli(clock.getAsLong()).toString());
        ArrayNode resources = built.putArray("resources");
        for (Map.Entry<String, ObjectNode> entry : projects.entrySet()) {
            ObjectNode project = entry.getValue();
            ObjectNode resource = resources.addObject();
            for (String field : INDEX_FIELDS) {
                if (project.has(field)) resource.set(field, project.get(field).deepCopy());
            }
            resource.put("project", paths.get(entry.getKey()));
            Set<String> games = new TreeSet<>((a, b) -> com.zyneonstudios.apex.nexapp.minecraft.LoaderVersions.compare(b, a));
            Set<String> loaders = new TreeSet<>();
            String latest = null;
            String latestAny = null;
            String updated = "";
            for (RemoteZyndex.Version version : RemoteZyndex.versions(project)) {
                JsonNode json = version.json();
                json.path("gameVersions").forEach(game -> games.add(game.asString()));
                json.path("modLoaders").forEach(loader -> loaders.add(loader.asString()));
                if (latestAny == null) latestAny = json.path("version").asString("");
                if (latest == null && "release".equals(version.channel())) latest = json.path("version").asString("");
                String published = json.path("published").asString("");
                if (published.compareTo(updated) > 0) updated = published;
            }
            ArrayNode gameList = resource.putArray("gameVersions");
            games.forEach(gameList::add);
            ArrayNode loaderList = resource.putArray("modLoaders");
            loaders.forEach(loaderList::add);
            resource.put("latestVersion", latest != null ? latest : latestAny);
            resource.put("updated", updated);
            resource.set("legacyIds", project.path("legacyIds").isArray() ? project.path("legacyIds").deepCopy() : Json.array());
        }
        return built;
    }

    /**
     * What a publish did.
     *
     * @param commit   the new commit
     * @param uploaded how many packs were uploaded
     * @param files    how many files were written or deleted
     */
    public record Published(String commit, int uploaded, int files) {
    }

    /**
     * Uploads the packs as release files, then writes the index, the changed project files and the pictures and
     * deletes the files of removed projects, all with one commit. If the branch moved on since the draft was loaded,
     * the commit is refused and the draft has to be loaded again.
     *
     * @param message the commit message, a default one if blank
     * @return what was done
     * @throws IOException if an upload or a request fails; packs uploaded so far stay uploaded
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public synchronized Published publish(String message) throws IOException, InterruptedException {
        String owner = connection.owner();
        String repo = connection.repo();
        String current = client.head(owner, repo, connection.branch());
        if (!head.equals(current)) throw new GitHubClient.GitHubException(409, "The branch changed since the index was loaded");
        int uploaded = 0;
        for (Upload upload : List.copyOf(uploads)) {
            JsonNode release = client.release(owner, repo, upload.tag());
            if (release == null) {
                release = client.createRelease(owner, repo, upload.tag(), upload.title(), connection.branch(), "");
            }
            for (JsonNode existing : release.path("assets")) {
                if (upload.asset().equals(existing.path("name").asString(""))) client.deleteAsset(owner, repo, existing.path("id").asLong());
            }
            JsonNode asset = client.upload(owner, repo, release.path("id").asLong(), upload.asset(), upload.file());
            if (asset.path("size").asLong(-1) != Files.size(upload.file())) throw new IOException("The upload of " + upload.asset() + " is incomplete");
            uploads.remove(upload);
            delete(upload.file());
            uploaded++;
        }
        List<GitHubClient.TreeEntry> entries = new ArrayList<>();
        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("index.json", pretty(buildIndex()));
        for (String id : changed) {
            ObjectNode project = projects.get(id);
            if (project != null) files.put(paths.get(id), pretty(project));
        }
        files.putAll(pictures);
        for (Map.Entry<String, byte[]> file : files.entrySet()) {
            entries.add(new GitHubClient.TreeEntry(connection.path(file.getKey()), client.blob(owner, repo, file.getValue())));
        }
        for (String path : removed.values()) {
            entries.add(new GitHubClient.TreeEntry(connection.path(path), null));
        }
        String text = message == null || message.isBlank() ? "Update the Zyndex" : message.strip();
        String tree = client.tree(owner, repo, client.treeOf(owner, repo, head), entries);
        String commit = client.commit(owner, repo, text.length() > 500 ? text.substring(0, 500) : text, tree, head);
        client.moveBranch(owner, repo, connection.branch(), commit);
        head = commit;
        changed.clear();
        removed.clear();
        pictures.clear();
        indexChanged = false;
        return new Published(commit, uploaded, entries.size());
    }

    /**
     * @param json a JSON value
     * @return it indented with two spaces and a line break at the end
     */
    private static byte[] pretty(JsonNode json) {
        return (Json.mapper().writerWithDefaultPrettyPrinter().writeValueAsString(json) + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }
}

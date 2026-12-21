package com.zyneonstudios.apex.nexapp.integrations.content;

import com.zyneonstudios.apex.nexapp.integrations.curseforge.CurseforgeApi;
import com.zyneonstudios.apex.nexapp.integrations.modrinth.ModrinthApi;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Finds out which project and version content files are, by their hashes, on Modrinth (SHA-1) and on CurseForge
 * (fingerprint), so a file found on both can be followed on either. Results go into the {@link ContentCache} per
 * platform; a hash a platform doesn't know is remembered as unknown there for a day. If a platform can't be reached,
 * its hashes stay unlooked so the next try asks again.
 */
public final class ContentIdentifier {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("ContentIdentifier");

    /**
     * A file to look up.
     *
     * @param file the file
     * @param sha1 its SHA-1
     */
    public record Item(Path file, String sha1) {
    }

    /**
     * How a lookup went.
     *
     * @param looked     how many hashes were looked up
     * @param recognised how many of them a platform knew
     * @param offline    {@code true} if a platform couldn't be reached
     */
    public record Result(int looked, int recognised, boolean offline) {
    }

    /** The cache results go into. */
    private final ContentCache cache;

    /** The Modrinth client. */
    private final ModrinthApi modrinth;

    /** The CurseForge client, {@code null} to skip CurseForge. */
    private final CurseforgeApi curseforge;

    /**
     * @param cache      the cache results go into
     * @param modrinth   the Modrinth client
     * @param curseforge the CurseForge client, {@code null} to skip CurseForge
     */
    public ContentIdentifier(ContentCache cache, ModrinthApi modrinth, CurseforgeApi curseforge) {
        this.cache = cache;
        this.modrinth = modrinth;
        this.curseforge = curseforge;
    }

    /**
     * Looks the files up on both platforms, each only if its answer there is missing or old, or all of them.
     *
     * @param items the files
     * @param force {@code true} to look up every file again
     * @return how it went
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    public Result identify(List<Item> items, boolean force) throws InterruptedException {
        long now = System.currentTimeMillis();
        Map<String, Path> forModrinth = new LinkedHashMap<>();
        Map<String, Path> forCurseforge = new LinkedHashMap<>();
        for (Item item : items) {
            if (force || cache.needsLookup(item.sha1(), ContentPlatforms.MODRINTH, now)) {
                forModrinth.putIfAbsent(item.sha1(), item.file());
            }
            if (curseforge != null && (force || cache.needsLookup(item.sha1(), ContentPlatforms.CURSEFORGE, now))) {
                forCurseforge.putIfAbsent(item.sha1(), item.file());
            }
        }
        Set<String> looked = new LinkedHashSet<>(forModrinth.keySet());
        looked.addAll(forCurseforge.keySet());
        if (looked.isEmpty()) {
            return new Result(0, 0, false);
        }
        boolean offline = false;
        if (!forModrinth.isEmpty()) {
            try {
                Set<String> found = modrinth(forModrinth.keySet(), now);
                unknown(forModrinth.keySet(), found, ContentPlatforms.MODRINTH, now);
            } catch (IOException e) {
                LOGGER.warn("Modrinth lookup failed: " + e.getMessage());
                offline = true;
            }
        }
        if (!forCurseforge.isEmpty()) {
            try {
                Set<String> found = curseforge(forCurseforge, now);
                unknown(forCurseforge.keySet(), found, ContentPlatforms.CURSEFORGE, now);
            } catch (CurseforgeApi.CurseforgeException e) {
                if (e.status() != 401) {
                    LOGGER.warn("CurseForge lookup failed: " + e.getMessage());
                    offline = true;
                }
            } catch (IOException e) {
                LOGGER.warn("CurseForge lookup failed: " + e.getMessage());
                offline = true;
            }
        }
        cache.save();
        int recognised = 0;
        for (String sha1 : looked) {
            if (known(sha1, ContentPlatforms.MODRINTH) || known(sha1, ContentPlatforms.CURSEFORGE)) recognised++;
        }
        return new Result(looked.size(), recognised, offline);
    }

    /**
     * Remembers the hashes a platform didn't know.
     *
     * @param asked  the hashes that were asked
     * @param found  the hashes it knew
     * @param source the platform
     * @param now    the current time
     */
    private void unknown(Set<String> asked, Set<String> found, String source, long now) {
        for (String sha1 : asked) {
            if (!found.contains(sha1)) {
                cache.remember(sha1, source, new ContentCache.Identity(null, null, null, null, null, null, List.of(), null, null, null, now));
            }
        }
    }

    /**
     * @param sha1   a hash
     * @param source a platform
     * @return {@code true} if the platform knows the hash
     */
    private boolean known(String sha1, String source) {
        ContentCache.Identity identity = cache.identity(sha1, source);
        return identity != null && identity.source() != null;
    }

    /**
     * @param hashes SHA-1 hashes
     * @param now    the current time
     * @return the hashes Modrinth knew
     * @throws IOException if Modrinth can't be reached
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private Set<String> modrinth(Set<String> hashes, long now) throws IOException, InterruptedException {
        ObjectNode versions = modrinth.versionsByHashes(hashes);
        if (versions.isEmpty()) return Set.of();
        Set<String> projectIds = new LinkedHashSet<>();
        versions.properties().forEach(entry -> projectIds.add(entry.getValue().path("project_id").asString("")));
        Map<String, JsonNode> projects = new HashMap<>();
        for (JsonNode project : modrinth.projects(projectIds)) {
            projects.put(project.path("id").asString(""), project);
        }
        Set<String> teamIds = new LinkedHashSet<>();
        projects.values().forEach(project -> teamIds.add(project.path("team").asString("")));
        Map<String, List<String>> teams = teams(teamIds);
        Set<String> found = new LinkedHashSet<>();
        for (Map.Entry<String, JsonNode> entry : versions.properties()) {
            JsonNode version = entry.getValue();
            JsonNode project = projects.get(version.path("project_id").asString(""));
            if (project == null) continue;
            String type = project.path("project_type").asString("mod");
            String slug = project.path("slug").asString("");
            List<String> authors = teams.getOrDefault(project.path("team").asString(""), List.of());
            cache.remember(entry.getKey(), ContentPlatforms.MODRINTH, new ContentCache.Identity(ContentPlatforms.MODRINTH,
                    project.path("id").asString(), version.path("id").asString(), project.path("title").asString(""),
                    slug, version.path("version_number").asString(""), authors, nullIfBlank(project.path("icon_url").asString("")),
                    "https://modrinth.com/" + type + "/" + slug, nullIfBlank(version.path("date_published").asString("")), now));
            found.add(entry.getKey());
        }
        return found;
    }

    /**
     * @param teamIds Modrinth team ids
     * @return the names of the members per team, owners first; empty if the teams can't be loaded
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private Map<String, List<String>> teams(Set<String> teamIds) throws InterruptedException {
        Map<String, List<String>> teams = new HashMap<>();
        try {
            for (JsonNode members : modrinth.teams(teamIds)) {
                List<String> owners = new ArrayList<>();
                List<String> others = new ArrayList<>();
                String teamId = null;
                for (JsonNode member : members) {
                    teamId = member.path("team_id").asString(teamId);
                    String name = member.path("user").path("username").asString("");
                    if (name.isBlank()) continue;
                    if (member.path("is_owner").asBoolean(false) || "Owner".equals(member.path("role").asString(""))) {
                        owners.add(name);
                    } else {
                        others.add(name);
                    }
                }
                if (teamId != null) {
                    owners.addAll(others);
                    teams.put(teamId, owners);
                }
            }
        } catch (IOException e) {
            LOGGER.warn("Couldn't load Modrinth teams: " + e.getMessage());
        }
        return teams;
    }

    /**
     * @param pending files by SHA-1 to look up
     * @param now     the current time
     * @return the hashes CurseForge knew
     * @throws IOException if CurseForge can't be reached or a file can't be read
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private Set<String> curseforge(Map<String, Path> pending, long now) throws IOException, InterruptedException {
        Map<Long, List<String>> byFingerprint = new HashMap<>();
        for (Map.Entry<String, Path> entry : pending.entrySet()) {
            long fingerprint = cache.murmur(entry.getValue());
            byFingerprint.computeIfAbsent(fingerprint, ignored -> new ArrayList<>()).add(entry.getKey());
        }
        List<JsonNode> matches = new ArrayList<>();
        curseforge.fingerprints(byFingerprint.keySet()).forEach(matches::add);
        if (matches.isEmpty()) return Set.of();
        Set<Long> modIds = new LinkedHashSet<>();
        matches.forEach(match -> modIds.add(match.path("id").asLong()));
        Map<Long, JsonNode> mods = new HashMap<>();
        for (JsonNode mod : curseforge.mods(modIds)) {
            mods.put(mod.path("id").asLong(), mod);
        }
        Set<String> found = new LinkedHashSet<>();
        for (JsonNode match : matches) {
            JsonNode file = match.path("file");
            JsonNode mod = mods.get(match.path("id").asLong());
            if (mod == null) continue;
            List<String> authors = new ArrayList<>();
            mod.path("authors").forEach(author -> authors.add(author.path("name").asString("")));
            ContentCache.Identity identity = new ContentCache.Identity(ContentPlatforms.CURSEFORGE,
                    String.valueOf(mod.path("id").asLong()), String.valueOf(file.path("id").asLong()),
                    mod.path("name").asString(""), mod.path("slug").asString(""), file.path("displayName").asString(""),
                    authors, nullIfBlank(mod.path("logo").path("thumbnailUrl").asString("")),
                    nullIfBlank(mod.path("links").path("websiteUrl").asString("")), nullIfBlank(file.path("fileDate").asString("")), now);
            for (String sha1 : byFingerprint.getOrDefault(file.path("fileFingerprint").asLong(), List.of())) {
                cache.remember(sha1, ContentPlatforms.CURSEFORGE, identity);
                found.add(sha1);
            }
        }
        return found;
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

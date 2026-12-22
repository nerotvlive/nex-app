package com.zyneonstudios.apex.nexapp.integrations.imports;

import com.zyneonstudios.apex.nexapp.integrations.content.ContentPlatforms;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import com.zyneonstudios.apex.nexapp.utils.Json;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the instances of other launchers on this computer: CurseForge, Modrinth App, Prism Launcher, MultiMC, Technic
 * and the Minecraft Launcher, plus folders the user added. The values come from the files of the launchers; what they
 * don't name is worked out from the game directory, see {@link GameGuess}. Nothing is changed.
 */
public final class LauncherImports {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("LauncherImports");

    /** The most instances read per launcher. */
    private static final int MAX_INSTANCES = 200;

    /** The largest settings file that is read. */
    private static final long MAX_FILE = 4L * 1024 * 1024;

    /** The largest icon that is sent to the page. */
    private static final long MAX_ICON = 512 * 1024;

    /** The picture types an icon may have, with their media types. */
    private static final Map<String, String> ICON_TYPES = Map.of("png", "image/png", "jpg", "image/jpeg", "jpeg", "image/jpeg",
            "gif", "image/gif", "webp", "image/webp");

    /** A Minecraft release version inside a text. */
    private static final Pattern MINECRAFT = Pattern.compile("(1\\.\\d+(?:\\.\\d+)?|\\d{2}\\.\\d+(?:\\.\\d+)?)");

    /** The Minecraft Launcher version id of a Fabric or Quilt profile, for example {@code fabric-loader-0.16.9-1.21.4}. */
    private static final Pattern LOADER_PROFILE = Pattern.compile("(fabric|quilt)-loader-([^-]+)-(.+)");

    /** The Minecraft Launcher version id of a Forge profile, for example {@code 1.20.1-forge-47.2.0}. */
    private static final Pattern FORGE_PROFILE = Pattern.compile("(.+)-forge-(.+)");

    /** The Minecraft Launcher version id of a NeoForge profile, for example {@code neoforge-21.1.1}. */
    private static final Pattern NEOFORGE_PROFILE = Pattern.compile("neoforge-(\\d+)\\.(\\d+)\\.(.+)");

    /** The id of the NEX App 3, the launcher before this one. */
    public static final String NEX_APP_3 = "nexapp3";

    /** The file with the values of an instance of the NEX App 3. */
    public static final String NEX_APP_3_INSTANCE = "zyneonInstance.json";

    /** The address of the Zyndex 1 the official instances of the NEX App 3 came from. */
    static final String NEX_APP_3_INDEX = "https://zyneonstudios.github.io/nexus-nex/zyndex/";

    /** The id of folders the user added that belong to no known launcher. */
    public static final String CUSTOM = "custom";

    /**
     * A launcher with its instances.
     *
     * @param id        {@code nexapp3}, {@code curseforge}, {@code modrinth}, {@code prism}, {@code multimc},
     *                  {@code technic}, {@code minecraft} or {@value #CUSTOM}
     * @param name      the name of the launcher
     * @param folder    where its instances are
     * @param added     {@code true} for a folder the user added
     * @param instances the instances
     */
    public record Launcher(String id, String name, String folder, boolean added, List<Found> instances) {
    }

    /**
     * The modpack an instance was installed from.
     *
     * @param source        {@code modrinth}, {@code curseforge} or {@code nex}
     * @param projectId     the project; for NEX App 3 instances of NEX the Zyndex 1 id, which is resolved through the
     *                      {@code legacyIds} of the NEX projects
     * @param versionId     the installed version (Modrinth, NEX) or file (CurseForge), {@code null} if only the version
     *                      number is known and the version has to be looked up
     * @param versionNumber the version as people read it, {@code null} if unknown
     * @param title         the name of the pack, {@code null} if unknown
     */
    public record Pack(String source, String projectId, String versionId, String versionNumber, String title) {
    }

    /**
     * An instance of another launcher.
     *
     * @param launcher      the id of its launcher
     * @param name          the name in that launcher
     * @param folder        the game directory
     * @param root          the folder of the instance in the launcher, it is moved; the game directory or its parent
     * @param minecraft     the Minecraft version, {@code null} if it couldn't be found out
     * @param loader        the mod loader
     * @param loaderVersion the version of the mod loader, {@code null} for the recommended one
     * @param icon          the icon as a {@code data:} or {@code https:} address, {@code null} without one
     * @param mods          how many mods it has
     * @param lastPlayed    when it was last played in milliseconds, {@code null} if unknown
     * @param pack          the modpack it was installed from, {@code null} if none
     * @param movable       {@code true} if it can be moved out of its launcher
     * @param imported      the instance it was imported into, {@code null} if it wasn't
     */
    public record Found(String launcher, String name, String folder, String root, String minecraft, ModLoader loader,
                        String loaderVersion, String icon, int mods, Long lastPlayed, Pack pack, boolean movable,
                        String imported) {

        /**
         * @param id the instance it was imported into, {@code null} if it wasn't
         * @return a copy with that value
         */
        Found withImported(String id) {
            return new Found(launcher, name, folder, root, minecraft, loader, loaderVersion, icon, mods, lastPlayed, pack, movable, id);
        }

        /**
         * @return a copy with the Minecraft version and mod loader worked out from the game directory where the
         * launcher didn't name them
         */
        Found completed() {
            if (minecraft != null && loader != null) return this;
            GameGuess.Guess guess = GameGuess.guess(Path.of(folder));
            String version = minecraft != null ? minecraft : guess.minecraft();
            ModLoader kind = loader != null ? loader : guess.loader() != null ? guess.loader() : ModLoader.VANILLA;
            String kindVersion = loaderVersion != null ? loaderVersion : kind == guess.loader() ? guess.loaderVersion() : null;
            return new Found(launcher, name, folder, root, version, kind, kind == ModLoader.VANILLA ? null : kindVersion, icon,
                    mods, lastPlayed, pack, movable, imported);
        }
    }

    /**
     * The result of reading one launcher.
     *
     * @param folder    where its instances are
     * @param instances the instances
     */
    record Scan(Path folder, List<Found> instances) {
    }

    /**
     * Not to be instantiated.
     */
    private LauncherImports() {
    }

    /**
     * @param added    the folders the user added
     * @param imported gives the instance a game directory was imported into, {@code null} if it wasn't
     * @param latest   gives the newest Minecraft version for {@code release} or {@code snapshot}, {@code null} if
     *                 unknown; for profiles of the Minecraft Launcher that follow the newest version
     * @return the launchers that have instances on this computer; the NEX App 3 is left out, its instances are taken
     * over by themselves ({@link #nexApp3(Function)})
     */
    public static List<Launcher> detect(List<String> added, Function<String, String> imported, Function<String, String> latest) {
        Path home = Path.of(System.getProperty("user.home"));
        Path data = dataFolder(home);
        List<Launcher> launchers = new ArrayList<>();
        add(launchers, "curseforge", "CurseForge", false, curseforge(home.resolve("curseforge").resolve("minecraft").resolve("Instances")), imported);
        add(launchers, "modrinth", "Modrinth App", false, modrinth(data.resolve("ModrinthApp")), imported);
        add(launchers, "prism", "Prism Launcher", false, multimc(data.resolve("PrismLauncher"), "prism"), imported);
        add(launchers, "multimc", "MultiMC", false, multimc(data.resolve("MultiMC"), "multimc"), imported);
        add(launchers, "technic", "Technic", false, technic(OperatingSystem.isWindows() ? data.resolve(".technic") : home.resolve(".technic")), imported);
        add(launchers, "minecraft", "Minecraft Launcher", false, minecraftLauncher(minecraftFolder(home, data), latest), imported);
        for (String folder : added) {
            Path path = Path.of(folder);
            Launcher found = addedFolder(path, latest);
            if (found != null) add(launchers, found.id(), found.name(), true, new Scan(path, found.instances()), imported);
        }
        return launchers;
    }

    /**
     * @param imported gives the instance a game directory was imported into, {@code null} if it wasn't
     * @return the NEX App 3 with its instances, {@code null} if it has none on this computer
     */
    public static Launcher nexApp3(Function<String, String> imported) {
        List<Launcher> launchers = new ArrayList<>();
        add(launchers, NEX_APP_3, "NEX App 3", false, nexApp3(nexApp3Directory(Path.of(System.getProperty("user.home")))), imported);
        return launchers.isEmpty() ? null : launchers.getFirst();
    }

    /**
     * @param launchers all launchers
     * @param folder    a game directory
     * @return the instance with that game directory, {@code null} if none has it
     */
    public static Found find(List<Launcher> launchers, String folder) {
        for (Launcher launcher : launchers) {
            for (Found found : launcher.instances()) {
                if (found.folder().equals(folder)) return found;
            }
        }
        return null;
    }

    /**
     * @param launchers receives the launcher if it has instances, with the values completed
     * @param id        the launcher id
     * @param name      the name of the launcher
     * @param added     {@code true} for a folder the user added
     * @param scan      its folder and instances, {@code null} if it isn't installed
     * @param imported  gives the instance a game directory was imported into
     */
    private static void add(List<Launcher> launchers, String id, String name, boolean added, Scan scan, Function<String, String> imported) {
        if (scan == null || scan.instances().isEmpty()) return;
        for (Launcher launcher : launchers) {
            if (launcher.folder().equals(scan.folder().toString())) return;
        }
        List<Found> instances = new ArrayList<>();
        for (Found found : scan.instances()) {
            instances.add(found.completed().withImported(imported.apply(found.folder())));
        }
        launchers.add(new Launcher(id, name, scan.folder().toString(), added, instances));
    }

    /**
     * Works out what a folder the user added contains: the folder of a launcher or game directories.
     *
     * @param folder the folder
     * @param latest gives the newest Minecraft version
     * @return the launcher, {@code null} if the folder has no instance
     */
    public static Launcher addedFolder(Path folder, Function<String, String> latest) {
        if (!Files.isDirectory(folder)) return null;
        String label = name(folder);
        List<Scan> scans = new ArrayList<>();
        List<String> ids = List.of("prism", "modrinth", "curseforge", "curseforge", "minecraft");
        scans.add(multimc(folder, "prism"));
        scans.add(modrinth(folder));
        scans.add(curseforge(folder));
        scans.add(curseforge(folder.resolve("Instances")));
        scans.add(minecraftLauncher(folder, latest));
        for (int index = 0; index < scans.size(); index++) {
            Scan scan = scans.get(index);
            if (scan != null && !scan.instances().isEmpty()) return new Launcher(ids.get(index), label, folder.toString(), true, scan.instances());
        }
        List<Found> games = new ArrayList<>();
        if (isGameDirectory(folder)) {
            games.add(custom(folder));
        } else {
            for (Path child : children(folder)) {
                if (isGameDirectory(child)) games.add(custom(child));
            }
        }
        return games.isEmpty() ? null : new Launcher(CUSTOM, label, folder.toString(), true, games);
    }

    /**
     * @param game a game directory of no known launcher
     * @return the instance, its values are worked out later
     */
    private static Found custom(Path game) {
        return new Found(CUSTOM, name(game), game.toString(), game.toString(), null, null, null, null, modCount(game), null, null, false, null);
    }

    /**
     * @param folder a folder
     * @return {@code true} if it looks like a game directory
     */
    private static boolean isGameDirectory(Path folder) {
        return Files.isDirectory(folder.resolve("mods")) || Files.isDirectory(folder.resolve("saves"))
                || Files.isRegularFile(folder.resolve("options.txt"));
    }

    /**
     * @param home the user's home folder
     * @return the folder programs keep their data in
     */
    private static Path dataFolder(Path home) {
        if (OperatingSystem.isWindows()) {
            String appData = System.getenv("APPDATA");
            return appData == null ? home.resolve("AppData").resolve("Roaming") : Path.of(appData);
        }
        if (OperatingSystem.isMacOS()) return home.resolve("Library").resolve("Application Support");
        String xdg = System.getenv("XDG_DATA_HOME");
        return xdg == null || xdg.isBlank() ? home.resolve(".local").resolve("share") : Path.of(xdg);
    }

    /**
     * @param home the user's home folder
     * @param data the data folder
     * @return the {@code .minecraft} folder of the Minecraft Launcher
     */
    private static Path minecraftFolder(Path home, Path data) {
        if (OperatingSystem.isWindows()) return data.resolve(".minecraft");
        if (OperatingSystem.isMacOS()) return data.resolve("minecraft");
        return home.resolve(".minecraft");
    }

    /**
     * @param home the user's home folder
     * @return the folder of the NEX App 3 with {@code data/settings.json}, as the NEX App 3 chose it on this system
     */
    public static Path nexApp3Directory(Path home) {
        Path base;
        if (OperatingSystem.isWindows()) {
            String local = System.getenv("LOCALAPPDATA");
            base = local == null || local.isBlank() ? home.resolve("AppData").resolve("Local") : Path.of(local);
        } else if (OperatingSystem.isMacOS()) {
            base = home.resolve("Library").resolve("Application Support");
        } else {
            base = home.resolve(".local").resolve("share");
        }
        return base.resolve("Zyneon").resolve("NEXUS App");
    }

    /**
     * @param app the folder of the NEX App 3
     * @return where it keeps its instances: {@code settings.minecraft.path} of its settings (the user could move the
     * folder), else its {@code instances} folder; {@code null} if the app was never used here
     */
    static Path nexApp3Instances(Path app) {
        JsonNode settings = readJson(app.resolve("data").resolve("settings.json"));
        if (settings == null && !Files.isDirectory(app.resolve("instances"))) return null;
        JsonNode minecraft = settings == null ? null : settings.path("settings").path("minecraft");
        String chosen = minecraft == null ? null : blankToNull(minecraft.path("path").asString(minecraft.path("defaultPath").asString("")));
        if (chosen != null) {
            try {
                return Path.of(chosen).toAbsolutePath().normalize();
            } catch (RuntimeException e) {
                LOGGER.warn("The instance folder of the NEX App 3 is invalid: " + e.getMessage());
            }
        }
        return app.resolve("instances");
    }

    /**
     * Reads the instances of the NEX App 3: every folder with a {@value #NEX_APP_3_INSTANCE}. Instances of the official
     * index name their Zyndex 1 id as pack, Modrinth packs their project and version number; both are looked up when
     * the instance is imported.
     *
     * @param app the folder of the NEX App 3
     * @return its instances, {@code null} if it isn't installed
     */
    static Scan nexApp3(Path app) {
        Path folder = nexApp3Instances(app);
        if (folder == null || !Files.isDirectory(folder)) return null;
        List<Found> found = new ArrayList<>();
        for (Path instance : children(folder)) {
            JsonNode json = readJson(instance.resolve(NEX_APP_3_INSTANCE));
            if (json == null) continue;
            JsonNode values = json.has("instance") ? json.path("instance") : json;
            JsonNode info = values.path("info");
            JsonNode meta = values.path("meta");
            JsonNode versions = values.path("versions");
            ModLoader loader = ModLoader.VANILLA;
            String loaderVersion = null;
            for (String name : List.of("fabric", "quilt", "forge", "neoforge")) {
                String version = blankToNull(versions.path(name).asString(""));
                if (version != null) {
                    loader = loader(name);
                    loaderVersion = version;
                }
            }
            String id = meta.path("id").asString("");
            String number = blankToNull(info.path("version").asString(""));
            String title = blankToNull(info.path("name").asString(""));
            Pack pack = null;
            if (meta.path("origin").asString("").startsWith(NEX_APP_3_INDEX) && !id.isBlank()) {
                pack = new Pack(ContentPlatforms.NEX, id, null, number, title);
            } else if (id.matches("modrinth-[A-Za-z0-9]{1,32}")) {
                pack = new Pack(ContentPlatforms.MODRINTH, id.substring("modrinth-".length()), null, number, title);
            }
            found.add(new Found(NEX_APP_3, title == null ? name(instance) : title, instance.toString(), instance.toString(),
                    blankToNull(versions.path("minecraft").asString("")), loader, loaderVersion,
                    httpsOrNull(values.path("resources").path("icon").asString("")), modCount(instance), null, pack, true, null));
        }
        return new Scan(folder, found);
    }

    /**
     * @param folder the {@code Instances} folder of CurseForge
     * @return its instances, {@code null} if the folder doesn't exist
     */
    static Scan curseforge(Path folder) {
        if (!Files.isDirectory(folder)) return null;
        List<Found> found = new ArrayList<>();
        for (Path instance : children(folder)) {
            JsonNode json = readJson(instance.resolve("minecraftinstance.json"));
            if (json == null) continue;
            String loaderName = json.path("baseModLoader").path("name").asString("");
            ModLoader loader = ModLoader.VANILLA;
            String loaderVersion = null;
            int dash = loaderName.indexOf('-');
            if (dash > 0) {
                loader = loader(loaderName.substring(0, dash));
                loaderVersion = loader == ModLoader.VANILLA ? null : loaderName.substring(dash + 1);
            }
            JsonNode modpack = json.path("installedModpack");
            Pack pack = null;
            if (modpack.path("addonID").asLong(0) > 0 && modpack.path("installedFile").path("id").asLong(0) > 0) {
                pack = new Pack(ContentPlatforms.CURSEFORGE, String.valueOf(modpack.path("addonID").asLong()),
                        String.valueOf(modpack.path("installedFile").path("id").asLong()),
                        blankToNull(modpack.path("installedFile").path("displayName").asString("")), blankToNull(modpack.path("name").asString("")));
            }
            String icon = iconFile(blankToNull(json.path("profileImagePath").asString("")));
            if (icon == null) icon = httpsOrNull(modpack.path("thumbnailUrl").asString(""));
            found.add(new Found("curseforge", json.path("name").asString(name(instance)), instance.toString(), instance.toString(),
                    blankToNull(json.path("gameVersion").asString("")), loader, loaderVersion, icon, modCount(instance),
                    isoTime(json.path("lastPlayed").asString("")), pack, true, null));
        }
        return new Scan(folder, found);
    }

    /**
     * Reads the profiles of the Modrinth App from its database, and from the {@code profile.json} of older versions.
     *
     * @param app the folder of the Modrinth App with {@code app.db} and {@code profiles}
     * @return its profiles, {@code null} if the app isn't installed
     */
    static Scan modrinth(Path app) {
        Path profiles = app.resolve("profiles");
        if (!Files.isDirectory(profiles)) return null;
        Path database = app.resolve("app.db");
        Map<String, ModrinthAppDatabase.Profile> rows = new HashMap<>();
        for (ModrinthAppDatabase.Profile profile : ModrinthAppDatabase.profiles(database)) {
            rows.put(profile.path(), profile);
        }
        List<Found> found = new ArrayList<>();
        for (Path instance : children(profiles)) {
            ModrinthAppDatabase.Profile row = rows.get(name(instance));
            if (row != null) {
                ModLoader loader = loader(row.loader() == null ? "" : row.loader());
                Pack pack = row.linkedProjectId() != null && row.linkedVersionId() != null
                        ? new Pack(ContentPlatforms.MODRINTH, row.linkedProjectId(), row.linkedVersionId(), null, null) : null;
                found.add(new Found("modrinth", row.name() == null ? name(instance) : row.name(), instance.toString(), instance.toString(),
                        row.gameVersion(), loader, loader == ModLoader.VANILLA ? null : row.loaderVersion(), iconFile(row.iconPath()),
                        modCount(instance), row.lastPlayed(), pack, true, null));
                continue;
            }
            JsonNode json = readJson(instance.resolve("profile.json"));
            if (json == null) {
                found.add(new Found("modrinth", name(instance), instance.toString(), instance.toString(), null, null, null, null,
                        modCount(instance), null, null, false, null));
                continue;
            }
            JsonNode meta = json.path("metadata");
            ModLoader loader = loader(meta.path("loader").asString("vanilla"));
            JsonNode linked = meta.path("linked_data");
            Pack pack = linked.hasNonNull("project_id") && linked.hasNonNull("version_id")
                    ? new Pack(ContentPlatforms.MODRINTH, linked.path("project_id").asString(), linked.path("version_id").asString(), null, null) : null;
            found.add(new Found("modrinth", meta.path("name").asString(name(instance)), instance.toString(), instance.toString(),
                    blankToNull(meta.path("game_version").asString("")), loader,
                    loader == ModLoader.VANILLA ? null : blankToNull(meta.path("loader_version").path("id").asString("")),
                    iconFile(blankToNull(meta.path("icon").asString(""))), modCount(instance), null, pack, false, null));
        }
        return new Scan(profiles, found);
    }

    /**
     * Reads the instances of Prism Launcher or MultiMC.
     *
     * @param app      the folder of the launcher with {@code instances} and {@code icons}
     * @param launcher {@code prism} or {@code multimc}
     * @return its instances, {@code null} if the launcher isn't installed
     */
    static Scan multimc(Path app, String launcher) {
        Path folder = app.resolve("instances");
        if (!Files.isDirectory(folder)) return null;
        List<Found> found = new ArrayList<>();
        for (Path instance : children(folder)) {
            Path config = instance.resolve("instance.cfg");
            JsonNode components = readJson(instance.resolve("mmc-pack.json"));
            if (!Files.isRegularFile(config) || components == null) continue;
            Map<String, String> settings = readConfig(config);
            String minecraft = null;
            ModLoader loader = ModLoader.VANILLA;
            String loaderVersion = null;
            for (JsonNode component : components.path("components")) {
                String uid = component.path("uid").asString("");
                String version = blankToNull(component.path("version").asString(""));
                ModLoader kind = switch (uid) {
                    case "net.fabricmc.fabric-loader" -> ModLoader.FABRIC;
                    case "org.quiltmc.quilt-loader" -> ModLoader.QUILT;
                    case "net.minecraftforge" -> ModLoader.FORGE;
                    case "net.neoforged" -> ModLoader.NEOFORGE;
                    default -> null;
                };
                if ("net.minecraft".equals(uid)) minecraft = version;
                if (kind != null) {
                    loader = kind;
                    loaderVersion = version;
                }
            }
            Path game = Files.isDirectory(instance.resolve(".minecraft")) ? instance.resolve(".minecraft") : instance.resolve("minecraft");
            found.add(new Found(launcher, settings.getOrDefault("name", name(instance)), game.toString(), instance.toString(), minecraft,
                    loader, loaderVersion, prismIcon(app, instance, settings.get("iconKey")), modCount(game),
                    millis(settings.get("lastLaunchTime")), managedPack(settings), true, null));
        }
        return new Scan(folder, found);
    }

    /**
     * @param app      the folder of the launcher
     * @param instance the folder of the instance
     * @param key      the icon key of the instance, may be {@code null}
     * @return the icon as a {@code data:} address, {@code null} for a built-in or missing icon
     */
    private static String prismIcon(Path app, Path instance, String key) {
        if (key == null || key.isBlank() || key.contains("/") || key.contains("\\")) return null;
        for (String extension : ICON_TYPES.keySet()) {
            String icon = iconFile(app.resolve("icons").resolve(key + "." + extension).toString());
            if (icon == null) icon = iconFile(instance.resolve(key + "." + extension).toString());
            if (icon != null) return icon;
        }
        return null;
    }

    /**
     * @param settings the values of an {@code instance.cfg}
     * @return the modpack the instance is managed by, {@code null} if none of Modrinth or CurseForge
     */
    private static Pack managedPack(Map<String, String> settings) {
        if (!"true".equalsIgnoreCase(settings.get("ManagedPack"))) return null;
        String project = blankToNull(settings.get("ManagedPackID"));
        String version = blankToNull(settings.get("ManagedPackVersionID"));
        String type = settings.getOrDefault("ManagedPackType", "");
        String source = "modrinth".equals(type) ? ContentPlatforms.MODRINTH : "flame".equals(type) ? ContentPlatforms.CURSEFORGE : null;
        if (project == null || version == null || source == null) return null;
        return new Pack(source, project, version, blankToNull(settings.get("ManagedPackVersionName")), blankToNull(settings.get("ManagedPackName")));
    }

    /**
     * @param technic the {@code .technic} folder
     * @return its packs, {@code null} if Technic isn't installed
     */
    static Scan technic(Path technic) {
        Path folder = technic.resolve("modpacks");
        if (!Files.isDirectory(folder)) return null;
        Map<String, String> names = new HashMap<>();
        JsonNode installed = readJson(technic.resolve("installedPacks"));
        if (installed != null) {
            for (Map.Entry<String, JsonNode> entry : installed.path("installedPacks").properties()) {
                String display = blankToNull(entry.getValue().path("displayName").asString(""));
                if (display != null) names.put(entry.getKey(), display);
            }
        }
        List<Found> found = new ArrayList<>();
        for (Path instance : children(folder)) {
            JsonNode version = readJson(instance.resolve("bin").resolve("version.json"));
            if (version == null && !isGameDirectory(instance)) continue;
            String minecraft = null;
            ModLoader loader = null;
            if (version != null) {
                minecraft = guessMinecraft(version.path("inheritsFrom").asString(version.path("id").asString("")));
                String text = Json.mapper().writeValueAsString(version).toLowerCase(Locale.ROOT);
                loader = text.contains("neoforge") ? ModLoader.NEOFORGE : text.contains("forge") ? ModLoader.FORGE
                        : text.contains("fabric") ? ModLoader.FABRIC : null;
            }
            String slug = name(instance);
            found.add(new Found("technic", names.getOrDefault(slug, slug), instance.toString(), instance.toString(), minecraft, loader,
                    null, iconFile(technic.resolve("assets").resolve("packs").resolve(slug).resolve("icon.png").toString()),
                    modCount(instance), null, null, false, null));
        }
        return new Scan(folder, found);
    }

    /**
     * Reads the profiles of the Minecraft Launcher. Profiles without their own game directory share the
     * {@code .minecraft} folder, it is listed once. Only profiles with their own folder can be moved.
     *
     * @param folder the {@code .minecraft} folder
     * @param latest gives the newest Minecraft version for {@code release} or {@code snapshot}
     * @return its profiles, {@code null} if the launcher isn't installed
     */
    static Scan minecraftLauncher(Path folder, Function<String, String> latest) {
        JsonNode json = readJson(folder.resolve("launcher_profiles.json"));
        if (json == null) return null;
        List<Found> found = new ArrayList<>();
        Set<String> folders = new LinkedHashSet<>();
        for (JsonNode profile : json.path("profiles")) {
            String versionId = profile.path("lastVersionId").asString("");
            String type = profile.path("type").asString("");
            if ("latest-release".equals(type) || "latest-release".equals(versionId)) versionId = nonNull(latest.apply("release"));
            if ("latest-snapshot".equals(type) || "latest-snapshot".equals(versionId)) versionId = nonNull(latest.apply("snapshot"));
            String gameDir = blankToNull(profile.path("gameDir").asString(""));
            Path game = gameDir == null ? folder : Path.of(gameDir);
            if (!Files.isDirectory(game) || !folders.add(game.toAbsolutePath().normalize().toString())) continue;
            String name = profile.path("name").asString("");
            if (name.isBlank()) name = "latest-snapshot".equals(type) ? "Latest snapshot" : "Latest release";
            String icon = profile.path("icon").asString("");
            Found entry = profileInstance(name, game, versionId);
            boolean own = gameDir != null && !game.toAbsolutePath().normalize().equals(folder.toAbsolutePath().normalize());
            found.add(new Found("minecraft", entry.name(), entry.folder(), entry.folder(), entry.minecraft(), entry.loader(),
                    entry.loaderVersion(), icon.startsWith("data:image/") && icon.length() < MAX_ICON * 2 ? icon : null,
                    modCount(game), isoTime(profile.path("lastUsed").asString("")), null, own, null));
            if (found.size() >= MAX_INSTANCES) break;
        }
        return new Scan(folder, found);
    }

    /**
     * @param name      the name of the profile
     * @param game      its game directory
     * @param versionId the version it starts, for example {@code 1.21.4} or {@code fabric-loader-0.16.9-1.21.4}
     * @return the instance
     */
    static Found profileInstance(String name, Path game, String versionId) {
        String folder = game.toString();
        Matcher fabric = LOADER_PROFILE.matcher(versionId);
        if (fabric.matches()) {
            return new Found("minecraft", name, folder, folder, fabric.group(3), loader(fabric.group(1)), fabric.group(2), null, 0, null, null, false, null);
        }
        Matcher neoforge = NEOFORGE_PROFILE.matcher(versionId);
        if (neoforge.matches()) {
            String minor = neoforge.group(2);
            String minecraft = "0".equals(minor) ? "1." + neoforge.group(1) : "1." + neoforge.group(1) + "." + minor;
            return new Found("minecraft", name, folder, folder, minecraft, ModLoader.NEOFORGE,
                    neoforge.group(1) + "." + minor + "." + neoforge.group(3), null, 0, null, null, false, null);
        }
        Matcher forge = FORGE_PROFILE.matcher(versionId);
        if (forge.matches()) {
            return new Found("minecraft", name, folder, folder, forge.group(1), ModLoader.FORGE, forge.group(2), null, 0, null, null, false, null);
        }
        String minecraft = guessMinecraft(versionId);
        return new Found("minecraft", name, folder, folder, minecraft, minecraft == null ? null : ModLoader.VANILLA, null, null, 0,
                null, null, false, null);
    }

    /**
     * @param name a mod loader name like {@code fabric} or {@code forge}
     * @return the mod loader, {@link ModLoader#VANILLA} if unknown
     */
    private static ModLoader loader(String name) {
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "fabric" -> ModLoader.FABRIC;
            case "quilt" -> ModLoader.QUILT;
            case "forge" -> ModLoader.FORGE;
            case "neoforge" -> ModLoader.NEOFORGE;
            default -> ModLoader.VANILLA;
        };
    }

    /**
     * @param text a text that may contain a Minecraft version
     * @return the first Minecraft version in it, {@code null} if it has none
     */
    private static String guessMinecraft(String text) {
        Matcher matcher = MINECRAFT.matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }

    /**
     * @param game a game directory
     * @return how many mods it has
     */
    private static int modCount(Path game) {
        Path mods = game.resolve("mods");
        if (!Files.isDirectory(mods)) return 0;
        int count = 0;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(mods, "*.jar")) {
            for (Path ignored : files) {
                count++;
            }
        } catch (IOException e) {
            return count;
        }
        return count;
    }

    /**
     * @param path a picture file, may be {@code null}
     * @return the picture as a {@code data:} address, {@code null} if it is missing, too large or no picture
     */
    static String iconFile(String path) {
        if (path == null) return null;
        try {
            Path file = Path.of(path);
            String fileName = name(file).toLowerCase(Locale.ROOT);
            int dot = fileName.lastIndexOf('.');
            String type = dot < 0 ? null : ICON_TYPES.get(fileName.substring(dot + 1));
            if (type == null || !Files.isRegularFile(file) || Files.size(file) > MAX_ICON) return null;
            return "data:" + type + ";base64," + Base64.getEncoder().encodeToString(Files.readAllBytes(file));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /**
     * @param url an address
     * @return the address if it is {@code https}, otherwise {@code null}
     */
    private static String httpsOrNull(String url) {
        return url != null && url.startsWith("https://") ? url : null;
    }

    /**
     * @param text milliseconds as text, may be {@code null}
     * @return the time, {@code null} if it is missing, broken or zero
     */
    private static Long millis(String text) {
        try {
            long value = text == null ? 0 : Long.parseLong(text.strip());
            return value > 0 ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * @param text an ISO time
     * @return the time in milliseconds, {@code null} if it is missing, broken or before the year 2000
     */
    private static Long isoTime(String text) {
        if (text == null || text.isBlank()) return null;
        try {
            long millis = Instant.parse(text.endsWith("Z") || text.contains("+") ? text : text + "Z").toEpochMilli();
            return millis < 946_684_800_000L ? null : millis;
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /**
     * @param folder a folder
     * @return its sub folders, at most {@link #MAX_INSTANCES}
     */
    private static List<Path> children(Path folder) {
        List<Path> children = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder)) {
            for (Path entry : entries) {
                if (Files.isDirectory(entry) && !name(entry).startsWith(".")) children.add(entry);
                if (children.size() >= MAX_INSTANCES) break;
            }
        } catch (IOException e) {
            LOGGER.debug("Couldn't read " + folder + ": " + e.getMessage());
        }
        children.sort(Path::compareTo);
        return children;
    }

    /**
     * @param file a JSON file
     * @return its content, {@code null} if it is missing, too large or broken
     */
    private static JsonNode readJson(Path file) {
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > MAX_FILE) return null;
            return Json.mapper().readTree(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Couldn't read " + file + ": " + e.getMessage());
            return null;
        }
    }

    /**
     * @param file an INI-like file with {@code key=value} lines
     * @return its values
     */
    private static Map<String, String> readConfig(Path file) {
        Map<String, String> values = new HashMap<>();
        try {
            if (Files.size(file) > MAX_FILE) return values;
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                int equals = line.indexOf('=');
                if (equals > 0) values.put(line.substring(0, equals).strip(), line.substring(equals + 1).strip());
            }
        } catch (IOException | RuntimeException e) {
            return values;
        }
        return values;
    }

    /**
     * @param path a path
     * @return the name of its last part
     */
    private static String name(Path path) {
        Path name = path.getFileName();
        return name == null ? path.toString() : name.toString();
    }

    /**
     * @param value a text
     * @return the text, {@code null} if it is blank
     */
    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    /**
     * @param value a text, may be {@code null}
     * @return the text, empty for {@code null}
     */
    private static String nonNull(String value) {
        return value == null ? "" : value;
    }
}

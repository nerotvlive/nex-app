package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.auth.AccountManager;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.InstanceChanges;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.InstanceRunner;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.InstanceSettings;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.StyleImageCache;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.local.StoredInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.local.ZyndexResourceJson;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResource;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceDependency;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceEnvironment;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceType;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.ZyndexResourceVersionType;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.resource.types.ZyndexModpack;
import com.zyneonstudios.apex.nexapp.ipc.IpcException;
import com.zyneonstudios.apex.nexapp.ipc.IpcRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.minecraft.GameVersion;
import com.zyneonstudios.apex.nexapp.minecraft.MinecraftSession;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import com.zyneonstudios.apex.nexapp.window.NativeFileDialog;
import io.avaje.webview.Webview;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The commands of the game instances: {@code instances.list}, {@code instances.get}, {@code instances.create},
 * {@code instances.delete}, {@code instances.versions}, {@code instances.loaderVersions}, {@code instances.settings},
 * {@code instances.setting}, {@code instances.choosePath}, {@code instances.resetPath}, {@code instances.launch}, {@code instances.restart},
 * {@code instances.stop}, {@code instances.games}, {@code instances.about}, {@code instances.saveAbout},
 * {@code instances.update},
 * {@code instances.chooseImage}, {@code instances.removeImage}, {@code instances.image}, {@code instances.pickImage},
 * {@code instances.useImage}, {@code instances.status} and
 * {@code instances.folder}.
 */
public final class InstanceCommands {

    /** The logger of the instance commands. */
    private static final Logger LOGGER = Logger.get("Instances");

    /** Not instantiable. */
    private InstanceCommands() {
    }

    /**
     * An instance as the frontend sees it: every value of {@link LocalInstance}, of the {@link ZyndexModpack} it
     * extends and of its {@link ZyndexResource}, so the frontend type mirrors the schema. {@code id} and {@code type}
     * are the same in the resource and the version.
     *
     * @param id                 the id, also the name of the game directory
     * @param version            the version of the instance
     * @param versionType        the release channel
     * @param type               the resource type, always {@link ZyndexResourceType#MOD_PACK}
     * @param downloadUrl        where the modpack can be downloaded, {@code null} for instances created in the app
     * @param publisher          who published this version, {@code null} if unknown
     * @param gameVersions       the Minecraft versions, the first one is played
     * @param dependencies       the dependencies and incompatibilities of this version
     * @param fileName           the name of the game directory
     * @param filePath           the path of the game directory
     * @param fileHash           the hash of the modpack file, {@code null} if unknown
     * @param fileHashAlgorithm  the algorithm of {@code fileHash}, {@code null} if unknown
     * @param fileSize           the size of the modpack file in bytes, {@code -1} if unknown
     * @param modLoaders         the mod loader ids, the first one is used
     * @param modLoaderVersions  the version requirements by mod loader id
     * @param archiveFormat      the archive or manifest format, {@code null} if unspecified
     * @param minimumJavaVersion the minimum Java major version, {@code null} if unspecified
     * @param autoUpdate         whether the modpack updates itself
     * @param editable           whether the instance may be edited
     * @param name               the name shown in the library
     * @param minecraftVersion   the Minecraft version
     * @param loader             the mod loader
     * @param loaderVersion      the version of the mod loader, {@code null} for the recommended one
     * @param directory          the game directory
     * @param created            when the instance was created, in milliseconds since the epoch
     * @param lastPlayed         when the instance was last started, {@code null} if never
     * @param installedVersion   the id of the installed game version it started with last time, {@code null} if never
     * @param settings           the settings that differ from the defaults
     * @param title              the title of the resource, the same as {@code name}
     * @param slug               the slug of the resource
     * @param origin             where the resource comes from, {@code local} for instances created in the app
     * @param owner              the owner, {@code null} if unknown
     * @param contributors       the contributors
     * @param hidden             whether the resource is hidden
     * @param summary            the short summary, {@code null} if none
     * @param description        the full description, {@code null} if none
     * @param categories         the categories with {@code title}, {@code id}, {@code slug} and {@code type}
     * @param additionalTags     the additional tags
     * @param environment        the supported environment, {@code null} if unspecified
     * @param style              the style with {@code backgroundUrl}, {@code iconUrl}, {@code logoUrl} and
     *                           {@code thumbnailUrl}, {@code null} if none
     * @param latestVersion      the latest version as stored, the values above come from it
     * @param versions           the release versions as stored
     * @param betaVersions       the beta versions as stored
     * @param alphaVersions      the alpha versions as stored
     * @param localStyle         the pictures the user chose in the app by kind ({@code icon}, {@code logo},
     *                           {@code thumbnail}, {@code background}), each with the time it was changed; they win
     *                           over the addresses in {@code style}, load them with {@code instances.image}
     */
    public record InstanceInfo(String id, String version, ZyndexResourceVersionType versionType, ZyndexResourceType type,
                               String downloadUrl, String publisher, String[] gameVersions,
                               ZyndexResourceDependency[] dependencies, String fileName, String filePath,
                               String fileHash, String fileHashAlgorithm, long fileSize, String[] modLoaders,
                               Map<String, String> modLoaderVersions, String archiveFormat, Integer minimumJavaVersion,
                               boolean autoUpdate, boolean editable, String name, String minecraftVersion,
                               ModLoader loader, String loaderVersion, String directory, long created, Long lastPlayed,
                               String installedVersion, ObjectNode settings, String title, String slug,
                               String origin, String owner, String[] contributors, boolean hidden, String summary,
                               String description, JsonNode categories, String[] additionalTags,
                               ZyndexResourceEnvironment environment, JsonNode style, JsonNode latestVersion,
                               JsonNode versions, JsonNode betaVersions, JsonNode alphaVersions,
                               Map<String, Long> localStyle) {
    }

    /**
     * The description of an instance as Markdown.
     *
     * @param source   where the text comes from: {@code file} (the {@code nexAbout.md} in the game directory),
     *                 {@code description} or {@code summary} (the metadata), {@code none} if there is no text
     * @param markdown the text, empty for {@code none}
     */
    public record AboutInfo(String source, String markdown) {
    }

    /**
     * A picture the user chose before the instance exists, for example in the instance creator.
     *
     * @param token   identifies the choice for {@code instances.useImage}
     * @param preview the picture as a {@code data:} address
     */
    public record PickedImage(String token, String preview) {
    }

    /** The most pictures that are remembered between {@code instances.pickImage} and {@code instances.useImage}. */
    private static final int MAX_PICKED_IMAGES = 16;

    /**
     * The pictures chosen with {@code instances.pickImage}, by token. The frontend only gets the token, so it can't
     * make the app copy a file the user didn't choose in the dialog.
     */
    private static final Map<String, Path> PICKED_IMAGES = new LinkedHashMap<>();

    /**
     * A Minecraft version that can be chosen for an instance.
     *
     * @param id   the version id, for example {@code 1.21.4}
     * @param type the type from the version manifest, for example {@code release} or {@code snapshot}
     */
    public record VersionInfo(String id, String type) {
    }

    /**
     * The versions of a mod loader for one Minecraft version.
     *
     * @param versions    the versions, newest first
     * @param recommended the version installed when none is chosen, {@code null} for Vanilla or if unknown
     */
    public record LoaderVersionsInfo(List<String> versions, String recommended) {
    }

    /**
     * The settings of all instances or of one instance.
     *
     * @param defaults    the default values of all instances
     * @param overrides   the values this instance changes, {@code null} when the default settings are asked for
     * @param path        the folder the user chose for new instances, {@code null} if none
     * @param defaultPath the folder used when the user chose none
     */
    public record SettingsInfo(ObjectNode defaults, ObjectNode overrides, String path, String defaultPath) {
    }

    /**
     * Registers the commands.
     *
     * @param router the router
     */
    static void register(IpcRouter router) {
        router.register("instances.list", _ -> list());
        router.register("instances.get", InstanceCommands::get);
        router.register("instances.create", InstanceCommands::create);
        router.register("instances.delete", InstanceCommands::delete);
        router.register("instances.versions", InstanceCommands::versions);
        router.register("instances.loaderVersions", InstanceCommands::loaderVersions);
        router.register("instances.settings", InstanceCommands::settings);
        router.register("instances.setting", InstanceCommands::setting);
        router.registerNative("instances.choosePath", InstanceCommands::choosePath);
        router.register("instances.resetPath", InstanceCommands::resetPath);
        router.register("instances.launch", InstanceCommands::launch);
        router.register("instances.restart", InstanceCommands::restart);
        router.register("instances.stop", InstanceCommands::stop);
        router.register("instances.games", _ -> games());
        router.register("instances.about", InstanceCommands::about);
        router.register("instances.saveAbout", InstanceCommands::saveAbout);
        router.register("instances.update", InstanceCommands::update);
        router.registerNative("instances.chooseImage", InstanceCommands::chooseImage);
        router.register("instances.removeImage", InstanceCommands::removeImage);
        router.register("instances.image", InstanceCommands::image);
        router.register("instances.cachedImage", InstanceCommands::cachedImage);
        router.register("instances.refreshImage", InstanceCommands::refreshImage);
        router.registerNative("instances.pickImage", _ -> pickImage());
        router.register("instances.useImage", InstanceCommands::useImage);
        router.register("instances.status", _ -> status());
        router.register("instances.folder", InstanceCommands::folder);
    }

    /**
     * @return the instances, newest first
     */
    private static List<InstanceInfo> list() {
        List<InstanceInfo> result = new ArrayList<>();
        for (LocalInstance instance : instances().list()) {
            if (!instances().isNew(instance.id())) {
                result.add(info(instance));
            }
        }
        return result;
    }

    /**
     * @param request the payload contains {@code id}
     * @return the instance
     * @throws IpcException with status {@code 404} if the instance doesn't exist
     */
    private static InstanceInfo get(IpcRequest request) {
        return info(require(request));
    }

    /**
     * Creates an instance. Nothing is downloaded yet, that happens on the first launch. Without a loader version the
     * recommended one is stored.
     *
     * @param request the payload contains {@code name}, {@code version}, {@code minecraftVersion}, {@code loader}
     *                and optionally {@code loaderVersion} and {@code owner}; without an owner the
     *                name of the active account is used, {@code Anonymous} if nobody is signed in
     * @return the new instance
     * @throws IpcException with status {@code 400} if a value is missing or invalid
     */
    private static InstanceInfo create(IpcRequest request) {
        String name = requireText(request, "name");
        String version = requireText(request, "version");
        String minecraftVersion = requireText(request, "minecraftVersion");
        ModLoader loader = loader(request);
        String loaderVersion = request.string("loaderVersion");
        if (loaderVersion != null && loaderVersion.isBlank()) {
            loaderVersion = null;
        }

        try {
            boolean known = false;
            for (GameVersion game : Main.getNEXApp().getMinecraftLauncher().compatibleVersions(loader)) {
                if (game.id().equals(minecraftVersion)) {
                    known = true;
                    break;
                }
            }
            if (!known) {
                throw IpcException.badRequest("Unknown Minecraft version for this loader");
            }
            if (loaderVersion == null && loader != ModLoader.VANILLA) {
                loaderVersion = recommendedLoaderVersion(loader, minecraftVersion);
            }
            String owner = request.string("owner");
            if (owner == null || owner.isBlank()) {
                owner = defaultOwner();
            }
            return info(instances().create(name, version, minecraftVersion, loader, loaderVersion, owner));
        } catch (IOException e) {
            LOGGER.error("Couldn't create the instance: " + e.getMessage());
            throw IpcException.internal("Couldn't create the instance");
        }
    }

    /**
     * @return the owner of a new instance: the name of the active account, {@link StoredInstance#ANONYMOUS_OWNER}
     * if nobody is signed in or the accounts aren't loaded yet
     */
    private static String defaultOwner() {
        AccountManager accounts = Main.getNEXApp().getAccountManager();
        AccountManager.AccountInfo active = accounts == null ? null : accounts.getActive();
        if (active == null || active.username() == null || active.username().isBlank()) {
            return StoredInstance.ANONYMOUS_OWNER;
        }
        return active.username();
    }

    /**
     * Looks up the loader version a new instance gets when none was chosen, so it is stored in the instance right
     * away. If the list can't be loaded (offline), the instance is created without one and gets it on its first start.
     *
     * @param loader           the mod loader
     * @param minecraftVersion the Minecraft version
     * @return the recommended loader version, {@code null} if it can't be loaded
     */
    private static String recommendedLoaderVersion(ModLoader loader, String minecraftVersion) {
        try {
            return Main.getNEXApp().getMinecraftLauncher().recommendedLoaderVersion(loader, minecraftVersion);
        } catch (IOException e) {
            LOGGER.warn("Couldn't look up the recommended " + loader + " version: " + e.getMessage());
            return null;
        }
    }

    /**
     * Deletes an instance with all its files.
     *
     * @param request the payload contains {@code id}
     * @return {@code null}
     * @throws IpcException with status {@code 404} if the instance doesn't exist
     */
    private static Object delete(IpcRequest request) {
        try {
            if (!instances().delete(request.string("id"))) {
                throw IpcException.notFound("Instance not found");
            }
            return null;
        } catch (IOException e) {
            LOGGER.error("Couldn't delete the instance: " + e.getMessage());
            throw IpcException.internal("Couldn't delete the instance");
        }
    }

    /**
     * @param request the payload contains {@code loader}
     * @return the Minecraft versions the loader supports, newest first
     * @throws IpcException with status {@code 503} if the version list can't be loaded
     */
    private static List<VersionInfo> versions(IpcRequest request) {
        ModLoader loader = loader(request);
        try {
            List<VersionInfo> versions = new ArrayList<>();
            for (GameVersion game : Main.getNEXApp().getMinecraftLauncher().compatibleVersions(loader)) {
                versions.add(new VersionInfo(game.id(), game.type()));
            }
            return versions;
        } catch (IOException e) {
            LOGGER.warn("Couldn't load the Minecraft versions: " + e.getMessage());
            throw IpcException.unavailable("Couldn't load the Minecraft versions");
        }
    }

    /**
     * @param request the payload contains {@code loader} and {@code minecraftVersion}
     * @return the versions of the mod loader for that Minecraft version, newest first, and the recommended one
     * @throws IpcException with status {@code 400} if the Minecraft version is missing and {@code 503} if the list
     *                      can't be loaded
     */
    private static LoaderVersionsInfo loaderVersions(IpcRequest request) {
        ModLoader loader = loader(request);
        String minecraftVersion = requireText(request, "minecraftVersion");
        if (loader == ModLoader.VANILLA) {
            return new LoaderVersionsInfo(List.of(), null);
        }
        try {
            List<String> versions = Main.getNEXApp().getMinecraftLauncher().loaderVersions(loader, minecraftVersion);
            String recommended = null;
            try {
                recommended = Main.getNEXApp().getMinecraftLauncher().recommendedLoaderVersion(loader, minecraftVersion);
            } catch (IOException e) {
                LOGGER.debug("No recommended " + loader + " version: " + e.getMessage());
            }
            return new LoaderVersionsInfo(versions, recommended);
        } catch (IOException e) {
            LOGGER.warn("Couldn't load the " + loader + " versions: " + e.getMessage());
            throw IpcException.unavailable("Couldn't load the loader versions");
        }
    }

    /**
     * @param request the payload may contain {@code id}, without it the default settings are meant
     * @return the settings
     * @throws IpcException with status {@code 404} if the instance doesn't exist
     */
    private static SettingsInfo settings(IpcRequest request) {
        return settingsInfo(optionalInstance(request));
    }

    /**
     * Changes one setting.
     *
     * @param request the payload contains {@code field} and {@code value} ({@code null} to use the default again),
     *                and {@code id} to change an instance instead of the defaults
     * @return the settings after the change
     * @throws IpcException with status {@code 400} if the field or value is invalid and {@code 404} if the instance
     *                      doesn't exist
     */
    private static SettingsInfo setting(IpcRequest request) {
        LocalInstance instance = optionalInstance(request);
        String field = request.string("field");
        JsonNode value = request.field("value");

        try {
            boolean saved;
            if (instance == null) {
                saved = defaults().setDefault(field, value);
            } else {
                saved = instances().setSetting(instance.id(), field, value);
            }
            if (!saved) {
                throw IpcException.internal("Couldn't save the setting");
            }
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        }
        return settingsInfo(instance);
    }

    /**
     * Lets the user choose the folder for new instances with the native folder dialog and saves it.
     *
     * @param request the request
     * @return the chosen folder, {@code null} if the dialog was cancelled
     * @throws IpcException with status {@code 503} if there is no folder dialog and {@code 422} if the folder
     *                      can't be written
     */
    private static Object choosePath(IpcRequest request) {
        NativeFileDialog.Options options = new NativeFileDialog.Options("Instances", null, List.of(), null, null);
        Webview window = Main.getNEXApp().getWindow().getWebview();

        NativeFileDialog.Result dialog = NativeFileDialog.folder(options, window);
        if (!dialog.available()) {
            throw IpcException.unavailable("Folder dialog unavailable");
        }
        if (dialog.cancelled()) {
            return null;
        }

        Path folder = dialog.path();
        if (!Files.isDirectory(folder) || !Files.isWritable(folder)) {
            throw IpcException.unprocessable("The folder can't be used");
        }
        if (!defaults().setPath(folder)) {
            throw IpcException.internal("Couldn't save the folder");
        }
        return folder.toAbsolutePath().normalize().toString();
    }

    /**
     * Uses the folder of the app for new instances again.
     *
     * @param request the request
     * @return {@code null}
     */
    private static Object resetPath(IpcRequest request) {
        if (!defaults().setPath(null)) {
            throw IpcException.internal("Couldn't save the folder");
        }
        return null;
    }

    /**
     * Starts an instance: checks the account, then installs Java, Minecraft and the mod loader if needed and starts
     * the game. Only the account check is done before the command returns, the rest runs in the background, see
     * {@code instances.status}.
     *
     * @param request the payload contains {@code id}, optionally {@code defaults} ({@code true} to start with the
     *                default settings instead of the ones of the instance) and {@code again} ({@code true} to start
     *                one more game of a running instance), {@code world} (a world folder to open) or {@code server}
     *                (a server address to join)
     * @return {@code null}
     * @throws IpcException with status {@code 401} if no account is signed in, {@code 404} if the instance doesn't
     *                      exist and {@code 409} if it is already starting or running, or with {@code again} if it
     *                      doesn't run
     */
    private static Object launch(IpcRequest request) {
        LocalInstance instance = require(request);
        if (instances().isInstalling(instance.id())) {
            throw IpcException.conflict("The instance is being installed");
        }
        InstanceRunner runner = Main.getNEXApp().getInstanceRunner();
        boolean defaults = request.bool("defaults", false);
        boolean again = request.bool("again", false);
        if (again ? !runner.isRunning(instance.id()) : runner.isActive(instance.id())) {
            throw IpcException.conflict(again ? "The instance is not running" : "The instance is already starting or running");
        }

        InstanceRunner.Join join = join(request, instance);
        if (again && join != InstanceRunner.Join.NONE) {
            throw IpcException.conflict("The instance is already running");
        }
        MinecraftSession session = session();
        try {
            if (again) {
                runner.startAgain(instance, session, defaults);
            } else {
                runner.start(instance, session, defaults, join);
            }
        } catch (IllegalStateException e) {
            throw IpcException.conflict(e.getMessage());
        }
        return null;
    }

    /**
     * Reads what a started game should join.
     *
     * @param request  the payload may contain {@code world}, the folder of a world in {@code saves}, or
     *                 {@code server}, a server address
     * @param instance the instance
     * @return what to join
     * @throws IpcException with status {@code 400} if the world doesn't exist or a value is not valid
     */
    private static InstanceRunner.Join join(IpcRequest request, LocalInstance instance) {
        String server = Objects.requireNonNullElse(request.string("server"), "").strip();
        String world = Objects.requireNonNullElse(request.string("world"), "").strip();
        if (!server.isEmpty()) {
            if (server.length() > 255 || !server.matches("[A-Za-z0-9.:\\[\\]_-]+")) {
                throw IpcException.badRequest("Invalid server address");
            }
            return new InstanceRunner.Join(null, server);
        }
        if (!world.isEmpty()) {
            if (world.contains("/") || world.contains("\\") || world.equals("..") || world.equals(".")
                    || !Files.isDirectory(instance.directory().resolve("saves").resolve(world))) {
                throw IpcException.badRequest("Unknown world");
            }
            return new InstanceRunner.Join(world, null);
        }
        return InstanceRunner.Join.NONE;
    }

    /**
     * Stops all games of an instance and starts it again, or starts it if it doesn't run.
     *
     * @param request the payload contains {@code id} and optionally {@code defaults}, see {@code instances.launch}
     * @return {@code null}
     * @throws IpcException with status {@code 401} if no account is signed in, {@code 404} if the instance doesn't
     *                      exist and {@code 409} if it is being installed
     */
    private static Object restart(IpcRequest request) {
        LocalInstance instance = require(request);
        if (instances().isInstalling(instance.id())) {
            throw IpcException.conflict("The instance is being installed");
        }
        MinecraftSession session = session();
        try {
            Main.getNEXApp().getInstanceRunner().restart(instance, session, request.bool("defaults", false));
        } catch (IllegalStateException e) {
            throw IpcException.conflict(e.getMessage());
        }
        return null;
    }

    /**
     * Stops one or all running games of an instance.
     *
     * @param request the payload contains {@code id} and optionally {@code game}, the number of one game from
     *                {@code instances.games}; without it all games are stopped
     * @return {@code null}
     * @throws IpcException with status {@code 404} if the instance doesn't exist and {@code 409} if no matching game
     *                      runs
     */
    private static Object stop(IpcRequest request) {
        LocalInstance instance = require(request);
        int game = request.integer("game", 0);
        if (!Main.getNEXApp().getInstanceRunner().stop(instance.id(), game > 0 ? game : null)) {
            throw IpcException.conflict("The instance is not running");
        }
        return null;
    }

    /**
     * Changes the metadata of an instance. The Minecraft version is checked against the versions the mod loader
     * supports, unless the list can't be loaded. A new {@code id} renames the game directory.
     *
     * @param request the payload contains {@code id} and {@code values}: the fields to change as described in
     *                {@link InstanceChanges}, and optionally {@code id} for a new id
     * @return the changed instance
     * @throws IpcException with status {@code 400} if a value is invalid, {@code 403} if the instance isn't editable and
     *                      the change is anything but making it editable again, {@code 404} if the instance doesn't exist
     *                      and {@code 409} if the id, the Minecraft version or the mod loader changes while it runs
     */
    private static InstanceInfo update(IpcRequest request) {
        LocalInstance instance = require(request);
        if (!(request.field("values") instanceof ObjectNode values)) {
            throw IpcException.badRequest("values must be an object");
        }
        ObjectNode changes = values.deepCopy();
        String newId = null;
        if (changes.has("id")) {
            newId = changes.path("id").asString("").strip();
            changes.remove("id");
            if (newId.equals(instance.id())) {
                newId = null;
            } else if (!LocalInstances.isId(newId)) {
                throw IpcException.badRequest("The id may only contain a-z, 0-9 and single hyphens");
            } else if (instances().get(newId) != null) {
                throw IpcException.badRequest("The id is already taken");
            }
        }

        boolean onlyEditable = changes.size() == 1 && changes.has("editable");
        if (!instance.editable() && (newId != null || !(changes.isEmpty() || onlyEditable))) {
            throw notEditable();
        }

        boolean gameChanges = changes.has("minecraftVersion") || changes.has("loader") || changes.has("loaderVersion");
        if ((newId != null || gameChanges) && Main.getNEXApp().getInstanceRunner().isActive(instance.id())) {
            throw IpcException.conflict("The instance is starting or running");
        }
        if (changes.has("minecraftVersion") || changes.has("loader")) {
            checkGameVersion(changes, instance);
        }

        try {
            LocalInstance updated = instance;
            if (!changes.isEmpty()) {
                updated = instances().update(instance.id(), changes);
            }
            if (newId != null && updated != null) {
                updated = instances().rename(updated.id(), newId);
            }
            if (updated == null) {
                throw IpcException.notFound("Instance not found");
            }
            return info(updated);
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        } catch (IOException e) {
            LOGGER.error("Couldn't change instance " + instance.id() + ": " + e.getMessage());
            throw IpcException.internal("Couldn't change the instance");
        }
    }

    /**
     * Checks that the Minecraft version of changed values is one the mod loader supports. If the list can't be loaded,
     * for example offline, the version is accepted.
     *
     * @param changes  the changes, with {@code minecraftVersion} and/or {@code loader}
     * @param instance the instance before the changes
     * @throws IpcException with status {@code 400} if the loader is unknown or doesn't support the version
     */
    private static void checkGameVersion(ObjectNode changes, LocalInstance instance) {
        String minecraftVersion = changes.has("minecraftVersion")
                ? changes.path("minecraftVersion").asString("").strip() : instance.minecraftVersion();
        ModLoader loader = instance.loader();
        if (changes.has("loader")) {
            try {
                loader = ModLoader.valueOf(changes.path("loader").asString("").toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw IpcException.badRequest("Unknown loader");
            }
        }
        try {
            for (GameVersion game : Main.getNEXApp().getMinecraftLauncher().compatibleVersions(loader)) {
                if (game.id().equals(minecraftVersion)) {
                    return;
                }
            }
        } catch (IOException e) {
            LOGGER.warn("Couldn't check the Minecraft version, it is accepted: " + e.getMessage());
            return;
        }
        throw IpcException.badRequest("Unknown Minecraft version for this loader");
    }

    /**
     * @param request the payload contains {@code id}
     * @return the instance
     * @throws IpcException with status {@code 403} if the instance isn't editable and {@code 404} if it doesn't exist
     */
    private static LocalInstance requireEditable(IpcRequest request) {
        LocalInstance instance = require(request);
        if (!instance.editable()) {
            throw notEditable();
        }
        return instance;
    }

    /**
     * @return the error for a change of an instance that is marked as not editable
     */
    private static IpcException notEditable() {
        return new IpcException(403, "The instance is not editable");
    }

    /**
     * Lets the user choose a picture for an instance with the native file dialog and copies it into the instance.
     *
     * @param request the payload contains {@code id} and {@code kind} ({@code icon}, {@code logo}, {@code thumbnail} or
     *                {@code background})
     * @return the changed instance, {@code null} if the dialog was cancelled
     * @throws IpcException with status {@code 400} if the kind or the file is invalid, {@code 403} if the instance
     *                      isn't editable, {@code 404} if it doesn't exist and {@code 503} if there is no file dialog
     */
    private static InstanceInfo chooseImage(IpcRequest request) {
        LocalInstance instance = requireEditable(request);
        String kind = request.string("kind");
        if (!LocalInstances.STYLE_KINDS.contains(kind)) {
            throw IpcException.badRequest("Unknown picture");
        }
        NativeFileDialog.Options options = new NativeFileDialog.Options("Picture", "Pictures",
                new ArrayList<>(LocalInstances.IMAGE_TYPES.keySet()), null, null);
        NativeFileDialog.Result dialog = NativeFileDialog.open(options, Main.getNEXApp().getWindow().getWebview());
        if (!dialog.available()) {
            throw IpcException.unavailable("File dialog unavailable");
        }
        if (dialog.cancelled()) {
            return null;
        }
        try {
            instances().setStyleImage(instance.id(), kind, dialog.path());
            return info(require(request));
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        } catch (IOException e) {
            LOGGER.error("Couldn't copy the picture: " + e.getMessage());
            throw IpcException.internal("Couldn't copy the picture");
        }
    }

    /**
     * Lets the user choose a picture with the native file dialog before an instance exists. The picture is only
     * remembered; {@code instances.useImage} copies it into an instance.
     *
     * @return the token and a preview of the picture, {@code null} if the dialog was cancelled
     * @throws IpcException with status {@code 400} if the file isn't a picture of an accepted type and size and
     *                      {@code 503} if there is no file dialog
     */
    private static PickedImage pickImage() {
        NativeFileDialog.Options options = new NativeFileDialog.Options("Picture", "Pictures",
                new ArrayList<>(LocalInstances.IMAGE_TYPES.keySet()), null, null);
        NativeFileDialog.Result dialog = NativeFileDialog.open(options, Main.getNEXApp().getWindow().getWebview());
        if (!dialog.available()) {
            throw IpcException.unavailable("File dialog unavailable");
        }
        if (dialog.cancelled()) {
            return null;
        }
        Path file = dialog.path();
        String type = LocalInstances.IMAGE_TYPES.get(LocalInstances.extension(file));
        try {
            if (type == null || !Files.isRegularFile(file) || Files.size(file) > LocalInstances.MAX_IMAGE_SIZE) {
                throw IpcException.badRequest("Only PNG, JPG, GIF and WebP pictures up to "
                        + (LocalInstances.MAX_IMAGE_SIZE / 1024 / 1024) + " MB are supported");
            }
            String preview = "data:" + type + ";base64," + Base64.getEncoder().encodeToString(Files.readAllBytes(file));
            String token = UUID.randomUUID().toString();
            synchronized (PICKED_IMAGES) {
                PICKED_IMAGES.put(token, file);
                while (PICKED_IMAGES.size() > MAX_PICKED_IMAGES) {
                    PICKED_IMAGES.remove(PICKED_IMAGES.keySet().iterator().next());
                }
            }
            return new PickedImage(token, preview);
        } catch (IOException e) {
            LOGGER.warn("Couldn't read the picture: " + e.getMessage());
            throw IpcException.badRequest("The picture can't be read");
        }
    }

    /**
     * Copies a picture chosen with {@code instances.pickImage} into an instance.
     *
     * @param request the payload contains {@code id}, {@code kind} and {@code token}
     * @return the changed instance
     * @throws IpcException with status {@code 400} if the kind or the token is unknown, {@code 403} if the instance
     *                      isn't editable and {@code 404} if it doesn't exist
     */
    private static InstanceInfo useImage(IpcRequest request) {
        LocalInstance instance = requireEditable(request);
        String kind = request.string("kind");
        if (!LocalInstances.STYLE_KINDS.contains(kind)) {
            throw IpcException.badRequest("Unknown picture");
        }
        Path file;
        synchronized (PICKED_IMAGES) {
            file = PICKED_IMAGES.remove(request.string("token"));
        }
        if (file == null) {
            throw IpcException.badRequest("Unknown picture token");
        }
        try {
            instances().setStyleImage(instance.id(), kind, file);
            return info(require(request));
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        } catch (IOException e) {
            LOGGER.error("Couldn't copy the picture: " + e.getMessage());
            throw IpcException.internal("Couldn't copy the picture");
        }
    }

    /**
     * Removes a picture the user chose in the app, the address in the metadata is used again.
     *
     * @param request the payload contains {@code id} and {@code kind}
     * @return the changed instance
     * @throws IpcException with status {@code 400} if the kind is unknown, {@code 403} if the instance isn't editable and
     *                      {@code 404} if it doesn't exist
     */
    private static InstanceInfo removeImage(IpcRequest request) {
        LocalInstance instance = requireEditable(request);
        String kind = request.string("kind");
        if (!LocalInstances.STYLE_KINDS.contains(kind)) {
            throw IpcException.badRequest("Unknown picture");
        }
        try {
            instances().removeStyleImage(instance.id(), kind);
            return info(instance);
        } catch (IOException e) {
            LOGGER.error("Couldn't remove the picture: " + e.getMessage());
            throw IpcException.internal("Couldn't remove the picture");
        }
    }

    /**
     * Loads a picture the user chose in the app as a {@code data:} address, which the page may show.
     *
     * @param request the payload contains {@code id} and {@code kind}
     * @return the picture as a {@code data:} address, {@code null} if the instance has no picture of that kind
     * @throws IpcException with status {@code 404} if the instance doesn't exist
     */
    private static String image(IpcRequest request) {
        LocalInstance instance = require(request);
        Path file = instances().styleImage(instance.id(), request.string("kind"));
        if (file == null) {
            return null;
        }
        try {
            if (Files.size(file) > LocalInstances.MAX_IMAGE_SIZE) {
                return null;
            }
            String type = LocalInstances.IMAGE_TYPES.get(LocalInstances.extension(file));
            return "data:" + type + ";base64," + Base64.getEncoder().encodeToString(Files.readAllBytes(file));
        } catch (IOException e) {
            LOGGER.warn("Couldn't read the picture: " + e.getMessage());
            return null;
        }
    }

    /**
     * @param request the payload contains {@code url}
     * @return the picture of that address from the cache as a {@code data:} address, {@code null} if it isn't cached
     * @throws IpcException with status {@code 400} if the address is missing or isn't a web address
     */
    private static String cachedImage(IpcRequest request) {
        return StyleImageCache.shared().cached(imageUrl(request));
    }

    /**
     * Loads a picture of the metadata of an instance from its address into the cache. A server that can't be reached
     * is no error: the picture of the cache, if there is one, stays.
     *
     * @param request the payload contains {@code url}
     * @return {@code changed}: {@code true} if the cache has a new picture, {@code image}: the cached picture as a
     * {@code data:} address or {@code null}
     * @throws IpcException with status {@code 400} if the address is missing or isn't a web address
     */
    private static StyleImageCache.Refresh refreshImage(IpcRequest request) {
        String url = imageUrl(request);
        try {
            return StyleImageCache.shared().refresh(url);
        } catch (IOException e) {
            LOGGER.debug("Couldn't refresh a picture: " + e.getMessage());
            return new StyleImageCache.Refresh(false, StyleImageCache.shared().cached(url));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new StyleImageCache.Refresh(false, null);
        }
    }

    /**
     * @param request the payload contains {@code url}
     * @return the address
     * @throws IpcException with status {@code 400} if it is missing or isn't a web address
     */
    private static String imageUrl(IpcRequest request) {
        String url = request.string("url");
        if (!StyleImageCache.cacheable(url)) {
            throw IpcException.badRequest("url has to be a web address");
        }
        return url;
    }

    /**
     * Writes the {@code nexAbout.md} of an instance, it is shown instead of the description of the metadata.
     *
     * @param request the payload contains {@code id} and {@code markdown}
     * @return the description as {@code instances.about} gives it now
     * @throws IpcException with status {@code 400} if the text is missing or too large, {@code 403} if the instance isn't
     *                      editable and {@code 404} if it doesn't exist
     */
    private static AboutInfo saveAbout(IpcRequest request) {
        LocalInstance instance = requireEditable(request);
        String markdown = request.string("markdown");
        if (markdown == null) {
            throw IpcException.badRequest("markdown is required");
        }
        try {
            instances().writeAbout(instance.id(), markdown);
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        } catch (IOException e) {
            LOGGER.error("Couldn't write the description file: " + e.getMessage());
            throw IpcException.internal("Couldn't write the description file");
        }
        return about(request);
    }

    /**
     * The description of an instance: its {@code nexAbout.md} if there is one, otherwise the description of its
     * metadata, otherwise the summary.
     *
     * @param request the payload contains {@code id}
     * @return the text and where it comes from
     * @throws IpcException with status {@code 404} if the instance doesn't exist
     */
    private static AboutInfo about(IpcRequest request) {
        LocalInstance instance = require(request);
        String file = instances().about(instance.id());
        if (file != null && !file.isBlank()) {
            return new AboutInfo("file", file);
        }
        ZyndexResource resource = instance.resource();
        if (resource.description() != null && !resource.description().isBlank()) {
            return new AboutInfo("description", resource.description());
        }
        if (resource.summary() != null && !resource.summary().isBlank()) {
            return new AboutInfo("summary", resource.summary());
        }
        return new AboutInfo("none", "");
    }

    /**
     * @return the numbers of the running games by instance id, ascending; instances without a running game are
     * missing
     */
    private static Map<String, List<Integer>> games() {
        return Main.getNEXApp().getInstanceRunner().games();
    }

    /**
     * @return the session of the signed in account, refreshed if needed
     * @throws IpcException with status {@code 401} if no account is signed in
     */
    private static MinecraftSession session() {
        MinecraftSession session = Main.getNEXApp().getAccountManager().getSessionOrReauthenticate();
        if (session == null) {
            throw new IpcException(401, "Sign in with a Minecraft account first");
        }
        return session;
    }

    /**
     * @return what the instances are doing by id: {@code PREPARING}, {@code RUNNING}, {@code FAILED} or
     * {@code UPDATING} (the modpack is updated or repaired), instances that do nothing are missing
     */
    private static Map<String, String> status() {
        Map<String, String> states = new java.util.TreeMap<>();
        Main.getNEXApp().getInstanceRunner().states().forEach((id, state) -> states.put(id, state.name()));
        for (String id : instances().updatingIds()) states.putIfAbsent(id, "UPDATING");
        return states;
    }

    /**
     * Opens a folder in the file manager.
     *
     * @param request the payload may contain {@code id} to open the game directory of an instance, without it the
     *                folder for new instances is opened
     * @return {@code null}
     * @throws IpcException with status {@code 404} if the instance doesn't exist and {@code 500} if the folder can't
     *                      be opened
     */
    private static Object folder(IpcRequest request) {
        LocalInstance instance = optionalInstance(request);
        Path folder;
        if (instance == null) {
            folder = defaults().root(Main.getAppDirectory().resolve("instances"));
        } else {
            folder = instance.directory();
        }
        try {
            Files.createDirectories(folder);
            OperatingSystem.openDirectory(folder);
        } catch (IOException e) {
            LOGGER.warn("Couldn't open " + folder + ": " + e.getMessage());
            throw IpcException.internal("Couldn't open the folder");
        }
        return null;
    }

    /**
     * @param instance the instance, {@code null} for the default settings
     * @return the settings as the frontend needs them
     */
    private static SettingsInfo settingsInfo(LocalInstance instance) {
        ObjectNode overrides = null;
        if (instance != null) {
            overrides = instance.settings();
        }
        String defaultPath = Main.getAppDirectory().resolve("instances").toString();
        return new SettingsInfo(defaults().defaults(), overrides, defaults().chosenPath(), defaultPath);
    }

    /**
     * @param instance an instance
     * @return the instance as the frontend sees it
     */
    static InstanceInfo info(LocalInstance instance) {
        URL downloadUrl = instance.downloadUrl();
        Path directory = instance.directory();
        ZyndexResource resource = instance.resource();
        ObjectNode json = ZyndexResourceJson.write(resource);
        return new InstanceInfo(instance.id(), instance.version(), instance.versionType(), instance.type(),
                downloadUrl == null ? null : downloadUrl.toString(), instance.publisher(), instance.gameVersions(),
                instance.dependencies(), instance.fileName(), instance.filePath(), instance.fileHash(),
                instance.fileHashAlgorithm(), instance.fileSize(), instance.modLoaders(), instance.modLoaderVersions(),
                instance.archiveFormat(), instance.minimumJavaVersion(), instance.autoUpdate(), instance.editable(),
                instance.name(), instance.minecraftVersion(), instance.loader(), instance.loaderVersion(),
                directory == null ? null : directory.toString(), instance.created(), instance.lastPlayed(),
                instance.installedVersion(), instance.settings(), resource.title(), resource.slug(), resource.origin(),
                resource.owner(), resource.contributors(), resource.hidden(), resource.summary(),
                resource.description(), json.get("categories"), resource.additionalTags(), resource.environment(),
                json.get("style"), json.get("latestVersion"), json.get("versions"), json.get("betaVersions"),
                json.get("alphaVersions"), LocalInstances.localStyle(directory));
    }

    /**
     * @return the instances of the application
     */
    private static LocalInstances instances() {
        return Main.getNEXApp().getInstances();
    }

    /**
     * @return the default settings of all instances
     */
    private static InstanceSettings defaults() {
        return Main.getNEXApp().getInstanceSettings();
    }

    /**
     * @param request the payload contains {@code id}
     * @return the instance
     * @throws IpcException with status {@code 404} if the instance doesn't exist
     */
    private static LocalInstance require(IpcRequest request) {
        LocalInstance instance = instances().get(request.string("id"));
        if (instance == null) {
            throw IpcException.notFound("Instance not found");
        }
        return instance;
    }

    /**
     * @param request the payload may contain {@code id}
     * @return the instance, {@code null} if the payload has no id
     * @throws IpcException with status {@code 404} if there is an id but no such instance
     */
    private static LocalInstance optionalInstance(IpcRequest request) {
        String id = request.string("id");
        if (id == null || id.isBlank()) {
            return null;
        }
        return require(request);
    }

    /**
     * @param request the request
     * @return the mod loader in the field {@code loader}, Vanilla if it is missing
     * @throws IpcException with status {@code 400} if the loader is unknown
     */
    private static ModLoader loader(IpcRequest request) {
        String loader = request.string("loader");
        if (loader == null || loader.isBlank()) {
            return ModLoader.VANILLA;
        }
        try {
            return ModLoader.valueOf(loader.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest("Unknown mod loader");
        }
    }

    /**
     * @param request the request
     * @param field   the name of the field
     * @return the stripped text of the field
     * @throws IpcException with status {@code 400} if the text is missing, too long or contains control characters
     */
    private static String requireText(IpcRequest request, String field) {
        String value = request.string(field);
        if (value == null || value.isBlank()) {
            throw IpcException.badRequest("Missing " + field);
        }
        value = value.strip();
        if (value.length() > LocalInstances.MAX_LENGTH || value.chars().anyMatch(Character::isISOControl)) {
            throw IpcException.badRequest("Invalid " + field);
        }
        return value;
    }
}

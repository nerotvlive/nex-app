package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.InstanceRunner;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.InstanceSettings;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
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
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The commands of the game instances: {@code instances.list}, {@code instances.get}, {@code instances.create},
 * {@code instances.delete}, {@code instances.versions}, {@code instances.settings}, {@code instances.setting},
 * {@code instances.choosePath}, {@code instances.resetPath}, {@code instances.launch}, {@code instances.restart},
 * {@code instances.stop}, {@code instances.status} and {@code instances.folder}.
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
                               JsonNode versions, JsonNode betaVersions, JsonNode alphaVersions) {
    }

    /**
     * A Minecraft version that can be chosen for an instance.
     *
     * @param id   the version id, for example {@code 1.21.4}
     * @param type the type from the version manifest, for example {@code release} or {@code snapshot}
     */
    public record VersionInfo(String id, String type) {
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
        router.register("instances.settings", InstanceCommands::settings);
        router.register("instances.setting", InstanceCommands::setting);
        router.registerNative("instances.choosePath", InstanceCommands::choosePath);
        router.register("instances.resetPath", InstanceCommands::resetPath);
        router.register("instances.launch", InstanceCommands::launch);
        router.register("instances.restart", InstanceCommands::restart);
        router.register("instances.stop", InstanceCommands::stop);
        router.register("instances.status", _ -> status());
        router.register("instances.folder", InstanceCommands::folder);
    }

    /**
     * @return the instances, newest first
     */
    private static List<InstanceInfo> list() {
        List<InstanceInfo> result = new ArrayList<>();
        for (LocalInstance instance : instances().list()) {
            result.add(info(instance));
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
     *                and optionally {@code loaderVersion}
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
            return info(instances().create(name, version, minecraftVersion, loader, loaderVersion));
        } catch (IOException e) {
            LOGGER.error("Couldn't create the instance: " + e.getMessage());
            throw IpcException.internal("Couldn't create the instance");
        }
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
     *                one more game of a running instance)
     * @return {@code null}
     * @throws IpcException with status {@code 401} if no account is signed in, {@code 404} if the instance doesn't
     *                      exist and {@code 409} if it is already starting or running, or with {@code again} if it
     *                      doesn't run
     */
    private static Object launch(IpcRequest request) {
        LocalInstance instance = require(request);
        InstanceRunner runner = Main.getNEXApp().getInstanceRunner();
        boolean defaults = request.bool("defaults", false);
        boolean again = request.bool("again", false);
        if (again ? !runner.isRunning(instance.id()) : runner.isActive(instance.id())) {
            throw IpcException.conflict(again ? "The instance is not running" : "The instance is already starting or running");
        }

        MinecraftSession session = session();
        try {
            if (again) {
                runner.startAgain(instance, session, defaults);
            } else {
                runner.start(instance, session, defaults);
            }
        } catch (IllegalStateException e) {
            throw IpcException.conflict(e.getMessage());
        }
        return null;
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
        MinecraftSession session = session();
        try {
            Main.getNEXApp().getInstanceRunner().restart(instance, session, request.bool("defaults", false));
        } catch (IllegalStateException e) {
            throw IpcException.conflict(e.getMessage());
        }
        return null;
    }

    /**
     * Stops all running games of an instance.
     *
     * @param request the payload contains {@code id}
     * @return {@code null}
     * @throws IpcException with status {@code 404} if the instance doesn't exist and {@code 409} if it doesn't run
     */
    private static Object stop(IpcRequest request) {
        LocalInstance instance = require(request);
        if (!Main.getNEXApp().getInstanceRunner().stop(instance.id())) {
            throw IpcException.conflict("The instance is not running");
        }
        return null;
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
     * @return what the instances are doing by id: {@code PREPARING}, {@code RUNNING} or {@code FAILED}, instances
     * that do nothing are missing
     */
    private static Map<String, InstanceRunner.State> status() {
        return Main.getNEXApp().getInstanceRunner().states();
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
                json.get("alphaVersions"));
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

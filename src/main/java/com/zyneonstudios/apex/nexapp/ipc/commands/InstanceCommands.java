package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.InstanceRunner;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.InstanceSettings;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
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
import java.lang.foreign.MemorySegment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The commands of the game instances: {@code instances.list}, {@code instances.get}, {@code instances.create},
 * {@code instances.delete}, {@code instances.versions}, {@code instances.settings}, {@code instances.setting},
 * {@code instances.choosePath}, {@code instances.resetPath}, {@code instances.launch}, {@code instances.status} and
 * {@code instances.folder}.
 */
public final class InstanceCommands {

    /** The logger of the instance commands. */
    private static final Logger LOGGER = Logger.get("Instances");

    /** Not instantiable. */
    private InstanceCommands() {
    }

    /**
     * An instance as the frontend sees it.
     *
     * @param id               the id
     * @param name             the name shown in the library
     * @param version          the version of the instance
     * @param minecraftVersion the Minecraft version
     * @param loader           the mod loader
     * @param loaderVersion    the version of the mod loader, {@code null} for the recommended one
     * @param created          when the instance was created, in milliseconds since the epoch
     * @param lastPlayed       when the instance was last started, {@code null} if never
     */
    public record InstanceInfo(String id, String name, String version, String minecraftVersion, ModLoader loader,
                               String loaderVersion, long created, Long lastPlayed) {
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
     * Creates an instance. Nothing is downloaded yet, that happens on the first launch.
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
            return info(instances().create(name, version, minecraftVersion, loader, loaderVersion));
        } catch (IOException e) {
            LOGGER.error("Couldn't create the instance: " + e.getMessage());
            throw IpcException.internal("Couldn't create the instance");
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
        MemorySegment owner = MemorySegment.NULL;
        if (window != null) {
            owner = window.nativeWindowPointer();
        }

        NativeFileDialog.Result dialog = NativeFileDialog.folder(options, owner);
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
     * @param request the payload contains {@code id}
     * @return {@code null}
     * @throws IpcException with status {@code 401} if no account is signed in, {@code 404} if the instance doesn't
     *                      exist and {@code 409} if it is already starting or running
     */
    private static Object launch(IpcRequest request) {
        LocalInstance instance = require(request);
        InstanceRunner runner = Main.getNEXApp().getInstanceRunner();
        if (runner.isActive(instance.id())) {
            throw IpcException.conflict("The instance is already starting or running");
        }

        MinecraftSession session = Main.getNEXApp().getAccountManager().getSessionOrReauthenticate();
        if (session == null) {
            throw new IpcException(401, "Sign in with a Minecraft account first");
        }
        try {
            runner.start(instance, session);
        } catch (IllegalStateException e) {
            throw IpcException.conflict(e.getMessage());
        }
        return null;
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
    private static InstanceInfo info(LocalInstance instance) {
        return new InstanceInfo(instance.id(), instance.name(), instance.version(), instance.minecraftVersion(),
                instance.loader(), instance.loaderVersion(), instance.created(), instance.lastPlayed());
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

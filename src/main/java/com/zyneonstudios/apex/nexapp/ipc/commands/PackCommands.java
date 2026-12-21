package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.downloads.DownloadManager;
import com.zyneonstudios.apex.nexapp.integrations.packs.BlockedFiles;
import com.zyneonstudios.apex.nexapp.integrations.packs.PackInstaller;
import com.zyneonstudios.apex.nexapp.integrations.packs.PackLink;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.ipc.IpcException;
import com.zyneonstudios.apex.nexapp.ipc.IpcRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * The commands for modpacks: {@code packs.install} installs a Modrinth or CurseForge modpack as a linked instance,
 * {@code packs.info} tells what an instance was installed from and {@code packs.resolveBlocked} takes over files the
 * user downloaded by hand.
 */
final class PackCommands {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("PackCommands");

    /**
     * Only static methods.
     */
    private PackCommands() {
    }

    /**
     * Registers the commands.
     *
     * @param router the router
     */
    static void register(IpcRouter router) {
        router.register("packs.install", PackCommands::install);
        router.register("packs.info", PackCommands::info);
        router.register("packs.resolveBlocked", PackCommands::resolveBlocked);
        router.register("packs.openDownloads", PackCommands::openDownloads);
    }

    /**
     * Installs a modpack; the call returns when the instance is ready.
     *
     * @param request the payload contains {@code source} ({@code modrinth} or {@code curseforge}), {@code projectId},
     *                {@code versionId} and optional {@code name}, {@code editable} and {@code autoUpdate}
     * @return the id of the new instance and the files the user has to download by hand
     * @throws IpcException with status {@code 400} for invalid values, {@code 409} if the project is no modpack or
     *                      can't be downloaded, {@code 410} if the install was cancelled and {@code 502} if it failed
     */
    private static PackInstaller.Result install(IpcRequest request) {
        String source = request.string("source");
        String projectId = id(request, "projectId");
        String versionId = id(request, "versionId");
        String name = request.string("name");
        if (name != null && name.length() > 64) throw IpcException.badRequest("The name is too long");
        PackInstaller.Options options = new PackInstaller.Options(name, optionalBool(request.field("editable")), optionalBool(request.field("autoUpdate")));
        PackInstaller installer = new PackInstaller(Main.getNEXApp().getInstances(), Main.getAppDirectory().resolve("cache").resolve("packs"));
        try {
            return switch (source == null ? "" : source) {
                case "modrinth" -> installer.installModrinth(projectId, versionId, options);
                case "curseforge" -> installer.installCurseforge(Long.parseLong(projectId), Long.parseLong(versionId), options);
                default -> throw IpcException.badRequest("Unknown platform");
            };
        } catch (NumberFormatException e) {
            throw IpcException.badRequest("Invalid id");
        } catch (IllegalStateException e) {
            throw IpcException.conflict(e.getMessage());
        } catch (DownloadManager.Cancelled e) {
            throw new IpcException(410, "The install was cancelled");
        } catch (IOException e) {
            LOGGER.warn("The modpack couldn't be installed: " + e.getMessage());
            throw new IpcException(502, "The modpack couldn't be installed");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw IpcException.internal("Interrupted");
        }
    }

    /**
     * @param request the payload contains the instance {@code id}
     * @return what the instance was installed from, {@code null} if it isn't linked
     */
    private static PackLink info(IpcRequest request) {
        return PackLink.read(instance(request).directory());
    }

    /**
     * Looks for the files the user downloaded by hand in the downloads folder.
     *
     * @param request the payload contains the instance {@code id}
     * @return the files that are still missing and the folder that was searched
     */
    private static Map<String, Object> resolveBlocked(IpcRequest request) {
        LocalInstance instance = instance(request);
        try {
            List<PackLink.Blocked> remaining = BlockedFiles.resolve(instance, BlockedFiles.downloadsFolder());
            return Map.of("remaining", remaining, "folder", BlockedFiles.downloadsFolder().toString());
        } catch (IOException e) {
            LOGGER.warn("Couldn't take over downloaded files: " + e.getMessage());
            throw IpcException.internal("Couldn't take over the files");
        }
    }

    /**
     * Opens the downloads folder of the user.
     *
     * @param request the request, without payload
     * @return {@code null}
     */
    private static Object openDownloads(IpcRequest request) {
        try {
            OperatingSystem.openDirectory(BlockedFiles.downloadsFolder());
        } catch (IOException e) {
            throw IpcException.internal("Couldn't open the folder");
        }
        return null;
    }

    /**
     * @param request the payload contains {@code id}
     * @return the instance
     * @throws IpcException with status {@code 404} if it doesn't exist
     */
    private static LocalInstance instance(IpcRequest request) {
        LocalInstance instance = Main.getNEXApp().getInstances().get(request.string("id"));
        if (instance == null) throw IpcException.notFound("Instance not found");
        return instance;
    }

    /**
     * @param request the request
     * @param field   a field with a project, version or file id
     * @return the id
     * @throws IpcException with status {@code 400} if it isn't a plain id
     */
    private static String id(IpcRequest request, String field) {
        String value = request.string(field);
        if (value == null || !value.matches("[A-Za-z0-9]{1,32}")) throw IpcException.badRequest("Invalid " + field);
        return value;
    }

    /**
     * @param node a JSON value, may be missing
     * @return the boolean, {@code null} if it is missing or no boolean
     */
    private static Boolean optionalBool(JsonNode node) {
        if (node == null || !node.isBoolean()) return null;
        return node.asBoolean();
    }
}

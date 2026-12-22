package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.downloads.DownloadManager;
import com.zyneonstudios.apex.nexapp.integrations.content.ContentPlatforms;
import com.zyneonstudios.apex.nexapp.integrations.imports.ImportRegistry;
import com.zyneonstudios.apex.nexapp.integrations.imports.LauncherImporter;
import com.zyneonstudios.apex.nexapp.integrations.imports.LauncherImports;
import com.zyneonstudios.apex.nexapp.integrations.packs.BlockedFiles;
import com.zyneonstudios.apex.nexapp.integrations.packs.PackExporter;
import com.zyneonstudios.apex.nexapp.integrations.packs.PendingPacks;
import com.zyneonstudios.apex.nexapp.integrations.packs.PackInstaller;
import com.zyneonstudios.apex.nexapp.integrations.packs.PackLink;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.ipc.IpcException;
import com.zyneonstudios.apex.nexapp.ipc.IpcRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import com.zyneonstudios.apex.nexapp.minecraft.VersionManifest;
import com.zyneonstudios.apex.nexapp.window.NativeFileDialog;
import com.zyneonstudios.apex.nexapp.window.WebviewWindow;
import com.zyneonstudios.apex.nexapp.utils.Json;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * The commands for modpacks: {@code packs.install} installs a Modrinth or CurseForge modpack as a linked instance,
 * {@code packs.info} tells what an instance was installed from, {@code packs.resolveBlocked} takes over files the
 * user downloaded by hand, {@code packs.check} looks for a newer version, {@code packs.update} installs one,
 * {@code packs.mode} chooses how updates are installed and {@code packs.repair} downloads the files of an instance
 * again, {@code packs.import} imports a {@code .mrpack}, CurseForge zip or {@code .nexpack} file (files the app was
 * opened with via {@code packs.pendingFiles} and {@code packs.importFile}) and
 * {@code packs.export} writes an instance as one ({@code packs.exportEntries} lists a folder for the export dialog). {@code imports.launchers} lists the instances of other launchers,
 * {@code imports.launcher} imports one of them as a copy, moved or linked, {@code imports.addFolder} and
 * {@code imports.removeFolder} change the folders the user added. Linked instances are checked in the background every half hour; instances in the mode
 * {@link PackLink#MODE_BACKGROUND} are updated right away.
 */
final class PackCommands {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("PackCommands");

    /** The most files and folders an export takes by name. */
    private static final int MAX_INCLUDE = 20000;

    /** How long a check result counts as fresh, in milliseconds. */
    private static final long CHECK_INTERVAL = 10L * 60 * 1000;

    /** How long the background check waits between rounds, in milliseconds. */
    private static final long BACKGROUND_INTERVAL = 30L * 60 * 1000;

    /** How long the background check waits after the start of the app, in milliseconds. */
    private static final long BACKGROUND_DELAY = 60L * 1000;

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
        router.register("packs.check", PackCommands::check);
        router.register("packs.update", PackCommands::update);
        router.register("packs.mode", PackCommands::mode);
        router.register("packs.repair", PackCommands::repair);
        router.register("packs.import", PackCommands::importPack);
        router.register("packs.export", PackCommands::exportPack);
        router.register("packs.exportEntries", PackCommands::exportEntries);
        router.register("packs.pendingFiles", _ -> PendingPacks.take().stream().map(file -> Map.of("path", file.toString(),
                "name", file.getFileName().toString())).toList());
        router.register("packs.importFile", PackCommands::importFile);
        router.register("imports.launchers", _ -> launchers());
        router.register("imports.addFolder", PackCommands::addImportFolder);
        router.register("imports.removeFolder", PackCommands::removeImportFolder);
        router.register("imports.launcher", PackCommands::importLauncher);
        Thread.ofVirtual().name("pack-updates").start(PackCommands::checkInBackground);
    }

    /**
     * @return a pack installer for the instances of the app
     */
    private static PackInstaller installer() {
        return new PackInstaller(Main.getNEXApp().getInstances(), Main.getAppDirectory().resolve("cache").resolve("packs"),
                Main.getNEXApp().getInstanceSettings(), ContentCommands.manager(), PackCommands::reportOwnMods);
    }

    /**
     * Tells the user in the notifications what an update did with the mods they added to the instance.
     *
     * @param mods the changed, switched off and unknown mods
     */
    private static void reportOwnMods(PackInstaller.OwnMods mods) {
        LocalInstance instance = Main.getNEXApp().getInstances().get(mods.instanceId());
        ObjectNode params = Json.object()
                .put("instance", instance == null ? mods.instanceId() : instance.name())
                .put("version", instance == null ? "" : instance.minecraftVersion())
                .put("updated", String.join(", ", mods.updated()))
                .put("disabled", String.join(", ", mods.disabled()))
                .put("unknown", String.join(", ", mods.unknown()));
        Main.getNEXApp().getNotifications().notice(mods.disabled().isEmpty() && mods.unknown().isEmpty() ? "announcements" : "warnings", "ownMods", params);
    }

    /**
     * Checks all linked instances with automatic updates regularly, as long as the app runs.
     */
    private static void checkInBackground() {
        try {
            Thread.sleep(BACKGROUND_DELAY);
            while (true) {
                for (LocalInstance instance : Main.getNEXApp().getInstances().list()) {
                    if (instance.autoUpdate() && PackLink.read(instance.directory()) != null) {
                        checkQuietly(instance, false);
                    }
                }
                Thread.sleep(BACKGROUND_INTERVAL);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            LOGGER.warn("The background check for pack updates stopped: " + e.getMessage());
        }
    }

    /**
     * Looks for a newer version of a pack and installs it right away in the mode {@link PackLink#MODE_BACKGROUND}.
     *
     * @param instance the instance
     * @param force    {@code true} to check even if the last check is fresh
     * @return the link after the check, {@code null} if the instance isn't linked
     */
    private static PackLink checkQuietly(LocalInstance instance, boolean force) {
        PackLink link = PackLink.read(instance.directory());
        if (link == null) return null;
        boolean fresh = link.update() != null && System.currentTimeMillis() - link.update().checked() < CHECK_INTERVAL;
        if (!force && fresh) return link;
        try {
            link = installer().checkUpdate(instance.id());
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Couldn't check " + instance.id() + " for pack updates: " + e.getMessage());
            return link;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return link;
        }
        if (link != null && link.update() != null && instance.autoUpdate() && PackLink.MODE_BACKGROUND.equals(link.mode())
                && !Main.getNEXApp().getInstanceRunner().isActive(instance.id())) {
            String versionId = link.update().versionId();
            Thread.ofVirtual().name("pack-update-" + instance.id()).start(() -> {
                try {
                    installer().update(instance.id(), versionId);
                } catch (IOException | RuntimeException e) {
                    LOGGER.warn("The background update of " + instance.id() + " failed: " + e.getMessage());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        return link;
    }

    /**
     * Looks for a newer version of the pack of an instance.
     *
     * @param request the payload contains the instance {@code id} and optionally {@code force} ({@code true} to ask
     *                the platform even if the last check is less than ten minutes old)
     * @return the link with the found update, {@code null} if the instance isn't linked
     */
    private static PackLink check(IpcRequest request) {
        return checkQuietly(instance(request), request.bool("force", false));
    }

    /**
     * Installs another version of the pack of an instance; the call returns when it is done.
     *
     * @param request the payload contains the instance {@code id} and optionally {@code versionId}, the found update
     *                without it
     * @return the instance and the files the user has to download by hand
     * @throws IpcException with status {@code 409} if the instance runs, isn't linked or has no update, {@code 410}
     *                      if the update was cancelled and {@code 502} if it failed
     */
    private static PackInstaller.Result update(IpcRequest request) {
        LocalInstance instance = instance(request);
        if (Main.getNEXApp().getInstanceRunner().isActive(instance.id())) throw IpcException.conflict("The instance is running");
        String versionId = request.string("versionId");
        PackLink link = PackLink.read(instance.directory());
        if (versionId == null) {
            if (link == null || link.update() == null) throw IpcException.conflict("There is no update");
            versionId = link.update().versionId();
        } else {
            versionId = id(request, "versionId", link == null ? null : link.source());
        }
        try {
            return installer().update(instance.id(), versionId);
        } catch (IllegalStateException e) {
            throw IpcException.conflict(e.getMessage());
        } catch (DownloadManager.Cancelled e) {
            throw new IpcException(410, "The update was cancelled");
        } catch (IOException e) {
            LOGGER.warn("The modpack couldn't be updated: " + e.getMessage());
            throw new IpcException(502, "The modpack couldn't be updated");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw IpcException.internal("Interrupted");
        }
    }

    /**
     * Chooses how updates of the pack of an instance are installed.
     *
     * @param request the payload contains the instance {@code id} and {@code mode}: {@code start}, {@code ask} or
     *                {@code background}
     * @return the changed link
     * @throws IpcException with status {@code 400} for an unknown mode and {@code 409} if the instance isn't linked
     */
    private static PackLink mode(IpcRequest request) {
        LocalInstance instance = instance(request);
        String mode = request.string("mode");
        if (!List.of(PackLink.MODE_START, PackLink.MODE_ASK, PackLink.MODE_BACKGROUND).contains(mode)) {
            throw IpcException.badRequest("Unknown mode");
        }
        PackLink link = PackLink.read(instance.directory());
        if (link == null) throw IpcException.conflict("The instance isn't linked to a pack");
        PackLink changed = link.withMode(mode);
        try {
            changed.write(instance.directory());
        } catch (IOException e) {
            throw IpcException.internal("Couldn't save the mode");
        }
        return changed;
    }

    /**
     * Repairs an instance: the files of its pack are downloaded again where they are missing or broken, then the game
     * is installed again in the background. The call returns when the pack files are done.
     *
     * @param request the payload contains the instance {@code id}
     * @return the files the user has to download by hand, empty for instances without a pack
     * @throws IpcException with status {@code 409} if the instance is starting, running or being installed, {@code 410}
     *                      if the repair was cancelled and {@code 502} if it failed
     */
    private static List<PackLink.Blocked> repair(IpcRequest request) {
        LocalInstance instance = instance(request);
        if (Main.getNEXApp().getInstanceRunner().isActive(instance.id())) throw IpcException.conflict("The instance is running");
        List<PackLink.Blocked> blocked = List.of();
        try {
            PackInstaller.Result result = installer().repair(instance.id());
            if (result != null) blocked = result.blocked();
            Main.getNEXApp().getInstanceRunner().reinstall(instance);
        } catch (IllegalStateException e) {
            throw IpcException.conflict(e.getMessage());
        } catch (DownloadManager.Cancelled e) {
            throw new IpcException(410, "The repair was cancelled");
        } catch (IOException e) {
            LOGGER.warn("The instance couldn't be repaired: " + e.getMessage());
            throw new IpcException(502, "The instance couldn't be repaired");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw IpcException.internal("Interrupted");
        }
        return blocked;
    }

    /**
     * Installs a modpack; the call returns when the instance is ready.
     *
     * @param request the payload contains {@code source} ({@code modrinth}, {@code curseforge}, {@code nex} or an added index), {@code projectId},
     *                {@code versionId} and optional {@code name}, {@code editable} and {@code autoUpdate}
     * @return the id of the new instance and the files the user has to download by hand
     * @throws IpcException with status {@code 400} for invalid values, {@code 409} if the project is no modpack or
     *                      can't be downloaded, {@code 410} if the install was cancelled and {@code 502} if it failed
     */
    private static PackInstaller.Result install(IpcRequest request) {
        String source = request.string("source");
        String projectId = id(request, "projectId", source);
        String versionId = id(request, "versionId", source);
        String name = request.string("name");
        if (name != null && name.length() > 64) throw IpcException.badRequest("The name is too long");
        PackInstaller.Options options = new PackInstaller.Options(name, optionalBool(request.field("editable")), optionalBool(request.field("autoUpdate")));
        PackInstaller installer = installer();
        try {
            return switch (source == null ? "" : source) {
                case "modrinth" -> installer.installModrinth(projectId, versionId, options);
                case "curseforge" -> installer.installCurseforge(Long.parseLong(projectId), Long.parseLong(versionId), options);
                default -> {
                    if (!ContentPlatforms.isZyndex(source)) throw IpcException.badRequest("Unknown platform");
                    yield installer.installZyndex(source, projectId, versionId, options);
                }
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
     * Lets the user choose a modpack file and imports it as a new instance.
     *
     * @param request the payload may contain {@code name}, {@code editable} and {@code autoUpdate}
     * @return the new instance and the files the user has to download by hand, {@code null} if the dialog was cancelled
     * @throws IpcException with status {@code 422} if the file is no modpack, {@code 410} if the import was cancelled
     */
    private static PackInstaller.Result importPack(IpcRequest request) {
        WebviewWindow window = request.window() == null ? Main.getNEXApp().getWindow() : request.window();
        NativeFileDialog.Options dialog = new NativeFileDialog.Options("Import modpack", "Modpacks", List.of("mrpack", "zip", "nexpack"), null, null);
        List<Path> chosen = NativeFileDialog.openMany(dialog, window.getWebview());
        if (chosen == null) throw IpcException.unavailable("File dialog unavailable");
        if (chosen.isEmpty()) return null;
        PackInstaller.Options options = new PackInstaller.Options(request.string("name"), optionalBool(request.field("editable")), optionalBool(request.field("autoUpdate")));
        try {
            return installer().importArchive(chosen.getFirst(), options);
        } catch (IllegalStateException e) {
            throw IpcException.conflict(e.getMessage());
        } catch (DownloadManager.Cancelled e) {
            throw new IpcException(410, "The import was cancelled");
        } catch (IOException e) {
            LOGGER.warn("The modpack couldn't be imported: " + e.getMessage());
            throw new IpcException(422, "The modpack couldn't be imported");
        }
    }

    /**
     * Imports a modpack file the app was opened with, see {@code packs.pendingFiles}.
     *
     * @param request the payload contains the {@code path} as {@code packs.pendingFiles} gave it
     * @return the new instance and the files the user has to download by hand
     * @throws IpcException with status {@code 403} if the file wasn't handed out, {@code 422} if it is no modpack
     */
    private static PackInstaller.Result importFile(IpcRequest request) {
        Path file = Path.of(String.valueOf(request.string("path")));
        if (!PendingPacks.claim(file)) throw new IpcException(403, "The file wasn't opened with the app");
        try {
            return installer().importArchive(file, new PackInstaller.Options(null, null, null));
        } catch (DownloadManager.Cancelled e) {
            throw new IpcException(410, "The import was cancelled");
        } catch (IOException | IllegalStateException e) {
            LOGGER.warn("The modpack " + file.getFileName() + " couldn't be imported: " + e.getMessage());
            throw new IpcException(422, "The modpack couldn't be imported");
        }
    }

    /**
     * Lets the user choose where to save an instance as a modpack file and writes it.
     *
     * @param request the payload contains the instance {@code id}, the {@code format} ({@code mrpack},
     *                {@code curseforge} or {@code nexpack}) and optionally {@code include}, the names of the top level
     *                files and folders to put into the pack
     * @return what was written, {@code null} if the dialog was cancelled
     */
    private static PackExporter.Result exportPack(IpcRequest request) {
        LocalInstance instance = instance(request);
        PackExporter.Format format = PackExporter.Format.of(request.string("format"));
        if (format == null) throw IpcException.badRequest("Unknown format");
        String name = instance.name().replaceAll("[^A-Za-z0-9 ._-]", "").strip();
        if (name.isBlank()) name = instance.id();
        String version = instance.version() == null ? "" : "-" + instance.version().replaceAll("[^A-Za-z0-9._-]", "");
        WebviewWindow window = request.window() == null ? Main.getNEXApp().getWindow() : request.window();
        NativeFileDialog.Options options = new NativeFileDialog.Options("Export modpack", "Modpack",
                List.of(format.extension().substring(1)), null, name + version + format.extension());
        NativeFileDialog.Result dialog = NativeFileDialog.save(options, window.getWebview());
        if (!dialog.available()) throw IpcException.unavailable("File dialog unavailable");
        if (dialog.cancelled()) return null;
        Path target = dialog.path();
        if (!target.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(format.extension())) {
            target = target.resolveSibling(target.getFileName() + format.extension());
        }
        try {
            return new PackExporter(ContentCommands.manager().cache()).export(instance, loaderVersion(instance), format, target,
                    include(request.field("include")));
        } catch (IOException e) {
            LOGGER.warn("The modpack couldn't be exported: " + e.getMessage());
            throw IpcException.internal("The modpack couldn't be exported");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw IpcException.internal("Interrupted");
        }
    }

    /** Remembers the imports, created on first use. */
    private static volatile ImportRegistry registry;

    /**
     * @return the import list in {@code <app>/imports.json}
     */
    static ImportRegistry registry() {
        ImportRegistry current = registry;
        if (current == null) {
            synchronized (PackCommands.class) {
                current = registry;
                if (current == null) {
                    current = new ImportRegistry(Main.getAppDirectory().resolve("imports.json"));
                    registry = current;
                }
            }
        }
        return current;
    }

    /**
     * @return the other launchers with their instances; an instance whose import was deleted counts as not imported
     */
    static List<LauncherImports.Launcher> launchers() {
        ImportRegistry imports = registry();
        Map<String, String> latest = new java.util.HashMap<>();
        try {
            VersionManifest manifest = Main.getNEXApp().getMinecraftLauncher().versions();
            latest.put("release", manifest.latestRelease());
            latest.put("snapshot", manifest.latestSnapshot());
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("The newest Minecraft versions are unknown: " + e.getMessage());
        }
        return LauncherImports.detect(imports.folders(), folder -> {
            String id = imports.imported(folder);
            return id != null && Main.getNEXApp().getInstances().get(id) != null ? id : null;
        }, latest::get);
    }

    /**
     * Imports an instance of another launcher. Only instances {@code imports.launchers} lists are accepted; all
     * values come from the launcher.
     *
     * @param request the payload contains the game directory {@code folder} and the {@code mode} ({@code copy},
     *                {@code move} or {@code link})
     * @return the id of the new instance
     * @throws IpcException with status {@code 404} if the folder isn't an instance of another launcher, {@code 409}
     *                      if it can't be imported like this, {@code 410} if the import was cancelled
     */
    private static Map<String, String> importLauncher(IpcRequest request) {
        String folder = request.string("folder");
        LauncherImporter.Mode mode;
        try {
            mode = LauncherImporter.Mode.valueOf(String.valueOf(request.string("mode")).toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest("Unknown mode");
        }
        List<LauncherImports.Launcher> launchers = launchers();
        LauncherImports.Found found = folder == null ? null : LauncherImports.find(launchers, folder);
        if (found == null) throw IpcException.notFound("No instance of another launcher");
        String launcherFolder = launchers.stream().filter(launcher -> launcher.instances().contains(found))
                .map(LauncherImports.Launcher::folder).findFirst().orElse(found.root());
        LauncherImporter importer = importer();
        try {
            LocalInstance instance = importer.importInstance(found, launcherFolder, mode);
            return Map.of("id", instance.id());
        } catch (IllegalArgumentException e) {
            throw IpcException.conflict(e.getMessage());
        } catch (DownloadManager.Cancelled e) {
            throw new IpcException(410, "The import was cancelled");
        } catch (IOException e) {
            LOGGER.warn("The instance couldn't be imported: " + e.getMessage());
            throw IpcException.conflict(e.getMessage());
        }
    }

    /**
     * @return an importer that links imported instances to their modpack; packs other launchers only named by number
     * (NEX App 3) are looked up first
     */
    static LauncherImporter importer() {
        return new LauncherImporter(Main.getNEXApp().getInstances(), registry(), PackCommands::adopt);
    }

    /**
     * Links an imported instance to its modpack.
     *
     * @param instance the imported instance
     * @param pack     the modpack the other launcher named
     * @throws IOException if the pack can't be loaded or no version of it fits the instance
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private static void adopt(LocalInstance instance, LauncherImports.Pack pack) throws IOException, InterruptedException {
        String projectId = pack.projectId();
        String versionId = pack.versionId();
        if (versionId == null) {
            PackInstaller.Resolved resolved = PackInstaller.resolve(pack.source(), projectId, pack.versionNumber(), instance.minecraftVersion(), instance.loader());
            if (resolved == null) throw new IOException("No version of the pack fits the instance");
            projectId = resolved.projectId();
            versionId = resolved.versionId();
        }
        installer().adopt(instance.id(), pack.source(), projectId, versionId);
    }

    /**
     * Lets the user choose a folder to search for instances, for example a portable launcher.
     *
     * @param request the request, for the window
     * @return the launchers with the new folder, {@code null} if the dialog was cancelled
     * @throws IpcException with status {@code 422} if the folder has no instances
     */
    private static List<LauncherImports.Launcher> addImportFolder(IpcRequest request) {
        WebviewWindow window = request.window() == null ? Main.getNEXApp().getWindow() : request.window();
        NativeFileDialog.Result dialog = NativeFileDialog.folder(new NativeFileDialog.Options("Add folder", null, List.of(), null, null), window.getWebview());
        if (!dialog.available()) throw IpcException.unavailable("Folder dialog unavailable");
        if (dialog.cancelled()) return null;
        String folder = dialog.path().toAbsolutePath().normalize().toString();
        if (LauncherImports.addedFolder(Path.of(folder), _ -> null) == null) throw new IpcException(422, "The folder has no instances");
        try {
            registry().addFolder(folder);
        } catch (IllegalArgumentException e) {
            throw IpcException.conflict(e.getMessage());
        } catch (IOException e) {
            throw IpcException.internal("The folder couldn't be saved");
        }
        return launchers();
    }

    /**
     * @param request the payload contains the {@code folder} the user added
     * @return the launchers without the folder
     */
    private static List<LauncherImports.Launcher> removeImportFolder(IpcRequest request) {
        try {
            registry().removeFolder(String.valueOf(request.string("folder")));
        } catch (IOException e) {
            throw IpcException.internal("The folder couldn't be removed");
        }
        return launchers();
    }

    /**
     * @param request the payload contains the instance {@code id}, the {@code format} and optionally a folder {@code path}
     * @return the files and folders of the game directory (or the folder) that can be exported, the default ones selected
     */
    private static List<PackExporter.Entry> exportEntries(IpcRequest request) {
        LocalInstance instance = instance(request);
        PackExporter.Format format = PackExporter.Format.of(request.string("format"));
        try {
            return PackExporter.entries(instance.directory(), format == null ? PackExporter.Format.NEXPACK : format, request.string("path"));
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        } catch (IOException e) {
            throw IpcException.internal("The game directory couldn't be read");
        }
    }

    /**
     * @param value the {@code include} value of a request
     * @return the names it lists, {@code null} if it lists none (the default entries are exported then)
     */
    private static List<String> include(JsonNode value) {
        if (value == null || !value.isArray()) return null;
        List<String> names = new java.util.ArrayList<>();
        for (JsonNode entry : value) {
            if (entry.isString() && names.size() < MAX_INCLUDE) names.add(entry.asString());
        }
        return names;
    }

    /**
     * @param instance an instance
     * @return its mod loader version, the recommended one if it has none yet; {@code null} for Vanilla or if it
     * can't be looked up
     */
    static String loaderVersion(LocalInstance instance) {
        if (instance.loader() == ModLoader.VANILLA) return null;
        if (instance.loaderVersion() != null) return instance.loaderVersion();
        try {
            return Main.getNEXApp().getMinecraftLauncher().recommendedLoaderVersion(instance.loader(), instance.minecraftVersion());
        } catch (IOException e) {
            LOGGER.warn("Couldn't look up the recommended " + instance.loader() + " version: " + e.getMessage());
            return null;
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
     * @param request the request
     * @param field   a field with a project, version or file id
     * @param source  the platform of the id; ids of NEX and added indexes may also contain {@code . _ + -}
     * @return the id
     * @throws IpcException with status {@code 400} if it isn't a plain id
     */
    private static String id(IpcRequest request, String field, String source) {
        if (!ContentPlatforms.isZyndex(source)) return id(request, field);
        String value = request.string(field);
        if (value == null || !value.matches("[A-Za-z0-9][A-Za-z0-9._+-]{0,127}") || value.contains("..")) throw IpcException.badRequest("Invalid " + field);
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

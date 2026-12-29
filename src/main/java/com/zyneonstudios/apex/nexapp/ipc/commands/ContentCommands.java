package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.integrations.content.ContentCache;
import com.zyneonstudios.apex.nexapp.integrations.content.ContentIdentifier;
import com.zyneonstudios.apex.nexapp.integrations.content.ContentKind;
import com.zyneonstudios.apex.nexapp.integrations.content.ContentManager;
import com.zyneonstudios.apex.nexapp.integrations.content.ScreenshotList;
import com.zyneonstudios.apex.nexapp.integrations.content.ServerList;
import com.zyneonstudios.apex.nexapp.integrations.content.WorldList;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.StyleImageCache;
import com.zyneonstudios.apex.nexapp.ipc.IpcException;
import com.zyneonstudios.apex.nexapp.ipc.IpcRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Http;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import com.zyneonstudios.apex.nexapp.window.NativeFileDialog;
import com.zyneonstudios.apex.nexapp.window.WebviewWindow;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The commands for the content of instances: {@code content.list}, {@code content.identify}, {@code content.updates},
 * {@code content.icon}, {@code content.toggle}, {@code content.delete}, {@code content.choose},
 * {@code content.versions}, {@code content.setVersion}, {@code content.setSource}, {@code content.counterpart},
 * {@code content.openFolder} (also for {@code logs} and {@code crash-reports}), the worlds
 * ({@code content.worlds}, {@code content.worldIcon}), the screenshots ({@code content.screenshots},
 * {@code content.screenshot}, {@code content.screenshotAsImage}), {@code content.savePicture} and
 * {@code content.pictureData} for any picture of the interface (a screenshot or a web address) and the server list ({@code content.servers},
 * {@code content.servers.add|update|remove|move}). Every command takes the instance {@code id}; file commands also
 * a {@code kind} ({@code mods}, {@code resourcepacks}, {@code shaders} or {@code worlds}).
 * Commands that change mods answer {@code 403} for an instance that isn't changeable.
 */
final class ContentCommands {

    /** The largest picture {@code content.savePicture} and {@code content.pictureData} handle, in bytes. */
    private static final int MAX_PICTURE_SIZE = 64 * 1024 * 1024;

    /** The logger. */
    private static final Logger LOGGER = Logger.get("ContentCommands");

    /** The kind name of worlds, which aren't a {@link ContentKind}. */
    private static final String WORLDS = "worlds";

    /** The kind name of screenshots, which aren't a {@link ContentKind}. */
    private static final String SCREENSHOTS = "screenshots";

    /** The kind name of the log files of the game, only for {@code content.openFolder}. */
    private static final String LOGS = "logs";

    /** The kind name of the crash reports of the game, only for {@code content.openFolder}. */
    private static final String CRASH_REPORTS = "crash-reports";

    /** The largest icon that is sent to the page. */
    private static final long MAX_ICON = 512 * 1024;

    /** The content manager, created on first use. */
    private static volatile ContentManager manager;

    /**
     * The files of a kind.
     *
     * @param kind             the kind
     * @param files            the files
     * @param minecraftVersion the Minecraft version of the instance
     * @param loader           the mod loader of the instance
     */
    record FileList(String kind, List<ContentManager.ContentFile> files, String minecraftVersion, String loader) {
    }

    /**
     * The result of a lookup with the new list.
     *
     * @param looked     how many files were looked up
     * @param recognised how many of them a platform knew
     * @param offline    {@code true} if a platform couldn't be reached
     * @param list       the files afterwards
     */
    record Identified(int looked, int recognised, boolean offline, FileList list) {
    }

    /**
     * Only static methods.
     */
    private ContentCommands() {
    }

    /**
     * Registers the commands.
     *
     * @param router the router
     */
    static void register(IpcRouter router) {
        router.register("content.list", ContentCommands::list);
        router.register("content.identify", ContentCommands::identify);
        router.register("content.updates", ContentCommands::updates);
        router.register("content.icon", ContentCommands::icon);
        router.register("content.toggle", ContentCommands::toggle);
        router.register("content.delete", ContentCommands::delete);
        router.register("content.choose", ContentCommands::choose);
        router.register("content.versions", ContentCommands::versions);
        router.register("content.setSource", ContentCommands::setSource);
        router.register("content.install", ContentCommands::install);
        router.register("content.installed", ContentCommands::installed);
        router.register("content.counterpart", ContentCommands::counterpart);
        router.register("content.setVersion", ContentCommands::setVersion);
        router.register("content.openFolder", ContentCommands::openFolder);
        router.register("content.worlds", ContentCommands::worlds);
        router.register("content.worldIcon", ContentCommands::worldIcon);
        router.register("content.screenshots", ContentCommands::screenshots);
        router.register("content.screenshot", ContentCommands::screenshot);
        router.register("content.screenshotAsImage", ContentCommands::screenshotAsImage);
        router.registerNative("content.savePicture", ContentCommands::savePicture);
        router.register("content.pictureData", ContentCommands::pictureData);
        router.register("content.servers", ContentCommands::servers);
        router.register("content.servers.add", ContentCommands::addServer);
        router.register("content.servers.update", ContentCommands::updateServer);
        router.register("content.servers.remove", ContentCommands::removeServer);
        router.register("content.servers.move", ContentCommands::moveServer);
    }

    /**
     * @return the content manager with the cache in {@code <app>/cache/content}
     */
    static ContentManager manager() {
        ContentManager current = manager;
        if (current == null) {
            synchronized (ContentCommands.class) {
                current = manager;
                if (current == null) {
                    current = new ContentManager(new ContentCache(Main.getAppDirectory().resolve("cache").resolve("content")));
                    manager = current;
                }
            }
        }
        return current;
    }

    /**
     * @param request the payload contains {@code id} and {@code kind}
     * @return the files of the kind; nothing is asked online
     * @throws IpcException with status {@code 400} for an unknown kind and {@code 404} if the instance doesn't exist
     */
    private static FileList list(IpcRequest request) {
        LocalInstance instance = instance(request);
        ContentKind kind = kind(request);
        try {
            return fileList(instance, kind);
        } catch (IOException e) {
            throw failure("Couldn't list the content", e);
        }
    }

    /**
     * @param instance the instance
     * @param kind     the kind
     * @return the files of the kind
     * @throws IOException if the folder can't be read
     */
    private static FileList fileList(LocalInstance instance, ContentKind kind) throws IOException {
        return new FileList(kind.id(), manager().list(instance, kind), instance.minecraftVersion(), instance.loader().name().toLowerCase());
    }

    /**
     * @param request the payload contains {@code id}, {@code kind} and optional {@code force}
     * @return how the lookup went and the files afterwards
     * @throws IpcException with status {@code 400} for an unknown kind and {@code 404} if the instance doesn't exist
     */
    private static Identified identify(IpcRequest request) {
        LocalInstance instance = instance(request);
        ContentKind kind = kind(request);
        try {
            ContentIdentifier.Result result = manager().identify(instance, kind, request.bool("force", false));
            return new Identified(result.looked(), result.recognised(), result.offline(), fileList(instance, kind));
        } catch (IOException e) {
            throw failure("Couldn't recognise the content", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw IpcException.internal("Interrupted");
        }
    }

    /**
     * @param request the payload contains {@code id}, {@code kind} and optional {@code force} (check files checked
     *                in the last hours again)
     * @return how many files have an update and the files afterwards
     * @throws IpcException with status {@code 502} if no platform can be reached
     */
    private static Map<String, Object> updates(IpcRequest request) {
        LocalInstance instance = instance(request);
        ContentKind kind = kind(request);
        try {
            manager().identify(instance, kind, false);
            int found = manager().checkUpdates(instance, kind, request.bool("force", true));
            return Map.of("found", found, "list", fileList(instance, kind));
        } catch (IOException e) {
            LOGGER.warn("Update check failed: " + e.getMessage());
            throw new IpcException(502, "The platforms can't be reached");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw IpcException.internal("Interrupted");
        }
    }

    /**
     * @param request the payload contains the {@code sha1} of a file
     * @return the icon the file brought as a {@code data:} URL, {@code null} without one
     * @throws IpcException with status {@code 400} for an invalid hash
     */
    private static String icon(IpcRequest request) {
        String sha1 = request.string("sha1");
        if (sha1 == null || !sha1.matches("[0-9a-f]{40}")) throw IpcException.badRequest("Invalid hash");
        return dataUrl(manager().cache().iconFile(sha1));
    }

    /**
     * @param request the payload contains {@code id}, {@code kind}, {@code file} and {@code enabled}
     * @return the new file name
     * @throws IpcException with status {@code 409} if the file is in use or the other name is taken
     */
    private static Map<String, String> toggle(IpcRequest request) {
        LocalInstance instance = instance(request);
        ContentKind kind = kind(request);
        requireChangeable(instance, kind);
        try {
            return Map.of("file", manager().setEnabled(instance, kind, request.string("file"), request.bool("enabled", true)));
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        } catch (IOException e) {
            throw failure("Couldn't switch the file", e);
        }
    }

    /**
     * @param request the payload contains {@code id}, {@code kind} and {@code files} (names as listed)
     * @return the names that couldn't be deleted
     * @throws IpcException with status {@code 400} for an invalid name
     */
    private static Map<String, List<String>> delete(IpcRequest request) {
        LocalInstance instance = instance(request);
        List<String> files = strings(request.field("files"));
        try {
            if (WORLDS.equals(request.string("kind"))) {
                return Map.of("failed", deleteWorlds(instance, files));
            }
            if (SCREENSHOTS.equals(request.string("kind"))) {
                return Map.of("failed", deleteIn(ScreenshotList.folder(instance), files));
            }
            ContentKind kind = kind(request);
            requireChangeable(instance, kind);
            return Map.of("failed", manager().delete(instance, kind, files));
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        }
    }

    /**
     * @param instance the instance
     * @param folders  world folders
     * @return the folders that couldn't be deleted
     */
    private static List<String> deleteWorlds(LocalInstance instance, List<String> folders) {
        return deleteIn(WorldList.folder(instance), folders);
    }

    /**
     * @param parent a folder
     * @param names  files or folders in it
     * @return the names that couldn't be deleted
     */
    private static List<String> deleteIn(Path parent, List<String> names) {
        List<String> failed = new ArrayList<>();
        for (String name : names) {
            try {
                ContentManager.deleteTree(ContentManager.child(parent, name));
            } catch (IOException e) {
                LOGGER.warn("Couldn't delete " + name + ": " + e.getMessage());
                failed.add(name);
            }
        }
        return failed;
    }

    /**
     * Lets the user choose files with the native dialog and adds them.
     *
     * @param request the payload contains {@code id} and {@code kind}
     * @return what was added, {@code null} if the dialog was cancelled
     * @throws IpcException with status {@code 503} if there is no file dialog
     */
    private static ContentManager.Added choose(IpcRequest request) {
        LocalInstance instance = instance(request);
        String kindName = request.string("kind");
        List<String> extensions = switch (kindName == null ? "" : kindName) {
            case "mods" -> List.of("jar");
            case "resourcepacks", "shaders", WORLDS -> List.of("zip");
            default -> throw IpcException.badRequest("Unknown kind");
        };
        if ("mods".equals(kindName)) requireChangeable(instance, ContentKind.MODS);
        WebviewWindow window = request.window() == null ? Main.getNEXApp().getWindow() : request.window();
        NativeFileDialog.Options options = new NativeFileDialog.Options("Add files", "Content", extensions, null, null);
        List<Path> chosen = NativeFileDialog.openMany(options, window.getWebview());
        if (chosen == null) throw IpcException.unavailable("File dialog unavailable");
        if (chosen.isEmpty()) return null;
        return add(instance, kindName, chosen);
    }

    /**
     * @param instance the instance
     * @param kindName the kind
     * @param sources  files and folders to add
     * @return what was added
     */
    private static ContentManager.Added add(LocalInstance instance, String kindName, List<Path> sources) {
        try {
            if (WORLDS.equals(kindName)) {
                return WorldList.add(instance, sources);
            }
            ContentKind kind = ContentKind.of(kindName);
            if (kind == null) throw IpcException.badRequest("Unknown kind");
            return manager().add(instance, kind, sources);
        } catch (IOException e) {
            throw failure("Couldn't add the files", e);
        }
    }

    /**
     * @param request the payload contains {@code id}, {@code kind}, {@code file}, optional {@code all} and optional
     *                {@code source} with {@code projectId} for a project on another platform
     * @return the versions of the project of the file, newest first
     * @throws IpcException with status {@code 409} if the file isn't recognised and {@code 502} if the platform
     *                      can't be reached
     */
    private static List<ContentManager.ContentVersion> versions(IpcRequest request) {
        LocalInstance instance = instance(request);
        ContentKind kind = kind(request);
        try {
            return manager().versions(instance, kind, request.string("file"), request.string("source"), projectId(request), request.bool("all", false));
        } catch (IllegalStateException e) {
            throw IpcException.conflict(e.getMessage());
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        } catch (IOException e) {
            LOGGER.warn("Couldn't load versions: " + e.getMessage());
            throw new IpcException(502, "The platform can't be reached");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw IpcException.internal("Interrupted");
        }
    }

    /**
     * Changes a file to another version; the call returns when the download is done.
     *
     * @param request the payload contains {@code id}, {@code kind}, {@code file}, {@code versionId} and optional
     *                {@code source} with {@code projectId} to change to a project on another platform
     * @return the new file name
     * @throws IpcException with status {@code 409} if the instance runs, the file isn't recognised or the platform
     *                      doesn't allow the download, {@code 502} if the download failed
     */
    private static Map<String, String> setVersion(IpcRequest request) {
        LocalInstance instance = instance(request);
        ContentKind kind = kind(request);
        requireChangeable(instance, kind);
        if (Main.getNEXApp().getInstanceRunner().isRunning(instance.id())) {
            throw IpcException.conflict("The instance is running");
        }
        String versionId = request.string("versionId");
        if (versionId == null || !versionId.matches("[A-Za-z0-9]{1,32}")) throw IpcException.badRequest("Invalid version");
        try {
            return Map.of("file", manager().setVersion(instance, kind, request.string("file"), request.string("source"), projectId(request), versionId));
        } catch (IllegalStateException e) {
            throw IpcException.conflict(e.getMessage());
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        } catch (IOException e) {
            LOGGER.warn("Couldn't change the version: " + e.getMessage());
            throw new IpcException(502, "The download failed");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw IpcException.internal("Interrupted");
        }
    }

    /**
     * @param request the payload may contain {@code projectId}
     * @return the project id, {@code null} without one
     * @throws IpcException with status {@code 400} if it isn't a plain id
     */
    private static String projectId(IpcRequest request) {
        String projectId = request.string("projectId");
        if (projectId == null || projectId.isBlank()) return null;
        if (!projectId.matches("[A-Za-z0-9]{1,32}")) throw IpcException.badRequest("Invalid project");
        return projectId;
    }

    /**
     * Installs a project with its required dependencies; the call returns when the downloads are done.
     *
     * @param request the payload contains {@code id}, {@code kind} ({@code worlds} too, then only from CurseForge and
     *                {@code files} holds the folder of the new world), {@code source}, {@code projectId}, optional
     *                {@code versionId} (else the newest that fits) and optional {@code replace} ({@code true} to install
     *                a project that is installed already again, worlds always come as a new folder)
     * @return what was added
     * @throws IpcException with status {@code 409} if no version fits or the platform doesn't allow the download,
     *                      {@code 502} if a download failed or the file holds no world
     */
    private static ContentManager.Installed install(IpcRequest request) {
        LocalInstance instance = instance(request);
        boolean world = WORLDS.equals(request.string("kind"));
        ContentKind kind = world ? null : kind(request);
        if (!world) requireChangeable(instance, kind);
        String source = request.string("source");
        if (!"modrinth".equals(source) && !"curseforge".equals(source)) throw IpcException.badRequest("Unknown platform");
        if (world && !"curseforge".equals(source)) throw IpcException.badRequest("Worlds only come from CurseForge");
        String projectId = projectId(request);
        if (projectId == null) throw IpcException.badRequest("Invalid project");
        String versionId = request.string("versionId");
        if (versionId != null && !versionId.matches("[A-Za-z0-9]{1,32}")) throw IpcException.badRequest("Invalid version");
        if (world && (!projectId.matches("\\d{1,18}") || (versionId != null && !versionId.matches("\\d{1,18}")))) {
            throw IpcException.badRequest("Invalid project");
        }
        try {
            if (world) return manager().installWorld(instance, projectId, versionId);
            return manager().install(instance, kind, source, projectId, versionId, request.bool("replace", false));
        } catch (IllegalStateException e) {
            throw IpcException.conflict(e.getMessage());
        } catch (IOException e) {
            LOGGER.warn("Couldn't install the project: " + e.getMessage());
            throw new IpcException(502, "The download failed");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw IpcException.internal("Interrupted");
        }
    }

    /**
     * @param request the payload contains {@code id} and {@code kind}
     * @return the installed projects per platform, for marking search results
     */
    private static Map<String, List<String>> installed(IpcRequest request) {
        try {
            return manager().installedProjects(instance(request), kind(request));
        } catch (IOException e) {
            throw failure("Couldn't list the content", e);
        }
    }

    /**
     * Follows a file on another platform that knows exactly this file.
     *
     * @param request the payload contains {@code id}, {@code kind}, {@code file} and {@code source}
     * @return the files afterwards
     * @throws IpcException with status {@code 409} if the platform doesn't know the file
     */
    private static FileList setSource(IpcRequest request) {
        LocalInstance instance = instance(request);
        ContentKind kind = kind(request);
        requireChangeable(instance, kind);
        try {
            manager().setSource(instance, kind, request.string("file"), request.string("source"));
            return fileList(instance, kind);
        } catch (IllegalStateException e) {
            throw IpcException.conflict(e.getMessage());
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        } catch (IOException e) {
            throw failure("Couldn't change the platform", e);
        }
    }

    /**
     * Looks for the project of a file on another platform.
     *
     * @param request the payload contains {@code id}, {@code kind}, {@code file} and {@code source}
     * @return the project there, {@code null} if none was found
     * @throws IpcException with status {@code 409} if the file isn't recognised and {@code 502} if the platform
     *                      can't be reached
     */
    private static ContentManager.Counterpart counterpart(IpcRequest request) {
        LocalInstance instance = instance(request);
        ContentKind kind = kind(request);
        String source = request.string("source");
        if (!"modrinth".equals(source) && !"curseforge".equals(source)) throw IpcException.badRequest("Unknown platform");
        try {
            return manager().counterpart(instance, kind, request.string("file"), source);
        } catch (IllegalStateException e) {
            throw IpcException.conflict(e.getMessage());
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        } catch (IOException e) {
            LOGGER.warn("Couldn't look for the project: " + e.getMessage());
            throw new IpcException(502, "The platform can't be reached");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw IpcException.internal("Interrupted");
        }
    }

    /**
     * @param request the payload contains {@code id} and {@code kind} (also {@code worlds}, {@code screenshots},
     *                {@code logs} and {@code crash-reports})
     * @return {@code null}
     */
    private static Object openFolder(IpcRequest request) {
        LocalInstance instance = instance(request);
        String kindName = request.string("kind");
        Path folder;
        if (WORLDS.equals(kindName)) {
            folder = WorldList.folder(instance);
        } else if (SCREENSHOTS.equals(kindName)) {
            folder = ScreenshotList.folder(instance);
        } else if (LOGS.equals(kindName) || CRASH_REPORTS.equals(kindName)) {
            folder = instance.directory().resolve(kindName);
        } else {
            folder = ContentManager.folder(instance, kind(request));
        }
        try {
            Files.createDirectories(folder);
            OperatingSystem.openDirectory(folder);
        } catch (IOException e) {
            throw failure("Couldn't open the folder", e);
        }
        return null;
    }

    /**
     * @param request the payload contains {@code id}
     * @return the worlds of the instance, last played first
     */
    private static List<WorldList.World> worlds(IpcRequest request) {
        try {
            return WorldList.list(instance(request));
        } catch (IOException e) {
            throw failure("Couldn't list the worlds", e);
        }
    }

    /**
     * @param request the payload contains {@code id} and the world {@code folder}
     * @return the icon of the world as a {@code data:} URL, {@code null} without one
     */
    private static String worldIcon(IpcRequest request) {
        LocalInstance instance = instance(request);
        try {
            return dataUrl(ContentManager.child(WorldList.folder(instance), request.string("folder")).resolve("icon.png"));
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        }
    }

    /**
     * @param request the payload contains {@code id}
     * @return the screenshots of the instance, newest first
     */
    private static List<ScreenshotList.Screenshot> screenshots(IpcRequest request) {
        try {
            return ScreenshotList.list(instance(request));
        } catch (IOException e) {
            throw failure("Couldn't list the screenshots", e);
        }
    }

    /**
     * @param request the payload contains {@code id} and {@code file}
     * @return the screenshot as a {@code data:} URL, {@code null} if it is missing or too large
     */
    private static String screenshot(IpcRequest request) {
        try {
            return ScreenshotList.dataUrl(instance(request), request.string("file"));
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        } catch (IOException e) {
            throw failure("Couldn't read the screenshot", e);
        }
    }

    /**
     * Saves a picture where the user chooses with the native save dialog, for example a screenshot or a gallery
     * picture from the picture viewer.
     *
     * @param request the payload contains {@code name}, the suggested file name, and the picture: a screenshot of an
     *                instance ({@code id} and {@code file}), a web address ({@code url}) or a {@code data:} address
     *                ({@code data}), always a PNG, JPEG, WebP or GIF picture
     * @return the name of the saved file, {@code null} if the dialog was cancelled
     * @throws IpcException with status {@code 400} for a missing or unsupported picture, {@code 413} for a picture
     *                      above {@link #MAX_PICTURE_SIZE}, {@code 502} if the web address can't be loaded and
     *                      {@code 503} if there is no file dialog
     */
    private static String savePicture(IpcRequest request) {
        byte[] bytes = pictureBytes(request);
        String extension = StyleImageCache.detect(bytes);
        if (extension == null) throw IpcException.badRequest("Unsupported picture");
        String name = request.string("name");
        String base = name == null ? "" : name.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        if (base.isBlank()) base = "picture";
        WebviewWindow window = request.window() == null ? Main.getNEXApp().getWindow() : request.window();
        NativeFileDialog.Options options = new NativeFileDialog.Options("Save picture", "Pictures", List.of(extension), null, base + "." + extension);
        NativeFileDialog.Result chosen = NativeFileDialog.save(options, window.getWebview());
        if (!chosen.available()) throw IpcException.unavailable("File dialog unavailable");
        if (chosen.cancelled()) return null;
        Path target = chosen.path();
        if (!target.getFileName().toString().toLowerCase(Locale.ROOT).endsWith("." + extension)) {
            target = target.resolveSibling(target.getFileName() + "." + extension);
        }
        try {
            Files.write(target, bytes);
        } catch (IOException e) {
            throw failure("Couldn't save the picture", e);
        }
        return target.getFileName().toString();
    }

    /**
     * Loads a picture from the web for the interface, for pictures whose server doesn't let the page read them itself,
     * for example to copy them.
     *
     * @param request the payload contains {@code url}
     * @return the picture as a {@code data:} address
     * @throws IpcException with status {@code 400} for an address that isn't a web address or no picture,
     *                      {@code 413} for a picture above {@link #MAX_PICTURE_SIZE} and {@code 502} if it can't be
     *                      loaded
     */
    private static String pictureData(IpcRequest request) {
        byte[] bytes = downloadPicture(request.string("url"));
        String extension = StyleImageCache.detect(bytes);
        if (extension == null) throw IpcException.badRequest("Unsupported picture");
        String mime = "jpg".equals(extension) ? "image/jpeg" : "image/" + extension;
        return "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(bytes);
    }

    /**
     * @param request the payload with the picture, see {@link #savePicture(IpcRequest)}
     * @return the bytes of the picture
     */
    private static byte[] pictureBytes(IpcRequest request) {
        String file = request.string("file");
        if (file != null && request.string("id") != null) {
            try {
                Path path = ScreenshotList.file(instance(request), file);
                if (Files.size(path) > MAX_PICTURE_SIZE) throw new IpcException(413, "The picture is too large");
                return Files.readAllBytes(path);
            } catch (IllegalArgumentException e) {
                throw IpcException.badRequest(e.getMessage());
            } catch (IOException e) {
                throw failure("Couldn't read the screenshot", e);
            }
        }
        String url = request.string("url");
        if (url != null) return downloadPicture(url);
        String data = request.string("data");
        int comma = data == null ? -1 : data.indexOf(',');
        if (comma < 0 || !data.startsWith("data:image/") || !data.substring(0, comma).endsWith(";base64")) {
            throw IpcException.badRequest("No picture");
        }
        try {
            byte[] bytes = Base64.getDecoder().decode(data.substring(comma + 1));
            if (bytes.length > MAX_PICTURE_SIZE) throw new IpcException(413, "The picture is too large");
            return bytes;
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest("No picture");
        }
    }

    /**
     * @param url a web address of a picture
     * @return the bytes of the picture
     */
    private static byte[] downloadPicture(String url) {
        if (!StyleImageCache.cacheable(url)) throw IpcException.badRequest("url has to be a web address");
        try {
            HttpRequest request = Http.request(url).timeout(Duration.ofSeconds(30)).header("Accept", "image/*").GET().build();
            HttpResponse<InputStream> response = Http.client().send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                if (response.statusCode() != 200) throw new IpcException(502, "The server answered " + response.statusCode());
                byte[] bytes = body.readNBytes(MAX_PICTURE_SIZE + 1);
                if (bytes.length > MAX_PICTURE_SIZE) throw new IpcException(413, "The picture is too large");
                return bytes;
            }
        } catch (IOException e) {
            throw new IpcException(502, "Couldn't load the picture");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IpcException(502, "Couldn't load the picture");
        }
    }

    /**
     * Uses a screenshot as a picture of the instance, for example its background.
     *
     * @param request the payload contains {@code id}, {@code file} and {@code kind} ({@code icon}, {@code logo},
     *                {@code thumbnail} or {@code background})
     * @return {@code null}
     * @throws IpcException with status {@code 400} for an unknown kind or file, {@code 403} if the instance isn't
     *                      editable and {@code 404} if the file doesn't exist
     */
    private static Object screenshotAsImage(IpcRequest request) {
        LocalInstance instance = instance(request);
        if (!instance.editable()) throw new IpcException(403, "The instance isn't editable");
        String kind = request.string("kind");
        if (!LocalInstances.STYLE_KINDS.contains(kind)) throw IpcException.badRequest("Unknown picture");
        try {
            Main.getNEXApp().getInstances().setStyleImage(instance.id(), kind, ScreenshotList.file(instance, request.string("file")));
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        } catch (IOException e) {
            throw failure("Couldn't use the screenshot", e);
        }
        return null;
    }

    /**
     * @param request the payload contains {@code id}
     * @return the servers of the instance
     */
    private static List<ServerList.Server> servers(IpcRequest request) {
        try {
            return ServerList.list(instance(request));
        } catch (IOException e) {
            throw failure("Couldn't read the server list", e);
        }
    }

    /**
     * @param request the payload contains {@code id}, {@code name} and {@code address}
     * @return the servers afterwards
     */
    private static List<ServerList.Server> addServer(IpcRequest request) {
        LocalInstance instance = notRunning(request);
        return changeServers(instance, () -> ServerList.add(instance, request.string("name"), request.string("address")));
    }

    /**
     * @param request the payload contains {@code id}, {@code index}, {@code name} and {@code address}
     * @return the servers afterwards
     */
    private static List<ServerList.Server> updateServer(IpcRequest request) {
        LocalInstance instance = notRunning(request);
        return changeServers(instance, () -> ServerList.update(instance, request.requireInteger("index"), request.string("name"), request.string("address")));
    }

    /**
     * @param request the payload contains {@code id} and {@code index}
     * @return the servers afterwards
     */
    private static List<ServerList.Server> removeServer(IpcRequest request) {
        LocalInstance instance = notRunning(request);
        return changeServers(instance, () -> ServerList.remove(instance, request.requireInteger("index")));
    }

    /**
     * @param request the payload contains {@code id}, {@code from} and {@code to}
     * @return the servers afterwards
     */
    private static List<ServerList.Server> moveServer(IpcRequest request) {
        LocalInstance instance = notRunning(request);
        return changeServers(instance, () -> ServerList.move(instance, request.requireInteger("from"), request.requireInteger("to")));
    }

    /**
     * A change of the server list.
     */
    private interface ServerChange {

        /**
         * Changes the list.
         *
         * @throws IOException if the file can't be read or written
         */
        void apply() throws IOException;
    }

    /**
     * @param instance the instance
     * @param change   the change
     * @return the servers afterwards
     * @throws IpcException with status {@code 400} for invalid values
     */
    private static List<ServerList.Server> changeServers(LocalInstance instance, ServerChange change) {
        try {
            change.apply();
            return ServerList.list(instance);
        } catch (IllegalArgumentException e) {
            throw IpcException.badRequest(e.getMessage());
        } catch (IOException e) {
            throw failure("Couldn't change the server list", e);
        }
    }

    /**
     * @param request the payload contains {@code id}
     * @return the instance
     * @throws IpcException with status {@code 409} while it runs, because the game writes the server list on exit
     */
    private static LocalInstance notRunning(IpcRequest request) {
        LocalInstance instance = instance(request);
        if (Main.getNEXApp().getInstanceRunner().isRunning(instance.id())) {
            throw IpcException.conflict("The instance is running");
        }
        return instance;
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
     * The mods of an instance that isn't changeable ({@code editable} off) stay as they are; resource packs, shaders,
     * worlds, servers and screenshots stay free.
     *
     * @param instance an instance
     * @param kind     the kind of files that is changed
     * @throws IpcException with status {@code 403} for mods of an instance that isn't changeable
     */
    private static void requireChangeable(LocalInstance instance, ContentKind kind) {
        if (kind == ContentKind.MODS && !instance.editable()) throw new IpcException(403, "The instance is locked");
    }

    /**
     * @param request the payload contains {@code kind}
     * @return the file kind
     * @throws IpcException with status {@code 400} if it is no file kind
     */
    private static ContentKind kind(IpcRequest request) {
        ContentKind kind = ContentKind.of(request.string("kind"));
        if (kind == null) throw IpcException.badRequest("Unknown kind");
        return kind;
    }

    /**
     * @param array a JSON array of strings, may be missing
     * @return the strings
     */
    private static List<String> strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        if (array != null) array.forEach(value -> values.add(value.asString("")));
        return values;
    }

    /**
     * @param file a PNG file
     * @return it as a {@code data:} URL, {@code null} if it is missing, too large or no PNG
     */
    private static String dataUrl(Path file) {
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > MAX_ICON) return null;
            byte[] bytes = Files.readAllBytes(file);
            if (bytes.length < 8 || (bytes[0] & 0xff) != 0x89 || bytes[1] != 'P') return null;
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes);
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * @param message what failed
     * @param error   why
     * @return the error for the page: {@code 404} for a missing file, {@code 409} for a file in use or a taken name,
     * else {@code 500}
     */
    private static IpcException failure(String message, IOException error) {
        LOGGER.warn(message + ": " + error.getMessage());
        if (error instanceof NoSuchFileException) return IpcException.notFound("File not found");
        if (error instanceof FileAlreadyExistsException) return IpcException.conflict("The name is taken");
        if (error instanceof FileSystemException) return IpcException.conflict("The file is in use");
        return IpcException.internal(message);
    }
}

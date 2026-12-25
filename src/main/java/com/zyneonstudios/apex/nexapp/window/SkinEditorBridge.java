package com.zyneonstudios.apex.nexapp.window;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import io.avaje.webview.Webview;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * The JavaScript bindings of the skin editor and the skin library.
 * <p>
 * Reads and writes skin files, the library in {@code <data>/skins}, the player skin and capes and uploads skins to
 * Minecraft. Long running bindings answer asynchronously through {@code window.nexSkinBridgeResolve}.
 * The operations answer with a map
 * holding {@code status} ({@code ok} or {@code error}) and either the result or {@code message}. Saving without a
 * dialog only works for files that were opened or saved before or that are in the library.
 */
public class SkinEditorBridge {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Skins");

    /** The id and frontend path of the skin editor window. */
    public static final String WINDOW_ID = "/skineditor";

    /** Files opened with the app that the skin editor hasn't taken yet. */
    private static final Queue<Path> pendingFiles = new ConcurrentLinkedQueue<>();
    /** Files the user opened or saved in this session, the only ones outside the library the editor may write. */
    private static final Set<Path> knownFiles = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** How many recently used skin files are remembered. */
    private static final int MAX_RECENT = 20;
    /** The recently used skin files, newest first, {@code null} until {@link #recent()} read them. */
    private static List<Path> recentFiles = null;
    /** The file extensions the editor opens. */
    private static final Set<String> EXTENSIONS = Set.of("png", "nexskin");
    /** The largest file the editor opens, in bytes. */
    private static final long MAX_FILE_SIZE = 64L * 1024 * 1024;
    /** Where the profile with the textures of a player is read. */
    private static final String SESSION_SERVER = "https://sessionserver.mojang.com/session/minecraft/profile/";
    /** Where a player name is turned into a UUID. */
    private static final String PROFILE_LOOKUP = "https://api.mojang.com/users/profiles/minecraft/";
    /** How long a skin texture is cached. */
    private static final Duration TEXTURE_CACHE = Duration.ofMinutes(10);
    /** How long a missing skin is cached. */
    private static final Duration MISSING_CACHE = Duration.ofMinutes(1);
    /** The cached skin textures by player. */
    private static final Map<String, CachedTexture> textures = new java.util.concurrent.ConcurrentHashMap<>();
    /** How long answers of the Mojang profile APIs are reused, so reloading the library doesn't ask Mojang again. */
    private static final Duration PROFILE_CACHE = Duration.ofSeconds(90);
    /** Answers of the Mojang profile APIs by request, see {@link #cachedProfile(String, Supplier)}. */
    private static final Map<String, CachedResult> profileResults = new java.util.concurrent.ConcurrentHashMap<>();
    /** How many texture images of textures.minecraft.net are kept in memory. */
    private static final int TEXTURE_FILES = 128;
    /** Texture images by URL; their URLs contain the hash of the image, so they never change. */
    private static final Map<String, byte[]> textureFiles = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
        /**
         * @param eldest the least recently used image
         * @return {@code true} to drop it when more than {@link #TEXTURE_FILES} images are kept
         */
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
            return size() > TEXTURE_FILES;
        }
    });
    /** The file with the display name of a character folder. */
    private static final String CHARACTER_META = "character.json";
    /** The Minecraft profile service for skins and capes. */
    private static final String PROFILE_SERVICE = "https://api.minecraftservices.com/minecraft/profile";
    /** Gives the access token of the active account. */
    private static volatile Supplier<String> accessTokenProvider = () -> null;
    /** Gives the access token and asks to sign in again if needed, {@code null} if not set. */
    private static volatile Supplier<String> interactiveAccessTokenProvider = null;
    /**
     * Holds the HTTP client of the profile requests. It is created on the first request and not when the class loads:
     * the class loads at every start (files the app was opened with), and building an HTTP client takes a while.
     */
    private static final class HttpHolder {

        /** The HTTP client of the profile requests. */
        private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build();

        /** Only the static field. */
        private HttpHolder() {
        }
    }

    /** The window of the editor. */
    private final WebviewWindow window;

    /** @param window the window of the editor */
    private SkinEditorBridge(WebviewWindow window) {
        this.window = window;
    }

    /**
     * @param window the window to register the bindings in
     */
    public static void register(WebviewWindow window) {
        SkinEditorBridge bridge = new SkinEditorBridge(window);

        window.bind("skinEditorOpenFile", (args) -> {
            List<?> params = parse(args);
            String requestId = string(params, 0);
            if (requestId == null) return null;
            Thread.ofPlatform().name("nex-skin-open").start(() -> bridge.resolve(requestId, bridge.openFile()));
            return null;
        });

        window.bind("skinEditorSaveFile", (args) -> {
            List<?> params = parse(args);
            String requestId = string(params, 0);
            if (requestId == null) return null;
            String fileName = string(params, 1);
            String data = string(params, 2);
            String path = string(params, 3);
            boolean saveAs = params.size() > 4 && Boolean.TRUE.equals(params.get(4));
            Thread.ofPlatform().name("nex-skin-save").start(() -> bridge.resolve(requestId, bridge.saveFile(fileName, data, path, saveAs)));
            return null;
        });

        window.bind("skinEditorPendingFiles", (args) -> {
            List<?> params = parse(args);
            String requestId = string(params, 0);
            if (requestId == null) return null;
            Thread.ofPlatform().name("nex-skin-pending").start(() -> bridge.resolve(requestId, takePendingFiles()));
            return null;
        });

        window.bind("skinEditorRecentFiles", (args) -> {
            List<?> params = parse(args);
            String requestId = string(params, 0);
            if (requestId == null) return null;
            Thread.ofPlatform().name("nex-skin-recent").start(() -> bridge.resolve(requestId, listRecent()));
            return null;
        });

        window.bind("skinEditorTouchRecent", (args) -> {
            List<?> params = parse(args);
            String requestId = string(params, 0);
            if (requestId == null) return null;
            Thread.ofPlatform().name("nex-skin-recent").start(() -> bridge.resolve(requestId, touchRecent(string(params, 1))));
            return null;
        });

        window.bind("skinEditorForgetRecent", (args) -> {
            List<?> params = parse(args);
            String requestId = string(params, 0);
            if (requestId == null) return null;
            Thread.ofPlatform().name("nex-skin-recent").start(() -> bridge.resolve(requestId, forgetRecent(string(params, 1))));
            return null;
        });

        window.bind("skinEditorReadFile", (args) -> {
            List<?> params = parse(args);
            String requestId = string(params, 0);
            if (requestId == null) return null;
            Thread.ofPlatform().name("nex-skin-open").start(() -> bridge.resolve(requestId, readKnownFile(string(params, 1))));
            return null;
        });

        window.bind("skinLibraryList", (args) -> {
            List<?> params = parse(args);
            String requestId = string(params, 0);
            if (requestId == null) return null;
            Thread.ofPlatform().name("nex-skin-library").start(() -> bridge.resolve(requestId, listLibrary()));
            return null;
        });

        window.bind("skinLibraryWrite", (args) -> {
            List<?> params = parse(args);
            String requestId = string(params, 0);
            if (requestId == null) return null;
            boolean overwrite = params.size() > 4 && Boolean.TRUE.equals(params.get(4));
            Thread.ofPlatform().name("nex-skin-library").start(() -> bridge.resolve(requestId, writeOutfit(string(params, 1), string(params, 2), string(params, 3), overwrite)));
            return null;
        });

        window.bind("skinLibraryCreateCharacter", (args) -> {
            List<?> params = parse(args);
            String requestId = string(params, 0);
            if (requestId == null) return null;
            Thread.ofPlatform().name("nex-skin-library").start(() -> bridge.resolve(requestId, createCharacter(string(params, 1))));
            return null;
        });

        window.bind("skinLibraryRename", (args) -> {
            List<?> params = parse(args);
            String requestId = string(params, 0);
            if (requestId == null) return null;
            Thread.ofPlatform().name("nex-skin-library").start(() -> bridge.resolve(requestId, renameEntry(string(params, 1), string(params, 2))));
            return null;
        });

        window.bind("skinLibraryDelete", (args) -> {
            List<?> params = parse(args);
            String requestId = string(params, 0);
            if (requestId == null) return null;
            Thread.ofPlatform().name("nex-skin-library").start(() -> bridge.resolve(requestId, deleteEntry(string(params, 1))));
            return null;
        });

        window.bind("skinLibraryOpenInEditor", (args) -> {
            openInEditor(parse(args).stream().map(value -> value == null ? null : value.toString()).toList());
            return null;
        });

        window.bind("skinLibraryPlayerSkin", (args) -> {
            List<?> params = parse(args);
            String requestId = string(params, 0);
            if (requestId == null) return null;
            Thread.ofPlatform().name("nex-skin-player").start(() -> bridge.resolve(requestId, fetchPlayerSkin(string(params, 1))));
            return null;
        });

        window.bind("skinLibraryPlayerCapes", (args) -> {
            List<?> params = parse(args);
            String requestId = string(params, 0);
            if (requestId == null) return null;
            Thread.ofPlatform().name("nex-skin-capes").start(() -> bridge.resolve(requestId, playerCapes(string(params, 1))));
            return null;
        });

        window.bind("skinLibraryCharacterName", (args) -> {
            List<?> params = parse(args);
            String requestId = string(params, 0);
            if (requestId == null) return null;
            Thread.ofPlatform().name("nex-skin-library").start(() -> bridge.resolve(requestId, writeDisplayName(string(params, 1), string(params, 2))));
            return null;
        });

        window.bind("skinLibraryApplySkin", (args) -> {
            List<?> params = parse(args);
            String requestId = string(params, 0);
            if (requestId == null) return null;
            Thread.ofPlatform().name("nex-skin-apply").start(() -> bridge.resolve(requestId, applyPlayerSkin(string(params, 1), string(params, 2), string(params, 3), string(params, 4))));
            return null;
        });

        window.bind("skinEditorOpenFolder", (_) -> {
            openFolder(null);
            return null;
        });

        window.bind("skinLibraryOpenFolder", (args) -> {
            openFolder(string(parse(args), 0));
            return null;
        });
    }

    /**
     * Opens library skins in the skin editor window, opening the window if needed.
     *
     * @param paths paths of skins inside the library, others are ignored
     * @return {@code ok}, or an error if none of the paths is a skin of the library
     */
    public static Map<String, Object> openInEditor(List<String> paths) {
        List<Path> files = new ArrayList<>();
        for (String value : paths == null ? List.<String>of() : paths) {
            Path file = libraryPath(value);
            if (file != null && Files.isRegularFile(file) && hasValidExtension(file.getFileName().toString())) files.add(file);
        }
        if (files.isEmpty()) return error("No skin of the library");
        Thread.ofPlatform().name("nex-skin-library").start(() -> {
            queueFiles(files);
            WebviewWindow.openSecondary(WINDOW_ID);
            notifyPendingFiles();
        });
        return result("ok");
    }

    /**
     * Opens a folder of the library, or the library itself, in the file manager.
     *
     * @param path a folder inside the library, {@code null} for the library
     * @return {@code ok}, or an error if the path is no folder of the library
     */
    public static Map<String, Object> openFolder(String path) {
        if (path == null) {
            Thread.ofPlatform().name("nex-skin-folder").start(SkinEditorBridge::openSkinsDirectory);
            return result("ok");
        }
        Path directory = libraryPath(path);
        if (directory == null || !Files.isDirectory(directory)) return error("Unknown folder");
        Thread.ofPlatform().name("nex-skin-folder").start(() -> openDirectory(directory));
        return result("ok");
    }

    /**
     * Loads the capes of a player: all owned capes of the active account, otherwise only the visible one.
     *
     * @param uuid the profile id of the player
     * @return the {@code capes} with their Base64 encoded images
     */
    public static Map<String, Object> playerCapes(String uuid) {
        return fetchPlayerCapes(uuid, accessToken());
    }

    /**
     * Uploads a skin to the active account and changes its cape.
     *
     * @param data     the skin as Base64 encoded PNG
     * @param variant  {@code classic} or {@code slim}
     * @param capeMode {@code keep}, {@code hide} or {@code set}
     * @param capeId   the cape to show for {@code set}
     * @return the new {@code skinUrl} and the active {@code capeId}
     */
    public static Map<String, Object> applyPlayerSkin(String data, String variant, String capeMode, String capeId) {
        return applySkin(token(interactiveAccessTokenProvider), data, variant, capeMode, capeId);
    }

    /**
     * @param provider supplies the Minecraft access token of the active account, {@code null} disables everything that needs one
     */
    public static void setAccessTokenProvider(Supplier<String> provider) {
        accessTokenProvider = provider == null ? () -> null : provider;
    }

    /**
     * @param provider supplies the access token for actions the user started, signing in again if the account expired;
     *                 {@code null} falls back to the normal provider
     */
    public static void setInteractiveAccessTokenProvider(Supplier<String> provider) {
        interactiveAccessTokenProvider = provider;
    }

    /** @return the access token of the active account, {@code null} if there is none */
    private static String accessToken() {
        return token(accessTokenProvider);
    }

    /**
     * @param provider gives a token, {@code null} for {@link #accessTokenProvider}
     * @return the token, {@code null} if it can't be had
     */
    private static String token(Supplier<String> provider) {
        try {
            return (provider == null ? accessTokenProvider : provider).get();
        } catch (Exception e) {
            LOGGER.warn("Failed to get access token: " + e.getMessage());
            return null;
        }
    }

    /**
     * @return the directory of the skin library
     */
    public static Path getSkinsDirectory() {
        return Main.getAppDirectory().resolve("skins");
    }

    /**
     * @param files skin files the skin editor opens when it starts or on {@link #notifyPendingFiles()}
     */
    public static void queueFiles(Collection<Path> files) {
        pendingFiles.addAll(files);
    }

    /** Tells an open skin editor to open the queued files. */
    public static void notifyPendingFiles() {
        if (pendingFiles.isEmpty()) return;
        WebviewWindow window = WebviewWindow.getWindow(WINDOW_ID);
        if (window != null) window.call("nexSkinEditorFilesAvailable");
    }

    /** @return the files opened with the app, removed from the queue */
    private static Map<String, Object> takePendingFiles() {
        List<Map<String, Object>> files = new ArrayList<>();
        Path file;
        while ((file = pendingFiles.poll()) != null) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name", file.getFileName().toString());
            entry.put("path", file.toAbsolutePath().toString());
            remember(file);
            try {
                if (!hasValidExtension(file.getFileName().toString())) throw new IOException("Only .png and .nexskin files are supported");
                if (Files.size(file) > MAX_FILE_SIZE) throw new IOException("The file is too large");
                entry.put("data", Base64.getEncoder().encodeToString(Files.readAllBytes(file)));
            } catch (Exception e) {
                entry.put("error", e.getMessage() == null ? "Unknown error" : e.getMessage());
            }
            files.add(entry);
        }
        Map<String, Object> result = result("ok");
        result.put("files", files);
        return result;
    }

    /**
     * Asks for a skin file and reads it.
     *
     * @return the file as data URL with name and path, or the status if nothing was opened
     */
    private Map<String, Object> openFile() {
        try {
            NativeFileDialog.Result dialog = NativeFileDialog.open(options("Open skin", null, null), owner());
            if (!dialog.available()) return result("unavailable");
            if (dialog.cancelled()) return result("cancelled");
            Path file = dialog.path();
            if (!hasValidExtension(file.getFileName().toString())) return error("Only .png and .nexskin files are supported");
            if (Files.size(file) > MAX_FILE_SIZE) return error("The file is too large");
            Map<String, Object> result = result("ok");
            result.put("name", file.getFileName().toString());
            result.put("path", file.toAbsolutePath().toString());
            result.put("data", Base64.getEncoder().encodeToString(Files.readAllBytes(file)));
            remember(file);
            return result;
        } catch (Exception e) {
            LOGGER.error("Failed to open file: " + e.getMessage());
            return error(e.getMessage());
        }
    }

    /**
     * Saves a skin, into the given file if the user opened it before, else into a file the user chooses.
     *
     * @param fileName the suggested file name
     * @param data     the content, base64
     * @param path     the file to save into, {@code null} for a new one
     * @param saveAs   {@code true} to always ask for the file
     * @return the saved file, or the status if nothing was saved
     */
    private Map<String, Object> saveFile(String fileName, String data, String path, boolean saveAs) {
        try {
            if (data == null) return error("No data");
            String suggestedName = sanitizeFileName(fileName == null || fileName.isBlank() ? "skin.nexskin" : fileName);
            Path target = null;
            Path known = path == null || path.isBlank() ? null : Path.of(path);
            if (!saveAs && known != null && hasValidExtension(known.getFileName().toString()) && isKnownFile(known)) {
                target = known;
            }
            if (target == null) {
                NativeFileDialog.Result dialog = NativeFileDialog.save(options("Save skin", suggestedName, known != null ? known.getParent() : null), owner());
                if (dialog.cancelled()) return result("cancelled");
                target = dialog.available() ? dialog.path() : uniqueFile(skinsDirectoryOrHome().resolve(suggestedName));
            }
            if (!hasValidExtension(target.getFileName().toString())) {
                target = target.resolveSibling(target.getFileName() + "." + extensionOf(suggestedName, "nexskin"));
            }
            byte[] bytes = Base64.getDecoder().decode(data);
            if (bytes.length > MAX_FILE_SIZE) return error("The file is too large");
            Path parent = target.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            Files.write(target, bytes);
            remember(target);
            Map<String, Object> result = result("ok");
            result.put("name", target.getFileName().toString());
            result.put("path", target.toAbsolutePath().toString());
            return result;
        } catch (Exception e) {
            LOGGER.error("Failed to save file: " + e.getMessage());
            return error(e.getMessage());
        }
    }

    /**
     * Lists the library: the character folders with their outfits and the loose skins.
     *
     * @return the {@code characters} and the {@code loose} skins, each skin with its Base64 encoded {@code data}
     */
    public static Map<String, Object> listLibrary() {
        try {
            Path root = getSkinsDirectory();
            Files.createDirectories(root);
            List<Map<String, Object>> characters = new ArrayList<>();
            List<Map<String, Object>> loose = new ArrayList<>();
            try (Stream<Path> entries = Files.list(root)) {
                for (Path entry : entries.sorted(Comparator.comparing(path -> path.getFileName().toString().toLowerCase(Locale.ROOT))).toList()) {
                    if (Files.isDirectory(entry)) {
                        Map<String, Object> character = new LinkedHashMap<>();
                        character.put("name", entry.getFileName().toString());
                        character.put("path", entry.toAbsolutePath().toString());
                        character.put("displayName", readDisplayName(entry));
                        character.put("outfits", listOutfits(entry));
                        characters.add(character);
                    } else if (isNexSkin(entry)) {
                        loose.add(outfitEntry(entry));
                    }
                }
            }
            Map<String, Object> result = result("ok");
            result.put("path", root.toAbsolutePath().toString());
            result.put("characters", characters);
            result.put("loose", loose);
            return result;
        } catch (Exception e) {
            LOGGER.error("Failed to list skins: " + e.getMessage());
            return error(e.getMessage());
        }
    }

    /**
     * @param directory a character folder
     * @return its outfits, sorted by name
     * @throws IOException if it can't be read
     */
    private static List<Map<String, Object>> listOutfits(Path directory) throws IOException {
        List<Map<String, Object>> outfits = new ArrayList<>();
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.filter(SkinEditorBridge::isNexSkin).sorted(Comparator.comparing(path -> path.getFileName().toString().toLowerCase(Locale.ROOT))).toList()) {
                outfits.add(outfitEntry(file));
            }
        }
        return outfits;
    }

    /**
     * @param file an outfit file
     * @return its name, path and modification time
     * @throws IOException if it can't be read
     */
    private static Map<String, Object> outfitEntry(Path file) throws IOException {
        Map<String, Object> outfit = new LinkedHashMap<>();
        String name = file.getFileName().toString();
        outfit.put("name", name.substring(0, name.length() - ".nexskin".length()));
        outfit.put("path", file.toAbsolutePath().toString());
        outfit.put("modified", Files.getLastModifiedTime(file).toMillis());
        outfit.put("data", Files.size(file) <= MAX_FILE_SIZE ? Base64.getEncoder().encodeToString(Files.readAllBytes(file)) : null);
        return outfit;
    }

    /**
     * @param file a file
     * @return {@code true} for an existing {@code .nexskin} file
     */
    private static boolean isNexSkin(Path file) {
        return Files.isRegularFile(file) && file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".nexskin");
    }

    /**
     * Writes an outfit into a character folder, creating the folder if needed.
     *
     * @param characterName the folder name of the character
     * @param outfitName    the outfit name without extension
     * @param data          the .nexskin file, Base64 encoded
     * @param overwrite     {@code true} to replace an outfit of the same name, otherwise a free name is used
     * @return the {@code name} and {@code path} of the written outfit
     */
    public static Map<String, Object> writeOutfit(String characterName, String outfitName, String data, boolean overwrite) {
        try {
            if (data == null) return error("No data");
            byte[] bytes = Base64.getDecoder().decode(data);
            if (bytes.length > MAX_FILE_SIZE) return error("The file is too large");
            Path directory = getSkinsDirectory().resolve(sanitizeName(characterName, "Skins"));
            Files.createDirectories(directory);
            Path target = directory.resolve(sanitizeName(outfitName, "Outfit") + ".nexskin");
            if (!overwrite) target = uniqueFile(target);
            Files.write(target, bytes);
            Map<String, Object> result = result("ok");
            result.put("name", target.getFileName().toString());
            result.put("path", target.toAbsolutePath().toString());
            return result;
        } catch (Exception e) {
            LOGGER.error("Failed to write outfit: " + e.getMessage());
            return error(e.getMessage());
        }
    }

    /**
     * @param directory a character folder
     * @return the display name from {@value #CHARACTER_META}, {@code null} if there is none
     */
    private static String readDisplayName(Path directory) {
        Path meta = directory.resolve(CHARACTER_META);
        if (!Files.isRegularFile(meta)) return null;
        try {
            Map<?, ?> data = Json.mapper().readValue(Files.readString(meta, StandardCharsets.UTF_8), Map.class);
            return data.get("name") instanceof String name && !name.isBlank() ? name : null;
        } catch (Exception e) {
            LOGGER.warn("Failed to read " + meta + ": " + e.getMessage());
            return null;
        }
    }

    /**
     * Stores the display name of a character folder.
     *
     * @param folder the folder name
     * @param name   the display name
     * @return {@code ok} or an error
     */
    public static Map<String, Object> writeDisplayName(String folder, String name) {
        try {
            Path directory = libraryPath(getSkinsDirectory().resolve(sanitizeName(folder, "Skins")).toString());
            if (directory == null || !Files.isDirectory(directory)) return error("Character not found");
            if (name == null || name.isBlank()) return error("Invalid name");
            Files.writeString(directory.resolve(CHARACTER_META), Json.mapper().writeValueAsString(Map.of("name", name.trim())), StandardCharsets.UTF_8);
            return result("ok");
        } catch (Exception e) {
            LOGGER.error("Failed to save character name: " + e.getMessage());
            return error(e.getMessage());
        }
    }

    /**
     * Creates a character folder with a free name.
     *
     * @param name the wanted name
     * @return the {@code name} and {@code path} of the folder
     */
    public static Map<String, Object> createCharacter(String name) {
        try {
            Path directory = uniqueFile(getSkinsDirectory().resolve(sanitizeName(name, "Skins")));
            Files.createDirectories(directory);
            Map<String, Object> result = result("ok");
            result.put("name", directory.getFileName().toString());
            result.put("path", directory.toAbsolutePath().toString());
            return result;
        } catch (Exception e) {
            LOGGER.error("Failed to create character: " + e.getMessage());
            return error(e.getMessage());
        }
    }

    /**
     * Renames a character folder or an outfit of the library.
     *
     * @param path the path of the entry
     * @param name the new name, outfits keep their extension
     * @return the new {@code name} and {@code path}
     */
    public static Map<String, Object> renameEntry(String path, String name) {
        try {
            Path source = libraryPath(path);
            if (source == null || !Files.exists(source)) return error("Unknown skin");
            boolean directory = Files.isDirectory(source);
            String fileName = sanitizeName(name, directory ? "Skins" : "Outfit") + (directory ? "" : ".nexskin");
            Path target = source.resolveSibling(fileName);
            if (!target.equals(source)) {
                if (Files.exists(target) && !target.toString().equalsIgnoreCase(source.toString())) target = uniqueFile(target);
                Files.move(source, target);
            }
            Map<String, Object> result = result("ok");
            result.put("name", target.getFileName().toString());
            result.put("path", target.toAbsolutePath().toString());
            return result;
        } catch (Exception e) {
            LOGGER.error("Failed to rename: " + e.getMessage());
            return error(e.getMessage());
        }
    }

    /**
     * Deletes an outfit or a character folder with all its outfits.
     *
     * @param path the path of the entry
     * @return {@code ok} or an error
     */
    public static Map<String, Object> deleteEntry(String path) {
        try {
            Path target = libraryPath(path);
            if (target == null || !Files.exists(target)) return error("Unknown skin");
            if (Files.isDirectory(target)) {
                try (Stream<Path> walk = Files.walk(target)) {
                    for (Path entry : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(entry);
                }
            } else {
                Files.delete(target);
            }
            return result("ok");
        } catch (Exception e) {
            LOGGER.error("Failed to delete: " + e.getMessage());
            return error(e.getMessage());
        }
    }

/**
     * @return the file in the app directory that stores the recently used skin files
     */
    private static Path recentStore() {
        return Main.getAppDirectory().resolve("skin-editor-recent.json");
    }

    /**
     * @return the recently used skin files, newest first, read from {@link #recentStore()} on first use
     */
    private static synchronized List<Path> recent() {
        if (recentFiles != null) return recentFiles;
        recentFiles = new ArrayList<>();
        Path store = recentStore();
        if (!Files.isRegularFile(store)) return recentFiles;
        try {
            List<?> entries = Json.mapper().readValue(Files.readString(store, StandardCharsets.UTF_8), List.class);
            for (Object entry : entries) {
                if (!(entry instanceof String path) || path.isBlank()) continue;
                Path file = Path.of(path).toAbsolutePath().normalize();
                if (hasValidExtension(file.getFileName().toString()) && !recentFiles.contains(file)) recentFiles.add(file);
                if (recentFiles.size() >= MAX_RECENT) break;
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to read " + store + ": " + e.getMessage());
        }
        return recentFiles;
    }

    /**
     * Writes the recently used skin files to {@link #recentStore()}.
     */
    private static synchronized void storeRecent() {
        try {
            List<String> paths = recent().stream().map(Path::toString).toList();
            Path store = recentStore();
            Files.createDirectories(store.getParent());
            Files.writeString(store, Json.mapper().writeValueAsString(paths), StandardCharsets.UTF_8);
        } catch (Exception e) {
            LOGGER.warn("Failed to write the recent skin files: " + e.getMessage());
        }
    }

    /**
     * @return the recently used skin files with name, path, whether they still exist and when they were changed
     */
    private static synchronized Map<String, Object> listRecent() {
        List<Map<String, Object>> files = new ArrayList<>();
        for (Path file : recent()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name", file.getFileName().toString());
            entry.put("path", file.toString());
            boolean exists = Files.isRegularFile(file);
            entry.put("exists", exists);
            try {
                entry.put("modified", exists ? Files.getLastModifiedTime(file).toMillis() : 0L);
            } catch (IOException e) {
                entry.put("modified", 0L);
            }
            files.add(entry);
        }
        Map<String, Object> result = result("ok");
        result.put("files", files);
        return result;
    }

    /**
     * Moves a skin file to the top of the recently used files. Only files the editor opened or saved, files of the
     * skin library and files already in the list are accepted.
     *
     * @param path the absolute path of the file
     * @return the status of the request
     */
    private static synchronized Map<String, Object> touchRecent(String path) {
        try {
            if (path == null || path.isBlank()) return error("No path");
            Path file = Path.of(path).toAbsolutePath().normalize();
            if (!hasValidExtension(file.getFileName().toString())) return error("Only .png and .nexskin files are supported");
            if (!isKnownFile(file)) return error("Unknown file");
            List<Path> list = recent();
            list.remove(file);
            list.addFirst(file);
            while (list.size() > MAX_RECENT) list.removeLast();
            storeRecent();
            return result("ok");
        } catch (Exception e) {
            return error(e.getMessage());
        }
    }

    /**
     * Removes a file from the recently used files.
     *
     * @param path the absolute path of the file, {@code null} to clear the whole list
     * @return the status of the request
     */
    private static synchronized Map<String, Object> forgetRecent(String path) {
        try {
            if (path == null || path.isBlank()) {
                recent().clear();
            } else {
                recent().remove(Path.of(path).toAbsolutePath().normalize());
            }
            storeRecent();
            return result("ok");
        } catch (Exception e) {
            return error(e.getMessage());
        }
    }

    /**
     * Reads a skin file the user used before, for the list of recently used files on the start page of the editor.
     *
     * @param path the absolute path of the file, it has to be known (see {@link #isKnownFile(Path)})
     * @return the status with name, path and the bytes as Base64
     */
    private static Map<String, Object> readKnownFile(String path) {
        try {
            if (path == null || path.isBlank()) return error("No path");
            Path file = Path.of(path).toAbsolutePath().normalize();
            if (!hasValidExtension(file.getFileName().toString())) return error("Only .png and .nexskin files are supported");
            if (!isKnownFile(file)) return error("Unknown file");
            if (!Files.isRegularFile(file)) return error("The file no longer exists");
            if (Files.size(file) > MAX_FILE_SIZE) return error("The file is too large");
            Map<String, Object> result = result("ok");
            result.put("name", file.getFileName().toString());
            result.put("path", file.toString());
            result.put("data", Base64.getEncoder().encodeToString(Files.readAllBytes(file)));
            remember(file);
            return result;
        } catch (Exception e) {
            LOGGER.error("Failed to read file: " + e.getMessage());
            return error(e.getMessage());
        }
    }

        /** @param file a file the user opened or saved */
        private static void remember(Path file) {
        knownFiles.add(file.toAbsolutePath().normalize());
    }

    /**
     * @param file a file
     * @return {@code true} if the editor may write it
     */
    private static boolean isKnownFile(Path file) {
        Path normalized = file.toAbsolutePath().normalize();
        return knownFiles.contains(normalized) || recent().contains(normalized) || libraryPath(normalized.toString()) != null;
    }

    /**
     * @param path a path
     * @return it, if it lies in the skin library, else {@code null}
     */
    private static Path libraryPath(String path) {
        if (path == null || path.isBlank()) return null;
        try {
            Path root = getSkinsDirectory().toAbsolutePath().normalize();
            Path target = Path.of(path).toAbsolutePath().normalize();
            return target.startsWith(root) && !target.equals(root) ? target : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * A cached skin texture.
     *
     * @param png     the texture, {@code null} if the player has none
     * @param expires when it expires, in epoch milliseconds
     */
    private record CachedTexture(byte[] png, long expires) {
    }

    /**
     * Loads the skin texture of a player for small previews like faces and heads. Results are cached for a few
     * minutes, players without skin or unknown names for a minute. A skin applied through the app replaces the cached
     * texture of its account right away.
     *
     * @param uuid     the profile id, preferred if given
     * @param username the player name, looked up if no profile id is given
     * @return the skin as PNG, {@code null} if the player or the skin can't be found
     */
    public static byte[] playerTexture(String uuid, String username) {
        String id = uuid == null ? null : uuid.replace("-", "").toLowerCase(Locale.ROOT);
        if (id != null && !id.matches("[0-9a-f]{32}")) id = null;
        String name = username == null ? null : username.trim();
        if (id == null && (name == null || !name.matches("[A-Za-z0-9_]{1,16}"))) return null;
        String key = id != null ? id : "name:" + name.toLowerCase(Locale.ROOT);
        CachedTexture cached = textures.get(key);
        if (cached != null && cached.expires() > System.currentTimeMillis()) return cached.png();
        byte[] png = null;
        try {
            if (id == null) {
                Map<?, ?> profile = Json.mapper().readValue(new String(download(PROFILE_LOOKUP + name), StandardCharsets.UTF_8), Map.class);
                id = profile.get("id") instanceof String found ? found : null;
            }
            if (id != null) {
                Map<String, Object> skin = fetchPlayerSkin(id);
                if (skin.get("data") instanceof String data) png = Base64.getDecoder().decode(data);
            }
        } catch (Exception e) {
            LOGGER.debug("No skin texture for {}: {}", key, e.getMessage());
        }
        long expires = System.currentTimeMillis() + (png != null ? TEXTURE_CACHE : MISSING_CACHE).toMillis();
        if (textures.size() > 512) textures.clear();
        textures.put(key, new CachedTexture(png, expires));
        return png;
    }

    /**
     * Loads the current skin and cape of a player from the Mojang session server.
     *
     * @param uuid the profile id of the player
     * @return the {@code name}, the skin {@code url}, {@code model} and Base64 {@code data} and the {@code cape}
     */
    public static Map<String, Object> fetchPlayerSkin(String uuid) {
        return cachedProfile("skin:" + profileKey(uuid), () -> loadPlayerSkin(uuid));
    }

    /**
     * Asks the Mojang session server for the skin and cape of a player, without cache.
     *
     * @param uuid the profile id of the player
     * @return the same as {@link #fetchPlayerSkin(String)}
     */
    private static Map<String, Object> loadPlayerSkin(String uuid) {
        try {
            if (uuid == null || !uuid.replace("-", "").matches("[0-9a-fA-F]{32}")) return error("Invalid UUID");
            Map<?, ?> profile = Json.mapper().readValue(new String(download(SESSION_SERVER + uuid.replace("-", "")), StandardCharsets.UTF_8), Map.class);
            String encoded = null;
            if (profile.get("properties") instanceof List<?> properties) {
                for (Object property : properties) {
                    if (property instanceof Map<?, ?> map && "textures".equals(map.get("name"))) encoded = String.valueOf(map.get("value"));
                }
            }
            if (encoded == null) return error("No skin found");
            Map<?, ?> textures = Json.mapper().readValue(new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8), Map.class);
            Map<?, ?> entries = textures.get("textures") instanceof Map<?, ?> map ? map : Map.of();
            Map<String, Object> result = result("ok");
            result.put("name", profile.get("name"));
            if (entries.get("SKIN") instanceof Map<?, ?> skin && skin.get("url") instanceof String url) {
                boolean slim = skin.get("metadata") instanceof Map<?, ?> metadata && "slim".equals(metadata.get("model"));
                result.put("url", url);
                result.put("model", slim ? "slim" : "classic");
                result.put("data", Base64.getEncoder().encodeToString(download(url)));
            }
            if (entries.get("CAPE") instanceof Map<?, ?> cape && cape.get("url") instanceof String url) {
                result.put("cape", Base64.getEncoder().encodeToString(download(url)));
            }
            return result;
        } catch (Exception e) {
            LOGGER.error("Failed to load player skin: " + e.getMessage());
            return error(e.getMessage());
        }
    }

    /**
     * Loads the capes of a player, reusing an answer of the last {@link #PROFILE_CACHE}.
     *
     * @param uuid        the profile id of the player
     * @param accessToken the token of the active account, {@code null} to only read the visible cape
     * @return the {@code capes}, see {@link #playerCapes(String)}
     */
    private static Map<String, Object> fetchPlayerCapes(String uuid, String accessToken) {
        boolean owner = accessToken != null && !accessToken.isBlank();
        return cachedProfile("capes:" + profileKey(uuid) + (owner ? ":owner" : ":public"), () -> loadPlayerCapes(uuid, accessToken));
    }

    /**
     * Asks Mojang for the capes of a player, without cache.
     *
     * @param uuid        the profile id of the player
     * @param accessToken the token of the active account, {@code null} to only read the visible cape
     * @return the {@code capes}, see {@link #playerCapes(String)}
     */
    private static Map<String, Object> loadPlayerCapes(String uuid, String accessToken) {
        try {
            List<Map<String, Object>> capes = new ArrayList<>();
            if (accessToken != null && !accessToken.isBlank()) {
                HttpResponse<String> response = HttpHolder.CLIENT.send(HttpRequest.newBuilder(URI.create(PROFILE_SERVICE)).timeout(Duration.ofSeconds(15)).header("Authorization", "Bearer " + accessToken).header("User-Agent", "NEX App").GET().build(), HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() != 200) return error("HTTP " + response.statusCode());
                Map<?, ?> profile = Json.mapper().readValue(response.body(), Map.class);
                if (profile.get("capes") instanceof List<?> owned) {
                    for (Object entry : owned) {
                        if (!(entry instanceof Map<?, ?> cape) || !(cape.get("url") instanceof String url)) continue;
                        capes.add(capeEntry(String.valueOf(cape.get("id")), cape.get("alias") instanceof String alias ? alias : null, url, "ACTIVE".equals(cape.get("state"))));
                    }
                }
            } else {
                if (uuid == null || !uuid.replace("-", "").matches("[0-9a-fA-F]{32}")) return error("Invalid UUID");
                Map<?, ?> profile = Json.mapper().readValue(new String(download(SESSION_SERVER + uuid.replace("-", "")), StandardCharsets.UTF_8), Map.class);
                if (profile.get("properties") instanceof List<?> properties) {
                    for (Object property : properties) {
                        if (!(property instanceof Map<?, ?> map) || !"textures".equals(map.get("name"))) continue;
                        Map<?, ?> textures = Json.mapper().readValue(new String(Base64.getDecoder().decode(String.valueOf(map.get("value"))), StandardCharsets.UTF_8), Map.class);
                        if (textures.get("textures") instanceof Map<?, ?> entries && entries.get("CAPE") instanceof Map<?, ?> cape && cape.get("url") instanceof String url) {
                            capes.add(capeEntry(url, null, url, true));
                        }
                    }
                }
            }
            Map<String, Object> result = result("ok");
            result.put("capes", capes);
            result.put("complete", accessToken != null && !accessToken.isBlank());
            return result;
        } catch (Exception e) {
            LOGGER.error("Failed to load capes: " + e.getMessage());
            return error(e.getMessage());
        }
    }

    /**
     * Uploads a skin and changes the cape of the account.
     *
     * @param accessToken the access token
     * @param data        the skin as PNG, base64
     * @param variant     {@code classic} or {@code slim}
     * @param capeMode    {@code hide} to hide the cape, {@code set} to show {@code capeId}, anything else keeps it
     * @param capeId      the cape to show for {@code set}
     * @return the new skin and capes, or the error
     */
    private static Map<String, Object> applySkin(String accessToken, String data, String variant, String capeMode, String capeId) {
        if (accessToken == null || accessToken.isBlank()) return error("Not logged in");
        try {
            byte[] png = data == null ? null : Base64.getDecoder().decode(data);
            if (png == null || png.length == 0) return error("No skin data");
            if (png.length > MAX_FILE_SIZE) return error("The file is too large");
            String boundary = "----NEXSkin" + UUID.randomUUID().toString().replace("-", "");
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"variant\"\r\n\r\n" + ("slim".equals(variant) ? "slim" : "classic") + "\r\n").getBytes(StandardCharsets.UTF_8));
            body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"skin.png\"\r\nContent-Type: image/png\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            body.write(png);
            body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            Map<?, ?> profile = profileRequest(accessToken, "/skins", "POST", HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()), "multipart/form-data; boundary=" + boundary);
            if (profile.get("id") instanceof String id && id.matches("[0-9a-fA-F]{32}")) {
                forgetProfile(id);
                textures.put(id.toLowerCase(Locale.ROOT), new CachedTexture(png, System.currentTimeMillis() + TEXTURE_CACHE.toMillis()));
                if (profile.get("name") instanceof String name) textures.remove("name:" + name.toLowerCase(Locale.ROOT));
            }
            if ("hide".equals(capeMode)) {
                profile = profileRequest(accessToken, "/capes/active", "DELETE", HttpRequest.BodyPublishers.noBody(), null);
            } else if ("set".equals(capeMode) && capeId != null && !capeId.isBlank()) {
                String json = Json.mapper().writeValueAsString(Map.of("capeId", capeId));
                profile = profileRequest(accessToken, "/capes/active", "PUT", HttpRequest.BodyPublishers.ofString(json), "application/json");
            }
            Map<String, Object> result = result("ok");
            result.put("skinUrl", activeUrl(profile.get("skins")));
            String activeCape = null;
            if (profile.get("capes") instanceof List<?> capes) {
                for (Object entry : capes) {
                    if (entry instanceof Map<?, ?> cape && "ACTIVE".equals(cape.get("state"))) activeCape = String.valueOf(cape.get("id"));
                }
            }
            result.put("capeId", activeCape);
            return result;
        } catch (Exception e) {
            LOGGER.error("Failed to apply skin: " + e.getMessage());
            return error(e.getMessage());
        }
    }

    /**
     * @param accessToken the access token
     * @param path        the path below the profile service
     * @param method      the HTTP method
     * @param body        the body
     * @param contentType the type of the body, {@code null} for none
     * @return the answer as map
     * @throws IOException if the request fails
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private static Map<?, ?> profileRequest(String accessToken, String path, String method, HttpRequest.BodyPublisher body, String contentType) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(PROFILE_SERVICE + path)).timeout(Duration.ofSeconds(30)).header("Authorization", "Bearer " + accessToken).header("User-Agent", "NEX App").method(method, body);
        if (contentType != null) request.header("Content-Type", contentType);
        HttpResponse<String> response = HttpHolder.CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofString());
        Map<?, ?> json = response.body() == null || response.body().isBlank() ? Map.of() : Json.mapper().readValue(response.body(), Map.class);
        if (response.statusCode() / 100 != 2) {
            Object message = json.get("errorMessage") != null ? json.get("errorMessage") : json.get("error");
            throw new IOException("HTTP " + response.statusCode() + (message != null ? ": " + message : ""));
        }
        return json;
    }

    /**
     * @param entries the skins or capes of a profile
     * @return the URL of the active one, {@code null} if none
     */
    private static String activeUrl(Object entries) {
        if (!(entries instanceof List<?> list)) return null;
        for (Object entry : list) {
            if (entry instanceof Map<?, ?> map && "ACTIVE".equals(map.get("state")) && map.get("url") instanceof String url) return url;
        }
        return null;
    }

    /**
     * @param id     the cape id
     * @param alias  its name
     * @param url    its texture
     * @param active {@code true} if it is shown
     * @return the cape for the editor with its texture as data URL
     * @throws IOException if the texture can't be loaded
     * @throws InterruptedException if the thread is interrupted while it waits
     */
    private static Map<String, Object> capeEntry(String id, String alias, String url, boolean active) throws IOException, InterruptedException {
        Map<String, Object> cape = new LinkedHashMap<>();
        cape.put("id", id);
        cape.put("alias", alias);
        cape.put("url", url);
        cape.put("active", active);
        cape.put("data", Base64.getEncoder().encodeToString(download(url)));
        return cape;
    }

    /**
     * Downloads a file, texture images of textures.minecraft.net are kept in memory because they never change.
     *
     * @param url the address of the file
     * @return the bytes of the file
     * @throws IOException          if the server doesn't answer with 200 or the file is too large
     * @throws InterruptedException if the thread is interrupted while waiting
     */
    private static byte[] download(String url) throws IOException, InterruptedException {
        boolean texture = url.startsWith("http://textures.minecraft.net/") || url.startsWith("https://textures.minecraft.net/");
        if (texture) {
            byte[] cached = textureFiles.get(url);
            if (cached != null) return cached;
        }
        byte[] bytes = downloadUncached(url);
        if (texture) textureFiles.put(url, bytes);
        return bytes;
    }

    /**
     * Downloads a file without cache.
     *
     * @param url the address of the file
     * @return the bytes of the file
     * @throws IOException          if the server doesn't answer with 200 or the file is too large
     * @throws InterruptedException if the thread is interrupted while waiting
     */
    private static byte[] downloadUncached(String url) throws IOException, InterruptedException {
        URI uri = URI.create(url.startsWith("http://textures.minecraft.net") ? "https" + url.substring(4) : url);
        HttpResponse<byte[]> response = HttpHolder.CLIENT.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(15)).header("User-Agent", "NEX App").GET().build(), HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode() + " for " + uri);
        if (response.body().length > MAX_FILE_SIZE) throw new IOException("The file is too large");
        return response.body();
    }

    /**
     * @param name     a name for a file or folder
     * @param fallback the name if nothing is left
     * @return the name without characters the systems refuse
     */
    private static String sanitizeName(String name, String fallback) {
        String clean = name == null ? "" : name.replaceAll("[\\\\/:*?\"<>|]+", "_").replaceAll("^[.\\s]+|[.\\s]+$", "").trim();
        return clean.isBlank() ? fallback : clean;
    }

    /** Opens the skin library in the file manager. */
    private static void openSkinsDirectory() {
        try {
            Path directory = getSkinsDirectory();
            Files.createDirectories(directory);
            openDirectory(directory);
        } catch (IOException e) {
            LOGGER.error("Failed to open skins folder: " + e.getMessage());
        }
    }

    /** @param directory a folder to open in the file manager */
    private static void openDirectory(Path directory) {
        try {
            OperatingSystem.openDirectory(directory);
        } catch (IOException e) {
            LOGGER.error("Failed to open skins folder: " + e.getMessage());
        }
    }

    /**
     * @param requestId the request of the frontend
     * @param result    the answer
     */
    private void resolve(String requestId, Map<String, Object> result) {
        try {
            window.call("nexSkinBridgeResolve", requestId, result);
        } catch (Exception e) {
            LOGGER.warn("Failed to answer request: " + e.getMessage());
        }
    }

    /**
     * @param title     the dialog title
     * @param fileName  the suggested file name, {@code null} to open
     * @param directory the start folder, {@code null} for the library
     * @return the dialog options
     */
    private static NativeFileDialog.Options options(String title, String fileName, Path directory) {
        Path start = directory != null && Files.isDirectory(directory) ? directory : skinsDirectoryOrHome();
        List<String> extensions = fileName == null ? List.of("png", "nexskin") : List.of(extensionOf(fileName, "nexskin"));
        String filterName = fileName == null ? "Skins" : extensions.getFirst().equals("png") ? "PNG" : "NEX Skin";
        return new NativeFileDialog.Options(title, filterName, extensions, start, fileName);
    }

    /** @return the skin library, the home folder if it can't be created */
    private static Path skinsDirectoryOrHome() {
        Path directory = getSkinsDirectory();
        try {
            Files.createDirectories(directory);
            return directory;
        } catch (IOException e) {
            return Path.of(System.getProperty("user.home"));
        }
    }

    /**
     * @param file a file
     * @return it, or a file with a number added if it exists
     */
    private static Path uniqueFile(Path file) {
        if (!Files.exists(file)) return file;
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        for (int i = 2; ; i++) {
            Path candidate = file.resolveSibling(base + " (" + i + ")" + extension);
            if (!Files.exists(candidate)) return candidate;
        }
    }

    /** @return the webview of the window */
    private Webview owner() {
        return window.getWebview();
    }

    /**
     * @param args the arguments of a binding call
     * @return them as list
     */
    private static List<?> parse(String args) {
        return Json.arguments(args);
    }

    /**
     * @param params the arguments
     * @param index  the position
     * @return the argument as text, {@code null} if it is missing
     */
    private static String string(List<?> params, int index) {
        return Json.argument(params, index);
    }

    /**
     * @param name a file name
     * @return {@code true} if the editor opens it
     */
    private static boolean hasValidExtension(String name) {
        return EXTENSIONS.contains(extensionOf(name, ""));
    }

    /**
     * @param name     a file name
     * @param fallback the extension if it has none
     * @return its extension in lower case
     */
    private static String extensionOf(String name, String fallback) {
        int dot = name.lastIndexOf('.');
        return dot >= 0 && dot < name.length() - 1 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : fallback;
    }

    /**
     * @param name a file name
     * @return it without characters the systems refuse
     */
    private static String sanitizeFileName(String name) {
        String clean = name.replaceAll("[\\\\/:*?\"<>|]+", "_").trim();
        return clean.isBlank() ? "skin.nexskin" : clean;
    }

    /**
     * An answer of the Mojang profile APIs with the time it may be reused until.
     *
     * @param value   the answer as sent to the frontend
     * @param expires the time in milliseconds since 1970 after which it is asked again
     */
    private record CachedResult(Map<String, Object> value, long expires) {
    }

    /**
     * Returns a recent answer for a request or loads a new one. If Mojang refuses the request, for example with
     * {@code 429 Too Many Requests}, the last answer is used even when it is older.
     *
     * @param key    identifies the request
     * @param loader asks Mojang
     * @return the answer
     */
    private static Map<String, Object> cachedProfile(String key, Supplier<Map<String, Object>> loader) {
        long now = System.currentTimeMillis();
        CachedResult cached = profileResults.get(key);
        if (cached != null && cached.expires() > now) return new LinkedHashMap<>(cached.value());
        Map<String, Object> fresh = loader.get();
        if ("ok".equals(fresh.get("status"))) {
            profileResults.put(key, new CachedResult(fresh, now + PROFILE_CACHE.toMillis()));
            return new LinkedHashMap<>(fresh);
        }
        if (cached != null) {
            LOGGER.warn("Mojang refused a profile request (" + fresh.get("message") + "), using the last answer");
            return new LinkedHashMap<>(cached.value());
        }
        return fresh;
    }

    /**
     * Drops the cached answers of a player, after its skin or cape changed.
     *
     * @param uuid the profile id of the player
     */
    private static void forgetProfile(String uuid) {
        String key = profileKey(uuid);
        profileResults.keySet().removeIf(entry -> entry.endsWith(":" + key) || entry.contains(":" + key + ":"));
    }

    /**
     * @param uuid a profile id with or without dashes, may be {@code null}
     * @return the profile id in lower case without dashes, as key of the cache
     */
    private static String profileKey(String uuid) {
        return uuid == null ? "" : uuid.replace("-", "").toLowerCase(Locale.ROOT);
    }

    /**
     * @param status a status
     * @return an answer with it
     */
    private static Map<String, Object> result(String status) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", status);
        return result;
    }

    /**
     * @param message an error message
     * @return an error answer with it
     */
    private static Map<String, Object> error(String message) {
        Map<String, Object> result = result("error");
        result.put("message", message == null ? "Unknown error" : message);
        return result;
    }
}

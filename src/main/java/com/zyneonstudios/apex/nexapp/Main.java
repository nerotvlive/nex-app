package com.zyneonstudios.apex.nexapp;

import com.zyneonstudios.apex.nexapp.app.NEXApp;
import com.zyneonstudios.apex.nexapp.app.instance.InstanceManager;
import com.zyneonstudios.apex.nexapp.app.instance.LaunchRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.ipc.commands.IpcCommands;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.server.AssetServer;
import com.zyneonstudios.apex.nexapp.server.FrontendAssets;
import com.zyneonstudios.apex.nexapp.server.StorageMigration;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import com.zyneonstudios.apex.nexapp.window.SkinEditorBridge;
import io.avaje.webview.Webview;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/**
 * Entry point of NEX App.
 * <p>
 * Starts the single instance lock, the {@link NEXApp} and the IPC bridge ({@link IpcRouter}). There is no web
 * framework and no server: the windows load the bundled frontend through the app scheme of the webview
 * ({@link FrontendAssets}: {@code nex://localhost} on Linux and macOS, {@code https://nex.localhost} on Windows) and
 * call the backend only through the IPC bridge. The {@link AssetServer} on {@code http://localhost:<port>} only runs
 * where the webview has no app scheme and once for the {@link StorageMigration}. The main window and the backend
 * start at the same time: the window shows a small loading page right away and loads the frontend as soon as the
 * backend is ready.
 * <p>
 * On macOS the first window has to be created on the first thread of the process, which also runs the Cocoa event
 * loop. The JVM therefore needs {@code -XstartOnFirstThread} there, everything else starts on a background thread and
 * hands the first window over with {@link #runOnFirstThread(Runnable)}.
 */
public class Main {

    private static final Logger LOGGER = Logger.get("NEX App");

    private static final CompletableFuture<Void> serverReady = new CompletableFuture<>();
    private static final CompletableFuture<Runnable> firstThreadTask = new CompletableFuture<>();

    private static int port = 8274;
    private static String[] args;
    private static NEXApp nexApp;
    private static String url = null;
    private static String updateMetaUrl = "https://zyneonapex.github.io/nex-repository/data/application/updater.json";
    private static boolean dev = false;
    private static boolean vite = false;
    private static boolean appScheme = false;
    private static boolean nativeFrame = false;
    private static volatile boolean shutdown = false;
    private static String mode = "";

    /**
     * Starts NEX App or hands the launch over to an already running instance.
     *
     * @param args the command line arguments, for example {@code -d} for the development mode or skin files to open
     */
    static void main(String[] args) {
        Main.args = args;
        String[] launchArgs = args.clone();
        resolveArgs();
        Logger.setDebug(dev);
        if(url == null) {
            appScheme = Webview.assetsSupported();
            url = appScheme ? Webview.assetOrigin(FrontendAssets.SCHEME) : AssetServer.origin(port);
        }
        initLinuxRendering();
        if(!InstanceManager.claim(port, launchArgs)) {
            return;
        }
        Logger.writeToFile(getAppDirectory().resolve("logs"));
        LaunchRequest launchRequest = LaunchRequest.parse(launchArgs, Path.of("").toAbsolutePath());
        if(launchRequest.skinEditor()) {
            mode = "se";
        }
        SkinEditorBridge.queueFiles(launchRequest.files());
        initNativeAppName();
        if(OperatingSystem.isMacOS()) {
            if(System.getenv("JAVA_STARTED_ON_FIRST_THREAD_" + ProcessHandle.current().pid()) == null) {
                LOGGER.error("NEX App has to be started with -XstartOnFirstThread on macOS");
            }
            Thread.ofPlatform().name("nex-startup").start(Main::start);
            try {
                firstThreadTask.join().run();
            } catch (Throwable e) {
                LOGGER.error("Failed to run the macOS window loop: " + e.getMessage());
                stop(1);
            }
            stop(0);
        } else {
            start();
        }
    }

    /**
     * Starts the application, the main window, the IPC commands and the asset server.
     */
    private static void start() {
        try {
            nexApp = new NEXApp();
            InstanceManager.setHandler(nexApp::handleLaunchRequest);
            nexApp.setStartMode(mode);
            nexApp.launch();
            IpcRouter router = IpcRouter.get();
            IpcCommands.registerAll(router);
            if (appScheme) {
                if (StorageMigration.prepare(nexApp.getSettings(), url)) AssetServer.start(port);
            } else if (!vite) {
                AssetServer.start(port);
            }
            router.setReady(true);
            serverReady.complete(null);
        } catch (Throwable e) {
            serverReady.completeExceptionally(e);
            LOGGER.error("Failed to start NEX App: {}", e.getMessage(), e);
            stop(1);
        }
    }

    /**
     * Runs a task on the first thread of the process. Only the first window on macOS uses it: the task has to create
     * the window and run the Cocoa event loop.
     *
     * @param task the task, usually the first window
     * @return {@code true} if the first thread takes the task, {@code false} if it isn't macOS or the first thread
     * already has a task, then the caller has to run it itself
     */
    public static boolean runOnFirstThread(Runnable task) {
        return OperatingSystem.isMacOS() && firstThreadTask.complete(task);
    }

    /**
     * @return {@code true} once the IPC commands and the asset server are ready
     */
    public static boolean isServerReady() {
        return serverReady.isDone() && !serverReady.isCompletedExceptionally();
    }

    /**
     * Blocks until the IPC commands and the asset server are ready or failed to start.
     */
    public static void awaitServer() {
        try {
            serverReady.join();
        } catch (Exception ignored) {
        }
    }

    /**
     * Runs an action as soon as the IPC commands and the asset server are ready, immediately if they already are.
     *
     * @param action the action
     */
    public static void onServerReady(Runnable action) {
        serverReady.thenRun(action);
    }

    /**
     * Stops the background services and the modules and exits the process. Only the first call has an effect.
     *
     * @param exitCode the exit code
     */
    public static synchronized void stop(int exitCode) {
        if(shutdown) return;
        shutdown = true;
        IpcRouter.get().setReady(false);
        AssetServer.stop();
        if(nexApp!=null) {
            nexApp.shutdown();
            if(nexApp.getModuleLoader()!=null) {
                try {
                    nexApp.getModuleLoader().deactivateModules();
                    nexApp.getModuleLoader().unloadModules();
                } catch (Exception e) {
                    LOGGER.warn("Failed to deactivate modules: " + e.getMessage());
                }
            }
        }
        Logger.close();
        System.exit(exitCode);
    }

    /**
     * Reads {@code -v/--vite}, {@code -d/--dev}, {@code -se/--skineditor}, {@code -p/--port}, {@code -nF/--nativeFrame} and {@code -uM/--updateMeta}.
     */
    private static void resolveArgs() {
        for(int i=0;i<args.length;i++) {
            switch (args[i]) {
                case "-v", "--vite" -> {
                    url = "http://localhost:5278";
                    vite = true;
                }
                case "-d", "--dev" -> dev = true;
                case "-se", "--skineditor" -> mode = "se";
                case "-p", "--port" -> {
                    if (args.length > i + 1) {
                        port = Integer.parseInt(args[i + 1]);
                        args[i] = "";
                        args[i + 1] = "";
                    }
                }
                case "-nF", "--nativeFrame" -> nativeFrame = true;
                case "-uM", "--updateMeta" -> {
                    if (args.length > i + 1) {
                        updateMetaUrl = args[i + 1];
                        args[i] = "";
                        args[i + 1] = "";
                    }
                }
            }
        }
    }

    /**
     * @return the command line arguments, consumed values are replaced with empty strings
     */
    public static String[] getArgs() {
        return args;
    }

    /**
     * @return the running application, {@code null} until it was created
     */
    public static NEXApp getNEXApp() {
        return nexApp;
    }

    /**
     * @return {@code true} if the windows load the frontend through the app scheme instead of a server
     */
    public static boolean usesAppScheme() {
        return appScheme;
    }

    /**
     * @return the base URL of the frontend: the app scheme, the asset server or the vite dev server
     */
    public static String getBaseUrl() {
        return url;
    }

    /**
     * @param url the new base URL of the frontend
     */
    public static void setBaseUrl(String url) {
        Main.url = url;
    }

    /**
     * @return the port of the asset server, also used to tell app instances apart
     */
    public static int getPort() {
        return port;
    }

    /**
     * @return the data directory of NEX App for the current operating system
     */
    public static Path getAppDirectory() {
        String home = System.getProperty("user.home");
        return switch (OperatingSystem.current()) {
            case WINDOWS -> Path.of(environment("APPDATA", home), "Zyneon Apex", "NEX App");
            case MACOS -> Path.of(home, "Library", "Application Support", "Zyneon Apex", "NEX App");
            default -> Path.of(environment("XDG_DATA_HOME", Path.of(home, ".local", "share").toString()), "zyneonapex", "nex-app");
        };
    }

    private static String environment(String name, String fallback) {
        String value = System.getenv(name);
        return value != null && !value.isBlank() ? value : fallback;
    }

    /**
     * Works around WebKitGTK rendering problems with the proprietary Nvidia driver on Wayland by setting the WebKit
     * environment before GTK starts. Other drivers keep the DMA-BUF renderer, which is the fastest path. Variables the
     * user already set are not overwritten.
     */
    private static void initLinuxRendering() {
        if (!OperatingSystem.isLinux()) return;
        String session = System.getenv("XDG_SESSION_TYPE");
        if (System.getenv("WAYLAND_DISPLAY") == null && !"wayland".equalsIgnoreCase(session)) return;
        if (!Files.isDirectory(Path.of("/proc/driver/nvidia"))) return;
        try {
            MethodHandle setenv = Linker.nativeLinker().downcallHandle(
                    Linker.nativeLinker().defaultLookup().find("setenv").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT)
            );
            try (Arena arena = Arena.ofConfined()) {
                int result = (int) setenv.invokeExact(arena.allocateFrom("WEBKIT_DISABLE_DMABUF_RENDERER"), arena.allocateFrom("1"), 0);
                result |= (int) setenv.invokeExact(arena.allocateFrom("__NV_DISABLE_EXPLICIT_SYNC"), arena.allocateFrom("1"), 0);
                if (result != 0) LOGGER.warn("Failed to set WebKit rendering environment");
            }
        } catch (Throwable e) {
            LOGGER.warn("Failed to initialize Linux rendering: " + e.getMessage());
        }
    }

    /**
     * Sets the GLib program name, which Linux desktops use as the application id to match the window to its desktop
     * entry. Inside a Flatpak this is the Flatpak id, otherwise {@code nex-app}.
     */
    private static void initNativeAppName() {
        if (OperatingSystem.isLinux()) {
            try {
                SymbolLookup glib = SymbolLookup.libraryLookup("libglib-2.0.so.0", Arena.global());
                java.util.Optional<MemorySegment> gSetPrgnameSymbol = glib.find("g_set_prgname");
                if (gSetPrgnameSymbol.isPresent()) {
                    Linker linker = Linker.nativeLinker();
                    MethodHandle gSetPrgname = linker.downcallHandle(
                            gSetPrgnameSymbol.get(),
                            FunctionDescriptor.ofVoid(ValueLayout.ADDRESS)
                    );
                    try (Arena arena = Arena.ofConfined()) {
                        MemorySegment cString = arena.allocateFrom(linuxApplicationId());
                        gSetPrgname.invokeExact(cString);
                    }
                }
            } catch (Throwable e) {
                LOGGER.warn("Failed to initialize app name: " + e.getMessage());
            }
        }
    }

    private static String linuxApplicationId() {
        String flatpakId = System.getenv("FLATPAK_ID");
        return flatpakId != null && !flatpakId.isBlank() ? flatpakId : "nex-app";
    }

    /**
     * @return the update metadata URL given with {@code -uM}
     */
    public static String getUpdateMetaUrl() {
        return updateMetaUrl;
    }

    /**
     * @return {@code true} if NEX App runs in development mode ({@code -d})
     */
    public static boolean isDev() {
        return dev;
    }

    /**
     * @param useNativeFrame {@code true} to use the window frame of the operating system for new windows
     */
    public static void setUseNativeFrame(boolean useNativeFrame) {
        Main.nativeFrame = useNativeFrame;
    }

    /**
     * @return {@code true} if windows use the window frame of the operating system
     */
    public static boolean useNativeFrame() {
        return nativeFrame;
    }
}
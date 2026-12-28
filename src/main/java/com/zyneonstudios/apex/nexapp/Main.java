package com.zyneonstudios.apex.nexapp;

import com.zyneonstudios.apex.nexapp.app.NEXApp;
import com.zyneonstudios.apex.nexapp.app.instance.InstanceManager;
import com.zyneonstudios.apex.nexapp.app.instance.LaunchRequest;
import com.zyneonstudios.apex.nexapp.app.instance.MacFileEvents;
import com.zyneonstudios.apex.nexapp.integrations.packs.PendingPacks;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.ipc.commands.IpcCommands;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.metrics.Metrics;
import com.zyneonstudios.apex.nexapp.server.FrontendAssets;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import com.zyneonstudios.apex.nexapp.window.SkinEditorBridge;
import io.avaje.webview.Webview;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Entry point of NEX App.
 * <p>
 * Starts the single instance lock, the {@link NEXApp} and the IPC bridge ({@link IpcRouter}). There is no web
 * framework and no server: the windows load the bundled frontend through the app scheme of the webview
 * ({@link FrontendAssets}: {@code nex://localhost} on Linux and macOS, {@code https://nex.localhost} on Windows) and
 * call the backend only through the IPC bridge. The main window and the backend
 * start at the same time: the window shows a small loading page right away and loads the frontend as soon as the
 * backend is ready.
 * <p>
 * On macOS the first window has to be created on the first thread of the process, which also runs the Cocoa event
 * loop. The JVM therefore needs {@code -XstartOnFirstThread} there, everything else starts on a background thread and
 * hands the first window over with {@link #runOnFirstThread(Runnable)}. Files opened in the Finder don't come on the
 * command line there but as Apple Events, {@link MacFileEvents} receives them.
 */
public class Main {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("NEX App");

    /** Completes when the application is ready for windows. */
    private static final CompletableFuture<Void> ready = new CompletableFuture<>();
    /** The task the first thread runs once it is free, needed on macOS where the window loop owns the main thread. */
    private static final CompletableFuture<Runnable> firstThreadTask = new CompletableFuture<>();

    /** The directory the application keeps its data in. */
    private static Path appDirectory;
    /** The command line arguments. */
    private static String[] args;
    /** The running application. */
    private static NEXApp nexApp;
    /**
     * The address the windows load the UI from: a development server, else the app scheme; {@code null} until resolved.
     */
    private static String url = null;
    /** {@code true} in development mode. */
    private static boolean dev = false;
    /** {@code true} if the app quits shortly after the first page, to measure the startup ({@code --measureStartup}). */
    private static boolean measureStartup = false;
    /** How long the app keeps running after the first page with {@code --measureStartup}, in milliseconds. */
    private static final long MEASURE_STARTUP_GRACE = 2_000;
    /** {@code true} if the windows load the UI through the app scheme. */
    private static boolean appScheme = false;
    /** {@code true} if the windows use the frame of the system instead of the own one. */
    private static boolean nativeFrame = false;
    /** {@code true} once the application shuts down. */
    private static volatile boolean shutdown = false;
    /** The start mode, {@code se} opens the skin editor instead of the main window. */
    private static String mode = "";

    /**
     * Only static methods.
     */
    private Main() {
    }

    /**
     * Starts NEX App or hands the launch over to an already running instance.
     *
     * @param args the command line arguments, for example {@code -d} for the development mode or skin files to open
     */
    static void main(String[] args) {
        if (isHelp(args)) {
            printHelp();
            return;
        }
        Metrics.get().mark("main");
        Main.args = args;
        String[] launchArgs = args.clone();
        resolveArgs();
        Logger.setDebug(dev);
        if(url == null) {
            appScheme = true;
            url = Webview.assetOrigin(FrontendAssets.SCHEME);
        }
        if(!InstanceManager.claim(launchArgs)) {
            return;
        }
        Logger.writeToFile(getAppDirectory().resolve("logs"));
        if (dev) Metrics.get().enable(getAppDirectory().resolve("metrics"));
        if (dev && measureStartup) Metrics.get().onMark("firstPage", Main::stopAfterMeasurement);
        LaunchRequest launchRequest = LaunchRequest.parse(launchArgs, Path.of("").toAbsolutePath());
        if(launchRequest.skinEditor()) {
            mode = "se";
        }
        SkinEditorBridge.queueFiles(launchRequest.files());
        PendingPacks.add(launchRequest.packs());
        if(OperatingSystem.isMacOS()) {
            if(System.getenv("JAVA_STARTED_ON_FIRST_THREAD_" + ProcessHandle.current().pid()) == null) {
                LOGGER.error("NEX App has to be started with -XstartOnFirstThread on macOS");
            }
            MacFileEvents.install(Main::openFiles);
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
     * Starts the application, the main window and the IPC commands.
     */
    private static void start() {
        try {
            nexApp = new NEXApp();
            Metrics.get().mark("appCreated");
            InstanceManager.setHandler(nexApp::handleLaunchRequest);
            nexApp.setStartMode(mode);
            nexApp.launch();
            IpcRouter router = IpcRouter.get();
            IpcCommands.registerAll(router);
            router.setReady(true);
            ready.complete(null);
            Metrics.get().mark("backendReady");
        } catch (Throwable e) {
            ready.completeExceptionally(e);
            LOGGER.error("Failed to start NEX App: {}", e.getMessage(), e);
            stop(1);
        }
    }

    /**
     * Opens the files macOS sent to the app ({@link MacFileEvents}) as soon as the app is ready, like a launch forwarded
     * by a second process on the other systems.
     *
     * @param paths the opened files
     */
    private static void openFiles(List<Path> paths) {
        LaunchRequest request = LaunchRequest.ofFiles(paths);
        if (request.isEmpty()) return;
        Thread.ofVirtual().name("nex-open-files").start(() -> {
            try {
                ready.join();
            } catch (RuntimeException e) {
                return;
            }
            nexApp.handleLaunchRequest(request);
        });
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
     * @return {@code true} once the IPC commands are ready
     */
    public static boolean isReady() {
        return ready.isDone() && !ready.isCompletedExceptionally();
    }

    /**
     * Runs an action as soon as the IPC commands are ready, immediately if they already are.
     *
     * @param action the action
     */
    public static void onReady(Runnable action) {
        ready.thenRun(action);
    }

    /**
     * Stops the background services and exits the process. Only the first call has an effect.
     *
     * @param exitCode the exit code
     */
    public static synchronized void stop(int exitCode) {
        if(shutdown) return;
        shutdown = true;
        IpcRouter.get().setReady(false);
        if(nexApp!=null) {
            nexApp.shutdown();
        }
        Logger.close();
        System.exit(exitCode);
    }

    /**
     * @param args the command line arguments
     * @return {@code true} if {@code -h} or {@code --help} is among them
     */
    private static boolean isHelp(String[] args) {
        for (String arg : args) {
            if ("-h".equals(arg) || "--help".equals(arg)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Prints the command line options to the console, the only place the application writes to the standard output.
     * Nothing else starts: no instance lock, no log file, no window.
     */
    private static void printHelp() {
        String[] lines = {
                "NEX App",
                "",
                "Usage: nex-app [options] [skin files]",
                "",
                "Options:",
                "  -h, --help         Print this help and exit",
                "  -p, --path <dir>   Run in and store all data in <dir> instead of the default application directory",
                "  -se, --skinEditor  Open the skin editor instead of the main window",
                "  -nF, --nativeFrame Use the native window frame",
                "  -d, --dev          Development mode: debug logging and browser shortcuts",
                "  -v, --vite         Load the frontend from the Vite dev server (http://localhost:5278)",
                "  --measureStartup   With -d: quit two seconds after the first page is drawn (startup measurements)",
                "",
                "Skin files (.png, .nexskin) open in the skin editor, or in the running instance of the same directory."
        };
        for (String line : lines) {
            System.out.println(line);
        }
    }

    /**
     * Reads {@code -v/--vite}, {@code -d/--dev}, {@code -se/--skinEditor}, {@code -p/--path}, {@code -nF/--nativeFrame}
     * and {@code --measureStartup}.
     */
    private static void resolveArgs() {
        for(int i=0;i<args.length;i++) {
            switch (args[i]) {
                case "-v", "--vite" -> {
                    url = "http://localhost:5278";
                }
                case "-d", "--dev" -> dev = true;
                case "-se", "--skinEditor" -> mode = "se";
                case "-p", "--path" -> {
                    if (args.length > i + 1) {
                        appDirectory = Path.of(args[i + 1]).toAbsolutePath().normalize();
                        args[i] = "";
                        args[i + 1] = "";
                    }
                }
                case "-nF", "--nativeFrame" -> nativeFrame = true;
                case "--measureStartup" -> measureStartup = true;
            }
        }
    }

    /**
     * Quits the app {@link #MEASURE_STARTUP_GRACE} milliseconds after the first page, so the startup can be measured
     * many times in a row without anyone closing the window.
     */
    private static void stopAfterMeasurement() {
        Thread.ofPlatform().daemon().name("nex-measure-startup").start(() -> {
            try {
                Thread.sleep(MEASURE_STARTUP_GRACE);
            } catch (InterruptedException e) {
                return;
            }
            LOGGER.info("Startup measured, quitting");
            stop(0);
        });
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
     * @return the base URL of the frontend: the app scheme or the vite dev server
     */
    public static String getBaseUrl() {
        return url;
    }

    /**
     * @return the directory NEX App runs in and keeps its data in: the one given with {@code -p/--path} or the data
     * directory of the current operating system
     */
    public static Path getAppDirectory() {
        if (appDirectory != null) return appDirectory;
        String home = System.getProperty("user.home");
        return switch (OperatingSystem.current()) {
            case WINDOWS -> Path.of(environment("APPDATA", home), "Zyneon Apex", "NEX App");
            case MACOS -> Path.of(home, "Library", "Application Support", "Zyneon Apex", "NEX App");
            default -> Path.of(environment("XDG_DATA_HOME", Path.of(home, ".local", "share").toString()), "zyneonapex", "nex-app");
        };
    }

    /**
     * @param name     the environment variable
     * @param fallback the value if it is missing or blank
     * @return the value of the environment variable, else the fallback
     */
    private static String environment(String name, String fallback) {
        String value = System.getenv(name);
        return value != null && !value.isBlank() ? value : fallback;
    }

    /**
     * @return the application id on Linux, which the desktop matches with the desktop entry: the Flatpak id inside a
     * Flatpak, otherwise {@code nex-app}
     */
    public static String linuxApplicationId() {
        String flatpakId = System.getenv("FLATPAK_ID");
        return flatpakId != null && !flatpakId.isBlank() ? flatpakId : "nex-app";
    }

    /**
     * @return the arguments a restarted NEX App needs to run like this one: the app directory, if one was given with
     * {@code -p/--path}
     */
    public static List<String> restartArguments() {
        return appDirectory == null ? List.of() : List.of("-p", appDirectory.toString());
    }

    /**
     * @return {@code true} if NEX App runs in development mode ({@code -d})
     */
    public static boolean isDev() {
        return dev;
    }

    /**
     * Switches the development mode while the app runs. Debug logging and the updater follow at once; the developer
     * tools of a window follow when the window is restarted, and values read once at startup (such as the Discord
     * application) stay until the next start. The mode isn't saved: the next start uses {@code -d} again.
     *
     * @param dev {@code true} for the development mode
     */
    public static void setDev(boolean dev) {
        Main.dev = dev;
        Logger.setDebug(dev);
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
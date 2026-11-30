package com.zyneonstudios.apex.nexapp;

import com.zyneonstudios.apex.nexapp.main.InstanceManager;
import com.zyneonstudios.apex.nexapp.main.LaunchRequest;
import com.zyneonstudios.apex.nexapp.main.NEXApp;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import com.zyneonstudios.apex.nexapp.window.SkinEditorBridge;
import com.zyneonstudios.apex.nexapp.window.SplashWindow;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;

@SpringBootApplication
public class Main {

    private static final Duration WINDOW_TIMEOUT = Duration.ofSeconds(30);

    private static int port = 8274;
    private static String[] args;
    private static NEXApp nexApp;
    private static SpringApplication springApp;
    private static SplashWindow splashWindow;
    private static String url = null;
    private static String updateMetaUrl = null;
    private static boolean dev = false;
    private static boolean nativeFrame = false;
    private static volatile boolean shutdown = false;
    private static String mode = "";

    static void main(String[] args) {
        Main.args = args;
        String[] launchArgs = args.clone();
        resolveArgs();
        if(url == null) {
            url = "http://localhost:" + port;
        }
        initLinuxRendering();
        if(!InstanceManager.claim(port, launchArgs)) {
            return;
        }
        LaunchRequest launchRequest = LaunchRequest.parse(launchArgs, Path.of("").toAbsolutePath());
        if(launchRequest.skinEditor()) {
            mode = "se";
        }
        SkinEditorBridge.queueFiles(launchRequest.files());
        initNativeAppName();
        splashWindow = new SplashWindow();
        if(OperatingSystem.isMacOS()) {
            Thread.ofPlatform().name("nex-startup").start(Main::start);
            try {
                splashWindow.run();
            } catch (Throwable e) {
                System.err.println("Failed to start the macOS window loop. NEX App has to be started with -XstartOnFirstThread: " + e.getMessage());
                stop(1);
            }
            stop(0);
        } else {
            splashWindow.show();
            start();
        }
    }

    private static void start() {
        try {
            springApp = new SpringApplication(Main.class);
            springApp.setDefaultProperties(Map.of("server.port", String.valueOf(port), "server.address", "127.0.0.1"));
            nexApp = new NEXApp();
            InstanceManager.setHandler(nexApp::handleLaunchRequest);
            springApp.run(args);
            nexApp.setStartMode(mode);
            nexApp.launch();
            if(!nexApp.getWindow().awaitCreated(WINDOW_TIMEOUT)) {
                System.err.println("The main window did not open in time");
            }
        } catch (Throwable e) {
            System.err.println("Failed to start NEX App: " + e.getMessage());
            e.printStackTrace();
            stop(1);
        } finally {
            closeSplash();
        }
    }

    private static void closeSplash() {
        SplashWindow splash = splashWindow;
        if(splash != null) {
            try {
                splash.close();
            } catch (Exception e) {
                System.err.println("Failed to close the splash: " + e.getMessage());
            }
        }
    }

    public static synchronized void stop(int exitCode) {
        closeSplash();
        if(shutdown) return;
        shutdown = true;
        if(nexApp!=null) {
            nexApp.shutdown();
            if(nexApp.getWindow()!=null) {
                try {
                    nexApp.getWindow().loadUrl(getBaseUrl() + "/loader?shutdown=true");
                } catch (Exception e) {
                    System.err.println("Failed to load shutdown URL: " + e.getMessage());
                }
            }
            if(nexApp.getModuleLoader()!=null) {
                try {
                    nexApp.getModuleLoader().deactivateModules();
                    nexApp.getModuleLoader().unloadModules();
                } catch (Exception e) {
                    System.err.println("Failed to deactivate modules: " + e.getMessage());
                }
            }
        }
        System.exit(exitCode);
    }

    private static void resolveArgs() {
        for(int i=0;i<args.length;i++) {
            switch (args[i]) {
                case "-v", "--vite" -> url = "http://localhost:5278";
                case "-d", "--dev" -> dev = true;
                case "-se", "--skineditor" -> mode = "se";
                case "-u", "--url" -> {
                    if (args.length > i + 1) {
                        url = args[i + 1];
                        args[i] = "";
                        args[i + 1] = "";
                    }
                }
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

    public static String[] getArgs() {
        return args;
    }

    public static NEXApp getNEXApp() {
        return nexApp;
    }

    public static SpringApplication getSpringApp() {
        return springApp;
    }

    public static String getBaseUrl() {
        return url;
    }

    public static void setBaseUrl(String url) {
        Main.url = url;
    }

    public static int getPort() {
        return port;
    }

    public static Path getAppDirectory() {
        String home = System.getProperty("user.home");
        return switch (OperatingSystem.current()) {
            case WINDOWS -> Path.of(environment("APPDATA", home), "Zyneon Apex", "NEX App");
            case MACOS -> Path.of(home, "Library", "Application Support", "Zyneon Apex", "NEX App");
            default -> Path.of(environment("XDG_DATA_HOME", Path.of(home, ".local", "share").toString()), "zyneonapex", "nex-app");
        };
    }

    /** Location of the NEX App 3.0 data, only read for the migration */
    public static Path getLegacyDirectory() {
        String home = System.getProperty("user.home");
        Path base = switch (OperatingSystem.current()) {
            case WINDOWS -> Path.of(environment("LOCALAPPDATA", home));
            case MACOS -> Path.of(home, "Library", "Application Support");
            default -> Path.of(home, ".local", "share");
        };
        return base.resolve("Zyneon").resolve("NEXUS App");
    }

    private static String environment(String name, String fallback) {
        String value = System.getenv(name);
        return value != null && !value.isBlank() ? value : fallback;
    }

    private static void initLinuxRendering() {
        if (!OperatingSystem.isLinux()) return;
        String session = System.getenv("XDG_SESSION_TYPE");
        if (System.getenv("WAYLAND_DISPLAY") == null && !"wayland".equalsIgnoreCase(session)) return;
        try {
            MethodHandle setenv = Linker.nativeLinker().downcallHandle(
                    Linker.nativeLinker().defaultLookup().find("setenv").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT)
            );
            try (Arena arena = Arena.ofConfined()) {
                int result = (int) setenv.invokeExact(arena.allocateFrom("WEBKIT_DISABLE_DMABUF_RENDERER"), arena.allocateFrom("1"), 0);
                if (Files.isDirectory(Path.of("/proc/driver/nvidia"))) {
                    result |= (int) setenv.invokeExact(arena.allocateFrom("__NV_DISABLE_EXPLICIT_SYNC"), arena.allocateFrom("1"), 0);
                }
                if (result != 0) System.err.println("Failed to set WebKit rendering environment");
            }
        } catch (Throwable e) {
            System.err.println("Failed to initialize Linux rendering: " + e.getMessage());
        }
    }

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
                        MemorySegment cString = arena.allocateFrom("nex-app");
                        gSetPrgname.invokeExact(cString);
                    }
                }
            } catch (Throwable e) {
                System.err.println("Failed to initialize app name: " + e.getMessage());
            }
        }
    }

    public static String getUpdateMetaUrl() {
        return updateMetaUrl;
    }

    public static boolean isDev() {
        return dev;
    }

    public static void setUseNativeFrame(boolean useNativeFrame) {
        Main.nativeFrame = useNativeFrame;
    }

    public static boolean useNativeFrame() {
        return nativeFrame;
    }
}
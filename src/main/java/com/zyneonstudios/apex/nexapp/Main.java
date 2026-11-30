package com.zyneonstudios.apex.nexapp;

import com.zyneonstudios.apex.nexapp.main.InstanceManager;
import com.zyneonstudios.apex.nexapp.main.LaunchRequest;
import com.zyneonstudios.apex.nexapp.main.NEXApp;
import com.zyneonstudios.apex.nexapp.window.SkinEditorBridge;
import com.zyneonstudios.apex.nexapp.window.SplashWindow;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.Map;

@SpringBootApplication
public class Main {

    private static int port = 8274;
    private static String[] args;
    private static NEXApp nexApp;
    private static SpringApplication springApp;
    private static String url = "http://localhost:"+port;
    private static String updateMetaUrl = null;
    private static boolean dev = false;
    private static boolean nativeFrame = false;
    private static boolean shutdown = false;
    private static String mode = "";

    static void main(String[] args) {
        handleSplash(false);
        Main.args = args;
        String[] launchArgs = args.clone();
        resolveArgs();
        initLinuxRendering();
        if(!InstanceManager.claim(port, launchArgs)) {
            handleSplash(true);
            return;
        }
        LaunchRequest launchRequest = LaunchRequest.parse(launchArgs, Path.of("").toAbsolutePath());
        if(launchRequest.skinEditor()) {
            mode = "se";
        }
        SkinEditorBridge.queueFiles(launchRequest.files());
        springApp = new SpringApplication(Main.class);
        springApp.setHeadless(false);
        initNativeAppName();
        nexApp = new NEXApp();
        InstanceManager.setHandler(nexApp::handleLaunchRequest);
        springApp.setDefaultProperties(Map.of("server.port", String.valueOf(port), "server.address", "127.0.0.1"));
        springApp.run(args);
        nexApp.setStartMode(mode);
        nexApp.launch();
        handleSplash(true);
    }

    private static SplashWindow splashWindow = null;
    private static void handleSplash(boolean close) {
        try {
            if(close && splashWindow != null) {
                splashWindow.close();
                splashWindow = null;
            } else {
                if(splashWindow != null) {
                    handleSplash(true);
                }
                splashWindow = new SplashWindow();
                splashWindow.show();
            }
        } catch (Exception e) {
            System.err.println("Failed to handle splash (close: " + close + "): " + e.getMessage());
        }
    }

    public static void stop(int exitCode) {
        handleSplash(true);
        if(shutdown) return;
        shutdown = true;
        if(nexApp!=null) {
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
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        String home = System.getProperty("user.home");
        if (os.contains("win")) {
            String appData = System.getenv("APPDATA");
            return Path.of(appData != null && !appData.isBlank() ? appData : home, "Zyneon Apex", "NEX App");
        } else if (os.contains("mac")) {
            return Path.of(home, "Library", "Application Support", "Zyneon Apex", "NEX App");
        }
        String dataHome = System.getenv("XDG_DATA_HOME");
        return Path.of(dataHome != null && !dataHome.isBlank() ? dataHome : Path.of(home, ".local", "share").toString(), "zyneonapex", "nex-app");
    }

    /** Code extracted from NEX App 3.0 */
    public static Path getLegacyDirectory() {
        String appData;
        String os = System.getProperty("os.name").toLowerCase();
        if (os.contains("win")) {
            appData = System.getenv("LOCALAPPDATA");
        } else if (os.contains("mac")) {
            appData = System.getProperty("user.home") + "/Library/Application Support";
        } else {
            appData = System.getProperty("user.home") + "/.local/share";
        }
        Path folderPath = Paths.get(appData, "Zyneon/NEXUS App");
        try {
            Files.createDirectories(folderPath);
        } catch (Exception e) {
            throw new RuntimeException(e.getMessage());
        }
        return Path.of(folderPath.toString().replace("\\", "/"));
    }

    private static void initLinuxRendering() {
        if (!System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("linux")) return;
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
        if (System.getProperty("os.name").toLowerCase().contains("linux")) {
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
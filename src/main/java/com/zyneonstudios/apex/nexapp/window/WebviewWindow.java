package com.zyneonstudios.apex.nexapp.window;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.events.AppSetupEvent;
import com.zyneonstudios.apex.nexapp.events.PageLoadEvent;
import com.zyneonstudios.apex.nexapp.springboot.controllers.NotificationController;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import io.avaje.webview.Webview;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public class WebviewWindow {

    private static final Map<String, WebviewWindow> windows = new ConcurrentHashMap<>();
    private static final Object setupLock = new Object();
    private static final Duration CREATE_TIMEOUT = Duration.ofSeconds(30);
    private static volatile boolean setupDone = false;
    private static volatile Path iconFile;

    private final Map<UUID, PageLoadEvent> loadEvents = new ConcurrentHashMap<>();
    private final CompletableFuture<Webview> created = new CompletableFuture<>();
    private final boolean isBorderless = !Main.useNativeFrame();

    private volatile Webview webview = null;
    private String id;
    private String url = Main.getBaseUrl() + "/loader";
    private int width = 1280;
    private int height = 720;
    private boolean secondary;
    private volatile boolean restart = false;

    public WebviewWindow() {
        this("main");
    }

    public WebviewWindow(String id) {
        this.id = id;
        this.secondary = !id.equals("main");
        windows.put(this.id, this);
    }

    private String buildUrl() {
        return buildUrl(this.url);
    }

    private String buildUrl(String targetUrl) {
        if (targetUrl == null || targetUrl.isBlank()) return "";
        String mode = secondary ? "secondary" : "primary";
        return withParameter(withParameter(targetUrl, "borderless", String.valueOf(isBorderless)), "mode", mode);
    }

    private static String withParameter(String url, String key, String value) {
        if (url.matches("(?i).*[?&]" + key + "=[^&#]*.*")) {
            return url.replaceFirst("(?i)([?&])" + key + "=[^&#]*", "$1" + key + "=" + value);
        }
        int fragment = url.indexOf('#');
        String base = fragment >= 0 ? url.substring(0, fragment) : url;
        String hash = fragment >= 0 ? url.substring(fragment) : "";
        return base + (base.contains("?") ? "&" : "?") + key + "=" + value + hash;
    }

    public void launchWindow() {
        String startMode = Main.getNEXApp().getStartMode().toLowerCase();
        if (startMode.equals("se") || startMode.equals("skineditor")) {
            Main.getNEXApp().setStartMode("");
            windows.remove(this.id);
            id = SkinEditorBridge.WINDOW_ID;
            url = Main.getBaseUrl() + id;
            secondary = true;
            windows.put(id, this);
        }
        Thread.ofPlatform().name("nex-window-" + id).start(this::runWindow);
    }

    private void runWindow() {
        try {
            this.webview = Webview.builder()
                    .title("NEX App")
                    .minSize(1024, 576)
                    .width(width)
                    .height(height)
                    .enableDeveloperTools(Main.isDev())
                    .navigate(buildUrl())
                    .borderless(isBorderless, isBorderless)
                    .transparent(true)
                    .build();

            initWindowControls();
            initBindings();
            initIcon(this.webview);

            registerPageLoadEvent(new PageLoadEvent() {
                @Override
                public boolean execute() {
                    String target = buildUrl(url());
                    if (!target.equals(url())) loadUrl(target);
                    return true;
                }
            });

            created.complete(this.webview);
            this.webview.run();
        } catch (Throwable e) {
            created.completeExceptionally(e);
            System.err.println("Failed to launch the window " + id + ": " + e);
        } finally {
            if (!restart) {
                windows.remove(this.id, this);
                if (windows.isEmpty()) Main.stop(created.isCompletedExceptionally() ? 1 : 0);
            }
        }
    }

    public boolean awaitCreated(Duration timeout) {
        try {
            created.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    public static void initIcon(Webview webview) {
        try {
            Path icon = iconFile();
            if (icon != null) webview.setIcon(icon);
        } catch (Exception e) {
            System.err.println("Failed to load icon: " + e.getMessage());
        }
    }

    private static synchronized Path iconFile() throws IOException {
        if (iconFile != null) return iconFile;
        String resource = OperatingSystem.isWindows() ? "/icon.ico" : "/icon.png";
        try (InputStream iconStream = WebviewWindow.class.getResourceAsStream(resource)) {
            if (iconStream == null) return null;
            Path tempIcon = Files.createTempFile("nex-app-icon", resource.substring(resource.lastIndexOf('.')));
            tempIcon.toFile().deleteOnExit();
            Files.copy(iconStream, tempIcon, StandardCopyOption.REPLACE_EXISTING);
            iconFile = tempIcon;
        }
        return iconFile;
    }

    private void initWindowControls() {
        this.webview.bind("startWindowDrag", (_) -> {
            if (!Main.useNativeFrame()) this.webview.startWindowDrag();
            return null;
        });

        this.webview.bind("closeWindow", (_) -> {
            close();
            return null;
        });

        this.webview.bind("minimizeWindow", (_) -> {
            minimize();
            return null;
        });

        this.webview.bind("unminimizeWindow", (_) -> {
            unminimize();
            return null;
        });

        this.webview.bind("toggleMinimizeWindow", (_) -> {
            toggleMinimize();
            return null;
        });

        this.webview.bind("maximizeWindow", (_) -> {
            maximize();
            return null;
        });

        this.webview.bind("unmaximizeWindow", (_) -> {
            unmaximize();
            return null;
        });

        this.webview.bind("toggleMaximizeWindow", (_) -> {
            toggleMaximize();
            return null;
        });

        this.webview.bind("hideWindow", (_) -> {
            hide();
            return null;
        });

        this.webview.bind("showWindow", (_) -> {
            show();
            return null;
        });

        this.webview.bind("toggleHideWindow", (_) -> {
            toggleHidden();
            return null;
        });

        this.webview.bind("reloadWindow", (_) -> {
            reload();
            return null;
        });

        this.webview.bind("restartWindow", (_) -> {
            restart();
            return null;
        });

        this.webview.bind("update", (_) -> {
            if (NotificationController.getUpdater() != null) {
                Thread.ofPlatform().name("nex-update").start(() -> NotificationController.getUpdater().update());
            }
            return null;
        });
    }

    private void initBindings() {
        this.webview.bind("openSecondaryFrame", (path) -> {
            openSecondary(argument(path));
            return null;
        });

        this.webview.bind("pageLoadEvent", href -> {
            this.url = argument(href);
            for (PageLoadEvent event : loadEvents.values()) {
                event.url(this.url);
                boolean proceed = event.execute();
                event.url(null);
                if (!proceed) break;
            }
            return null;
        });

        this.webview.bind("toggleNativeWindow", (_) -> {
            Main.setUseNativeFrame(!Main.useNativeFrame());
            for (WebviewWindow window : new ArrayList<>(windows.values())) {
                window.restart();
            }
            return null;
        });

        this.webview.bind("reloadAll", (_) -> {
            for (WebviewWindow window : windows.values()) {
                if (window != this) window.reload();
            }
            return null;
        });

        this.webview.bind("openOldWindow", (_) -> {
            WebviewWindow oldWindow = windows.get("old");
            if (oldWindow != null) {
                oldWindow.focus();
            } else {
                oldWindow = new WebviewWindow("old");
                oldWindow.loadUrl("https://cnad.pages.dev");
                oldWindow.launchWindow();
            }
            return null;
        });

        this.webview.bind("setup", (_) -> {
            Thread.ofPlatform().name("nex-setup").start(this::runSetup);
            return null;
        });

        if (secondary) {
            this.webview.bind("reloadMain", (_) -> {
                WebviewWindow main = windows.get("main");
                if (main != null) main.reload();
                return null;
            });

            this.webview.bind("openMain", (_) -> {
                openMain();
                return null;
            });
        }

        this.webview.bind("openUrl", (args) -> {
            OperatingSystem.openAsync(argument(args));
            return null;
        });

        SkinEditorBridge.register(this.webview);
    }

    private void runSetup() {
        synchronized (setupLock) {
            if (!setupDone) {
                for (AppSetupEvent event : Main.getNEXApp().getSetupEvents()) {
                    if (!event.execute()) {
                        Main.stop(-1);
                        return;
                    }
                }
                setupDone = true;
            }
        }
        eval("finishIntro();");
    }

    private static String argument(String args) {
        if (args == null) return "";
        return args.replaceAll("^\\s*\\[\\s*\"?|\"?\\s*]\\s*$", "").trim();
    }

    public static WebviewWindow getWindow(String id) {
        return windows.get(id);
    }

    public static WebviewWindow openSecondary(String path) {
        WebviewWindow window = windows.get(path);
        if (window == null) {
            window = new WebviewWindow(path);
            window.setSize(1024, 576);
            window.loadUrl(Main.getBaseUrl() + path);
            window.launchWindow();
        } else {
            window.focus();
        }
        return window;
    }

    public static WebviewWindow openMain() {
        WebviewWindow window = windows.get("main");
        if (window == null) {
            window = new WebviewWindow();
            Main.getNEXApp().registerMainWindow(window);
            window.launchWindow();
        } else {
            window.focus();
        }
        return window;
    }

    public void focus() {
        Webview view = webview;
        if (view == null) return;
        view.showWindow();
        unminimize();
    }

    public void eval(String script) {
        Webview view = webview;
        if (view != null) view.eval(script);
    }

    public void loadUrl(String url) {
        this.url = url;
        Webview view = webview;
        if (view != null) view.navigate(buildUrl());
    }

    public void close() {
        Webview view = webview;
        if (view != null) view.close();
    }

    public void reload() {
        Webview view = webview;
        if (view != null) view.navigate(buildUrl());
    }

    public void restart() {
        restart = true;
        windows.remove(this.id, this);
        WebviewWindow window = new WebviewWindow(this.id);
        window.loadUrl(this.url);
        window.setSize(this.width, this.height);
        if (!secondary) Main.getNEXApp().registerMainWindow(window);
        window.launchWindow();
        Thread.ofPlatform().name("nex-window-restart").start(() -> {
            window.awaitCreated(CREATE_TIMEOUT);
            close();
        });
    }

    public String getId() {
        return id;
    }

    public String getUrl() {
        return url;
    }

    public void setSize(int width, int height) {
        this.width = width;
        this.height = height;
        Webview view = webview;
        if (view != null) view.setSize(width, height);
    }

    public void setWidth(int width) {
        setSize(width, this.height);
    }

    public void setHeight(int height) {
        setSize(this.width, height);
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public void maximize() {
        Webview view = webview;
        if (view != null) view.maximizeWindow();
    }

    public void unmaximize() {
        Webview view = webview;
        if (view != null) view.unmaximizeWindow();
    }

    public boolean isMaximized() {
        Webview view = webview;
        return view != null && view.isMaximized();
    }

    public void toggleMaximize() {
        if (isMaximized()) unmaximize();
        else maximize();
    }

    public void minimize() {
        Webview view = webview;
        if (view != null) view.minimizeWindow();
    }

    public void unminimize() {
        Webview view = webview;
        if (view == null) return;
        if (OperatingSystem.isWindows()) view.minimizeWindow();
        view.showWindow();
        view.unminimizeWindow();
    }

    public boolean isMinimized() {
        Webview view = webview;
        return view != null && view.isMinimized();
    }

    public void toggleMinimize() {
        if (isMinimized()) unminimize();
        else minimize();
    }

    public void hide() {
        Webview view = webview;
        if (view != null) view.hideWindow();
    }

    public void show() {
        unminimize();
    }

    public boolean isHidden() {
        Webview view = webview;
        return view != null && view.isHidden();
    }

    public boolean toggleHidden() {
        if (isHidden()) show();
        else hide();
        return isHidden();
    }

    public boolean isSecondary() {
        return secondary;
    }

    public boolean isBorderless() {
        return isBorderless;
    }

    public Webview getWebview() {
        return webview;
    }

    public void registerPageLoadEvent(PageLoadEvent event) {
        loadEvents.put(event.uuid(), event);
    }
}

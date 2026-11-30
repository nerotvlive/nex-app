package com.zyneonstudios.apex.nexapp.window;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.events.AppSetupEvent;
import com.zyneonstudios.apex.nexapp.events.PageLoadEvent;
import com.zyneonstudios.apex.nexapp.springboot.controllers.NotificationController;
import io.avaje.webview.Webview;

import java.awt.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public class WebviewWindow {

    private static final Map<String,WebviewWindow> windows = new ConcurrentHashMap<>();
    private static final AtomicBoolean setupDone = new AtomicBoolean(false);

    private Webview webview = null;
    private final HashMap<UUID, PageLoadEvent> loadEvents = new HashMap<>();


    private String id;
    private String url = Main.getBaseUrl() + "/loader";
    private int width;
    private int height;
    private boolean secondary = false;
    private final boolean isBorderless =  !Main.useNativeFrame();
    private boolean restart = false;

    public WebviewWindow() {
        this("main");
    }

    public WebviewWindow(String id) {
        this.width = 1280;
        this.height = 720;
        this.id = id;
        if(!this.id.equals("main")) {
            this.secondary = true;
        }
        windows.put(this.id, this);
    }

    private String buildUrl() {
        return buildUrl(null);
    }

    private String buildUrl(String targetUrl) {
        String url = (targetUrl == null || targetUrl.isBlank()) ? this.url : targetUrl;
        if (url == null) return "";

        String lowerUrl = url.toLowerCase();

        if (!lowerUrl.contains("?borderless=") && !lowerUrl.contains("&borderless=")) {
            url += (url.contains("?") ? "&" : "?") + "borderless=" + isBorderless;
            lowerUrl = url.toLowerCase();
        } else {
            url = url.replaceFirst("(\\?|&)borderless=[^&]+", "$1borderless=" + isBorderless);
        }

        String mode = (id == null || id.isBlank() || id.equals("main")) ? "primary" : "secondary";
        if (!lowerUrl.contains("?mode=") && !lowerUrl.contains("&mode=")) {
            url += (url.contains("?") ? "&" : "?") + "mode=" + mode;
        } else {
            url = url.replaceFirst("(\\?|&)mode=[^&]+", "$1mode=" + mode);
        }

        return url;
    }

    @SuppressWarnings("all")
    public void launchWindow() {
        if(Main.getNEXApp().getStartMode().toLowerCase().equals("se")||Main.getNEXApp().getStartMode().toLowerCase().equals("skineditor")) {
            Main.getNEXApp().setStartMode("");
            windows.remove(this.id);
            id = SkinEditorBridge.WINDOW_ID;
            url = Main.getBaseUrl()+id;
            secondary = true;
            windows.put(id, this);
        }
        try {
            Thread.ofPlatform().start(() -> {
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
                            String params = "";
                            if(!url().toLowerCase().contains("borderless="+isBorderless)) {
                                params += "borderless="+isBorderless;
                            }

                            String mode = (id == null || id.isBlank() || id.equals("main")) ? "primary" : "secondary";
                            if(!url().toLowerCase().contains("mode="+mode)) {
                                params += "&mode="+mode;
                            }

                            if(!params.isBlank()) {
                                if(url().contains("?")) {
                                    params = "&"+params;
                                } else {
                                    params = "?"+params;
                                }
                                String newUrl = url()+params;
                                loadUrl(newUrl);
                            }
                            return true;
                        }
                    });

                    this.webview.run();

                    if(!restart) {
                        windows.remove(this.id);
                        if (windows.isEmpty()) {
                            Main.stop(0);
                        }
                    }
                } catch (Throwable e) {
                    throw new RuntimeException("Failed to launch native WebView", e);
                }
            });
        } catch (Exception e) {
            throw new RuntimeException("Failed to launch native WebView", e);
        }
    }

    public static void initIcon(Webview webview) {
        try {
            var iconStream = WebviewWindow.class.getResourceAsStream("/icon.ico");
            if (iconStream != null) {
                Path tempIcon = Files.createTempFile("icon", ".ico");
                tempIcon.toFile().deleteOnExit();
                try (iconStream) {
                    Files.copy(iconStream, tempIcon, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                webview.setIcon(tempIcon);
            }
        } catch (IOException e) {
            if(System.getProperty("os.name").toLowerCase().contains("windows")) {
                System.err.println("Failed to load icon: " + e.getMessage());
            }
        }
    }

    private void initWindowControls() {
        this.webview.bind("startWindowDrag", (_) -> {
            if(Main.useNativeFrame()) {
                return null;
            }
            this.webview.startWindowDrag();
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
            if(NotificationController.getUpdater()!=null) {
                CompletableFuture.runAsync(() -> NotificationController.getUpdater().update());
            }
            return null;
        });
    }

    private void initBindings() {
        this.webview.bind("openSecondaryFrame", (path) -> {
            openSecondary(path.replace("[\"","").replace("\"]",""));
            return null;
        });

        webview.bind("pageLoadEvent", href -> {
            href = href.replace("[\"","").replace("\"]","");
            this.url = href;
            for(PageLoadEvent event : loadEvents.values()) {
                event.url(this.url);
                if(!event.execute()) {
                    break;
                }
                event.url(null);
            }
            return null;
        });

        webview.bind("toggleNativeWindow", (_) -> {
            Main.setUseNativeFrame(!Main.useNativeFrame());
            ArrayList<WebviewWindow> windows = new ArrayList<>(WebviewWindow.windows.values());
            for(WebviewWindow window : windows) {
                window.restart();
            }
            return null;
        });

        this.webview.bind("reloadAll", (_) -> {
            for(WebviewWindow window : windows.values()) {
                if(window != this) {
                    window.reload();
                }
            }
            return null;
        });

        this.webview.bind("openOldWindow", (_) -> {
            if(windows.containsKey("old")) {
                WebviewWindow toolWindow = windows.get("old");
                toolWindow.webview.showWindow();
                toolWindow.unminimize();
            } else {
                WebviewWindow oldWindow = new WebviewWindow("old");
                oldWindow.loadUrl("https://cnad.pages.dev");
                oldWindow.launchWindow();
            }
            return null;
        });

        this.webview.bind("setup", (_) -> {
            if(setupDone.get()) {
                webview.eval("finishIntro();");
                return null;
            }
            boolean success = true;
            for(AppSetupEvent event : Main.getNEXApp().getSetupEvents()) {
                if(!event.execute()) {
                    success = false;
                    break;
                }
            }
            if(success) {
                setupDone.set(true);
                webview.eval("finishIntro();");
            } else {
                Main.stop(-1);
            }
            return null;
        });

        if(secondary) {
            this.webview.bind("reloadMain", (_) -> {
                if(windows.containsKey("main")) {
                    windows.get("main").reload();
                }
                return null;
            });

            this.webview.bind("openMain", (_) -> {
                openMain();
                return null;
            });
        }

        this.webview.bind("openUrl", (args) -> {
            if (args != null && !args.isBlank()) {
                String cleanUrl = args.replaceAll("[\\[\\]\"]", "").trim();
                Thread.ofPlatform().start(() -> {
                    try {
                        String os = System.getProperty("os.name").toLowerCase();
                        if (os.contains("win")) {
                            new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", cleanUrl).start();
                        } else if (os.contains("mac")) {
                            new ProcessBuilder("open", cleanUrl).start();
                        } else {
                            new ProcessBuilder("xdg-open", cleanUrl).start();
                        }
                    } catch (IOException e) {
                        System.err.println("[openUrl] Error: " + e.getMessage());
                    }
                });
            }
            return null;
        });

        SkinEditorBridge.register(this.webview);
    }

    public static WebviewWindow getWindow(String id) {
        return windows.get(id);
    }

    public static WebviewWindow openSecondary(String path) {
        WebviewWindow window = windows.get(path);
        if(window == null) {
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
        if(window == null) {
            window = new WebviewWindow();
            window.launchWindow();
        } else {
            window.focus();
        }
        return window;
    }

    public void focus() {
        if(webview == null) {
            return;
        }
        webview.showWindow();
        unminimize();
    }

    public void loadUrl(String url) {
        this.url = url;
        if(webview != null) {
            webview.navigate(buildUrl());
        }
    }

    public void close() {
        webview.close();
    }

    public void reload() {
        webview.navigate(buildUrl());
    }

    public void restart() {
        restart = true;
        windows.remove(this.id);

        WebviewWindow window = new WebviewWindow(this.id);
        window.loadUrl(this.url);
        window.setSize(this.width, this.height);
        if(!secondary) {
            Main.getNEXApp().registerMainWindow(window);
        }
        window.launchWindow();

        close();
    }

    public String getUrl() {
        return url;
    }

    public void setSize(Dimension dimension) {
        setSize(dimension.width, dimension.height);
    }

    public void setSize(int width, int height) {
        this.width = width;
        this.height = height;
        if(webview != null) {
            webview.setSize(width,height);
        }
    }

    public void setWidth(int width) {
        setSize(width,this.height);
    }

    public void setHeight(int height) {
        setSize(width,height);
    }

    public Dimension getSize() {
        return new Dimension(width, height);
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public void maximize() {
        webview.maximizeWindow();
    }

    public void unmaximize() {
        webview.unmaximizeWindow();
    }

    public boolean isMaximized() {
        return webview.isMaximized();
    }

    public void toggleMaximize() {
        if(isMaximized()) {
            unmaximize();
        } else {
            maximize();
        }
    }

    public void minimize() {
        webview.minimizeWindow();
    }

    public void unminimize() {
        minimize();
        webview.showWindow();
        webview.unminimizeWindow();
    }

    public boolean isMinimized() {
        return webview.isMinimized();
    }

    public void toggleMinimize() {
        if(isMinimized()) {
            unminimize();
        } else {
            minimize();
        }
    }

    public void hide() {
        webview.hideWindow();
    }

    public void show() {
        unminimize();
    }

    public boolean isHidden() {
        return webview.isHidden();
    }

    public boolean toggleHidden() {
        if(isHidden()) {
            show();
        } else {
            hide();
        }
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
package com.zyneonstudios.apex.nexapp.window;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.auth.AccountManager;
import com.zyneonstudios.apex.nexapp.events.PageLoadEvent;
import com.zyneonstudios.apex.nexapp.logging.LogEntry;
import com.zyneonstudios.apex.nexapp.logging.LogLevel;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.notifications.NotificationService;
import com.zyneonstudios.apex.nexapp.utils.Json;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import io.avaje.webview.Webview;
import io.avaje.webview.WebviewBinding;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * A NEX App window showing the frontend, either in a native webview or in a browser tab connected to the local server.
 * <p>
 * Every native window runs its webview on its own thread. Windows are identified by an id: {@code main} for the main
 * window, the frontend path for secondary windows (for example {@code /skineditor}). The window registers the
 * JavaScript bindings the frontend uses for the window controls, the setup, the logger and the skin editor. If the
 * frontend comes from another server (the online version, started with {@code -u}), the window passes the local API
 * as URL parameter {@code api}, so the page talks to this app right away.
 * <p>
 * Browser tabs: a browser showing the frontend while the app runs (the development server or the official web
 * version connected to the app) registers as a remote window with {@link #connectRemote(String, boolean, Consumer)}.
 * It gets the same bindings, called over HTTP, and every window operation, like {@link #loadUrl(String)} or
 * {@link #call(String, Object...)}, reaches it through a {@link WindowPeer}. New window functions therefore only need
 * a {@link WindowPeer} method and, if the frontend calls them, a {@link #bind(String, WebviewBinding)} here. Remote
 * windows are kept apart from the native ones: they don't keep the app running and can't be found by their path.
 * <p>
 * Frontend logging: the binding {@code nexLog(level, source, message, stackTrace)} logs through the {@link Logger}
 * with the source prefixed by {@code ui/}. New warnings and errors are pushed to every window as
 * {@code window.nexLogReceived(entry)}, changed notifications as {@code window.nexNotificationsChanged()} and changed
 * accounts as {@code window.nexAuthChanged()}.
 */
public class WebviewWindow {

    private static final Logger LOGGER = Logger.get("Window");

    private static final Map<String, WebviewWindow> windows = new ConcurrentHashMap<>();
    private static final Map<String, WebviewWindow> remoteWindows = new ConcurrentHashMap<>();
    private static final Pattern FUNCTION_NAME = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Duration CREATE_TIMEOUT = Duration.ofSeconds(30);
    private static final String LOADING_PAGE = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><style>"
            + "html,body{margin:0;height:100%;overflow:hidden;background:#202020}"
            + "body{display:flex;align-items:center;justify-content:center}"
            + "i{width:2.5rem;height:2.5rem;box-sizing:border-box;border-radius:50%;border:.25rem solid #ffffff1a;border-top-color:#8400ff;"
            + "opacity:0;animation:s 1s linear infinite,f .3s .15s forwards}"
            + "@keyframes s{to{rotate:360deg}}@keyframes f{to{opacity:1}}"
            + "</style></head><body><i></i></body></html>";
    private static volatile Path iconFile;

    private final Map<UUID, PageLoadEvent> loadEvents = new ConcurrentHashMap<>();
    private final CompletableFuture<Webview> created = new CompletableFuture<>();
    private final boolean isBorderless = !Main.useNativeFrame();
    private final Map<String, WebviewBinding> bindings = new ConcurrentHashMap<>();
    private final String token;

    private volatile Webview webview = null;
    private volatile WindowPeer peer = null;
    private String id;
    private String url = Main.getBaseUrl() + "/";
    private int width = 1280;
    private int height = 720;
    private boolean secondary;
    private volatile boolean restart = false;

    /** Creates the main window. It opens with {@link #launchWindow()}. */
    public WebviewWindow() {
        this("main");
    }

    /**
     * Creates a window. It opens with {@link #launchWindow()}.
     *
     * @param id {@code main} for the main window, otherwise the frontend path of the secondary window
     */
    public WebviewWindow(String id) {
        this.id = id;
        this.secondary = !id.equals("main");
        this.token = null;
        windows.put(this.id, this);
    }

    private WebviewWindow(String path, boolean secondary, WindowPeer peer) {
        byte[] secret = new byte[32];
        RANDOM.nextBytes(secret);
        this.id = "remote-" + UUID.randomUUID();
        this.secondary = secondary;
        this.token = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        this.url = Main.getBaseUrl() + (path == null || path.isBlank() ? "/" : path);
        this.peer = peer;
        initWindowControls();
        initBindings();
    }

    /**
     * Registers a browser tab as remote window. It gets the bindings of a native window, see
     * {@link #invokeRemote(String, String, String, String)}, and receives every window operation as JSON command.
     *
     * @param path      the frontend path the tab shows
     * @param secondary {@code true} if the tab shows a secondary window
     * @param sender    delivers a JSON command to the tab
     * @return the remote window, its {@link #getId()} and {@link #getRemoteToken()} identify the tab in later calls
     */
    public static WebviewWindow connectRemote(String path, boolean secondary, Consumer<String> sender) {
        WebviewWindow window = new WebviewWindow(path, secondary, new RemoteWindowPeer(sender));
        remoteWindows.put(window.id, window);
        return window;
    }

    /**
     * Removes a remote window after its browser tab disconnected.
     *
     * @param id the id of the remote window
     */
    public static void disconnectRemote(String id) {
        remoteWindows.remove(id);
    }

    /**
     * Runs a binding for a remote window.
     *
     * @param id    the id of the remote window
     * @param token the secret of the remote window
     * @param name  the binding
     * @param args  the arguments as JSON array
     * @return the JSON result of the binding, {@code null} if it has none
     * @throws IllegalArgumentException if the window, the secret or the binding is unknown
     * @throws Exception                if the binding failed
     */
    public static String invokeRemote(String id, String token, String name, String args) throws Exception {
        WebviewWindow window = id == null ? null : remoteWindows.get(id);
        if (window == null || token == null || !MessageDigest.isEqual(window.token.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8))) {
            throw new IllegalArgumentException("Unknown window");
        }
        WebviewBinding binding = name == null ? null : window.bindings.get(name);
        if (binding == null) throw new IllegalArgumentException("Unknown binding " + name);
        try {
            return binding.apply(args == null ? "[]" : args);
        } catch (Exception | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * @return the secret of a remote window, {@code null} for native windows
     */
    public String getRemoteToken() {
        return token;
    }

    /**
     * @return the names of the bindings of this window
     */
    public Set<String> getBindingNames() {
        return Set.copyOf(bindings.keySet());
    }

    /**
     * @return {@code true} if the window is a browser tab
     */
    public boolean isRemote() {
        return token != null;
    }

    /**
     * Registers a JavaScript binding, a global function the frontend can call. Native windows bind it in the webview,
     * remote windows call it over HTTP.
     *
     * @param name    the name of the function on {@code window}
     * @param binding the handler, gets the arguments as JSON array and returns a JSON result or {@code null}
     */
    public void bind(String name, WebviewBinding binding) {
        bindings.put(name, binding);
        Webview view = webview;
        if (view != null && !isRemote()) view.bind(name, binding);
    }

    static boolean isFunctionName(String name) {
        return name != null && FUNCTION_NAME.matcher(name).matches();
    }

    private static Collection<WebviewWindow> allWindows() {
        return Stream.concat(windows.values().stream(), remoteWindows.values().stream()).toList();
    }

    private String buildUrl() {
        return buildUrl(this.url);
    }

    private String buildUrl(String targetUrl) {
        if (targetUrl == null || targetUrl.isBlank()) return "";
        String mode = secondary ? "secondary" : "primary";
        if (isRemote()) return secondary ? withParameter(targetUrl, "mode", mode) : targetUrl;
        String target = withParameter(withParameter(targetUrl, "borderless", String.valueOf(isBorderless)), "mode", mode);
        if (targetUrl.startsWith(Main.getBaseUrl()) && !isLocalUrl(Main.getBaseUrl())) {
            target = withParameter(target, "api", "http://localhost:" + Main.getPort());
        }
        return target;
    }

    private static boolean isLocalUrl(String url) {
        try {
            String host = URI.create(url).getHost();
            return host == null || host.equalsIgnoreCase("localhost") || host.equals("127.0.0.1") || host.equals("[::1]") || host.equals("::1");
        } catch (IllegalArgumentException e) {
            return true;
        }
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

    /**
     * Opens the window on its own thread, on macOS the first window on the first thread of the process. If the local
     * server isn't ready yet, the window opens right away with a small loading page and loads the frontend as soon as
     * the server is ready.
     */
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
        Runnable task = this::runWindow;
        if (!Main.runOnFirstThread(task)) Thread.ofPlatform().name("nex-window-" + id).start(task);
    }

    private void runWindow() {
        try {
            boolean earlyStart = !Main.isServerReady();
            Webview.Builder builder = Webview.builder()
                    .title("NEX App")
                    .minSize(1024, 576)
                    .width(width)
                    .height(height)
                    .enableDeveloperTools(Main.isDev())
                    .borderless(isBorderless, isBorderless)
                    .transparent(true);
            this.webview = earlyStart ? builder.html(LOADING_PAGE).build() : builder.navigate(buildUrl()).build();
            this.peer = new NativeWindowPeer(this.webview);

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

            if (earlyStart) Main.onServerReady(this::reload);
            created.complete(this.webview);
            this.webview.run();
        } catch (Throwable e) {
            created.completeExceptionally(e);
            LOGGER.error("Failed to launch the window " + id + ": " + e);
        } finally {
            if (!restart) {
                windows.remove(this.id, this);
                if (windows.isEmpty()) Main.stop(created.isCompletedExceptionally() ? 1 : 0);
            }
        }
    }

    /**
     * Waits until the native window exists.
     *
     * @param timeout how long to wait at most
     * @return {@code true} if the window was created in time
     */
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

    /**
     * Sets the NEX App icon, {@code .ico} on Windows and {@code .png} everywhere else.
     *
     * @param webview the webview
     */
    public static void initIcon(Webview webview) {
        try {
            Path icon = iconFile();
            if (icon != null) webview.setIcon(icon);
        } catch (Exception e) {
            LOGGER.warn("Failed to load icon: " + e.getMessage());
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
        bind("startWindowDrag", (_) -> {
            WindowPeer view = peer;
            if (view != null) view.startDrag();
            return null;
        });

        bind("closeWindow", (_) -> {
            close();
            return null;
        });

        bind("minimizeWindow", (_) -> {
            minimize();
            return null;
        });

        bind("unminimizeWindow", (_) -> {
            unminimize();
            return null;
        });

        bind("toggleMinimizeWindow", (_) -> {
            toggleMinimize();
            return null;
        });

        bind("maximizeWindow", (_) -> {
            maximize();
            return null;
        });

        bind("unmaximizeWindow", (_) -> {
            unmaximize();
            return null;
        });

        bind("toggleMaximizeWindow", (_) -> {
            toggleMaximize();
            return null;
        });

        bind("hideWindow", (_) -> {
            hide();
            return null;
        });

        bind("showWindow", (_) -> {
            show();
            return null;
        });

        bind("toggleHideWindow", (_) -> {
            toggleHidden();
            return null;
        });

        bind("reloadWindow", (_) -> {
            reload();
            return null;
        });

        bind("restartWindow", (_) -> {
            restart();
            return null;
        });

        bind("update", (_) -> {
            Thread.ofPlatform().name("nex-update").start(() -> Main.getNEXApp().getUpdater().update());
            return null;
        });
    }

    private void initBindings() {
        bind("openSecondaryFrame", (path) -> {
            String target = argument(path);
            if (isRemote()) peer.openWindow(Main.getBaseUrl() + target + (target.contains("?") ? "&" : "?") + "mode=secondary");
            else openSecondary(target);
            return null;
        });

        bind("pageLoadEvent", href -> {
            this.url = argument(href);
            for (PageLoadEvent event : loadEvents.values()) {
                event.url(this.url);
                boolean proceed = event.execute();
                event.url(null);
                if (!proceed) break;
            }
            return null;
        });

        bind("toggleNativeWindow", (_) -> {
            Main.setUseNativeFrame(!Main.useNativeFrame());
            for (WebviewWindow window : new ArrayList<>(windows.values())) {
                window.restart();
            }
            return null;
        });

        bind("reloadAll", (_) -> {
            for (WebviewWindow window : allWindows()) {
                if (window != this) window.reload();
            }
            return null;
        });

        bind("openOldWindow", (_) -> {
            if (isRemote()) {
                peer.openWindow("https://cnad.pages.dev");
                return null;
            }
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

        bind("setup", (_) -> {
            Main.getNEXApp().getSetup().thenRun(() -> call("finishIntro"));
            return null;
        });

        if (secondary) {
            bind("reloadMain", (_) -> {
                for (WebviewWindow window : allWindows()) {
                    if (!window.isSecondary() && (window.isRemote() || window.id.equals("main"))) window.reload();
                }
                return null;
            });

            bind("openMain", (_) -> {
                if (isRemote()) peer.openWindow(Main.getBaseUrl() + "/");
                else openMain();
                return null;
            });
        }

        bind("openUrl", (args) -> {
            peer.openWindow(argument(args));
            return null;
        });

        bind("nexLog", (args) -> {
            List<?> params = Json.arguments(args);
            String message = Json.argument(params, 2);
            if (message == null) return null;
            String source = Json.argument(params, 1);
            LogLevel level = LogLevel.parse(Json.argument(params, 0), LogLevel.INFO);
            Logger.dispatch(new LogEntry(System.currentTimeMillis(), level, "ui/" + (source == null || source.isBlank() ? id : source), message, Json.argument(params, 3)), true);
            return null;
        });

        SkinEditorBridge.register(this);
        TextFileBridge.register(this);
    }

    /**
     * Runs a script in every open native window. Browser tabs ignore scripts, prefer {@link #callAll(String, Object...)}.
     *
     * @param script the JavaScript
     */
    public static void evalAll(String script) {
        for (WebviewWindow window : windows.values()) {
            try {
                window.eval(script);
            } catch (RuntimeException ignored) {
            }
        }
    }

    /**
     * Calls a global function of the page in every open window, native windows and browser tabs.
     *
     * @param function the name of the function on {@code window}
     * @param args     the arguments, sent as JSON
     */
    public static void callAll(String function, Object... args) {
        for (WebviewWindow window : allWindows()) {
            try {
                window.call(function, args);
            } catch (RuntimeException ignored) {
            }
        }
    }

    /**
     * Pushes new warnings and errors of the {@link Logger} and changes of the notifications to the open windows.
     *
     * @param notifications the notifications of the notification panel
     */
    public static void forwardToWindows(NotificationService notifications) {
        notifications.addListener(() -> callAll("nexNotificationsChanged"));
        Logger.addListener(entry -> {
            if (!entry.level().isAtLeast(LogLevel.WARN) || entry.source().startsWith("ui/")) return;
            callAll("nexLogReceived", entry);
        });
    }

    /**
     * Tells the open windows whenever the accounts, the active account or the sign in state change, so they can reload
     * the authentication status.
     *
     * @param accounts the account manager
     */
    public static void forwardToWindows(AccountManager accounts) {
        accounts.addListener(() -> callAll("nexAuthChanged"));
    }

    private static String argument(String args) {
        if (args == null) return "";
        return args.replaceAll("^\\s*\\[\\s*\"?|\"?\\s*]\\s*$", "").trim();
    }

    /**
     * @param id the window id
     * @return the open native window or {@code null}
     */
    public static WebviewWindow getWindow(String id) {
        return windows.get(id);
    }

    /**
     * Opens a secondary window or focuses it if it's already open.
     *
     * @param path the frontend path, also used as window id
     * @return the window
     */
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

    /**
     * Opens the main window or focuses it if it's already open.
     *
     * @return the main window
     */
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

    /** Brings the window to the front. */
    public void focus() {
        WindowPeer view = peer;
        if (view != null) view.focus();
    }

    /**
     * Runs a script in the page, ignored while the webview doesn't exist and in browser tabs. Prefer
     * {@link #call(String, Object...)}, which works everywhere.
     *
     * @param script the JavaScript
     */
    public void eval(String script) {
        WindowPeer view = peer;
        if (view != null) view.eval(script);
    }

    /**
     * Calls a global function of the page if the page defines it, ignored while the window doesn't exist.
     *
     * @param function the name of the function on {@code window}
     * @param args     the arguments, sent as JSON
     */
    public void call(String function, Object... args) {
        WindowPeer view = peer;
        if (view != null) view.call(function, args);
    }

    /**
     * @param url the page to show, the window parameters are added automatically
     */
    public void loadUrl(String url) {
        this.url = url;
        WindowPeer view = peer;
        if (view != null) view.navigate(buildUrl());
    }

    /** Closes the window. The application quits when the last native window was closed. */
    public void close() {
        WindowPeer view = peer;
        if (view != null) view.close();
    }

    /** Loads the current page again. */
    public void reload() {
        WindowPeer view = peer;
        if (view != null) view.navigate(buildUrl());
    }

    /**
     * Replaces the window with a new one, for example after switching between native and custom frame. The old window closes once the new one exists.
     */
    public void restart() {
        if (isRemote()) {
            reload();
            return;
        }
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

    /**
     * @return the window id
     */
    public String getId() {
        return id;
    }

    /**
     * @return the current page
     */
    public String getUrl() {
        return url;
    }

    /**
     * @param width  the width in pixels
     * @param height the height in pixels
     */
    public void setSize(int width, int height) {
        this.width = width;
        this.height = height;
        WindowPeer view = peer;
        if (view != null) view.setSize(width, height);
    }

    /**
     * @param width the width in pixels
     */
    public void setWidth(int width) {
        setSize(width, this.height);
    }

    /**
     * @param height the height in pixels
     */
    public void setHeight(int height) {
        setSize(this.width, height);
    }

    /**
     * @return the width in pixels
     */
    public int getWidth() {
        return width;
    }

    /**
     * @return the height in pixels
     */
    public int getHeight() {
        return height;
    }

    /** Maximizes the window. */
    public void maximize() {
        WindowPeer view = peer;
        if (view != null) view.maximize();
    }

    /** Restores the window from the maximized state. */
    public void unmaximize() {
        WindowPeer view = peer;
        if (view != null) view.unmaximize();
    }

    /**
     * @return {@code true} if the window is maximized
     */
    public boolean isMaximized() {
        WindowPeer view = peer;
        return view != null && view.isMaximized();
    }

    /** Maximizes or restores the window. */
    public void toggleMaximize() {
        if (isMaximized()) unmaximize();
        else maximize();
    }

    /** Minimizes the window. */
    public void minimize() {
        WindowPeer view = peer;
        if (view != null) view.minimize();
    }

    /** Restores and shows the window. */
    public void unminimize() {
        WindowPeer view = peer;
        if (view != null) view.unminimize();
    }

    /**
     * @return {@code true} if the window is minimized
     */
    public boolean isMinimized() {
        WindowPeer view = peer;
        return view != null && view.isMinimized();
    }

    /** Minimizes or restores the window. */
    public void toggleMinimize() {
        if (isMinimized()) unminimize();
        else minimize();
    }

    /** Hides the window. */
    public void hide() {
        WindowPeer view = peer;
        if (view != null) view.hide();
    }

    /** Shows the window. */
    public void show() {
        unminimize();
    }

    /**
     * @return {@code true} if the window is hidden
     */
    public boolean isHidden() {
        WindowPeer view = peer;
        return view != null && view.isHidden();
    }

    /**
     * Hides or shows the window.
     *
     * @return {@code true} if the window is hidden afterwards
     */
    public boolean toggleHidden() {
        if (isHidden()) show();
        else hide();
        return isHidden();
    }

    /**
     * @return {@code true} for every window except the main window
     */
    public boolean isSecondary() {
        return secondary;
    }

    /**
     * @return {@code true} if the window draws its own frame
     */
    public boolean isBorderless() {
        return isBorderless;
    }

    /**
     * @return the webview or {@code null} while it doesn't exist and for browser tabs
     */
    public Webview getWebview() {
        return webview;
    }

    /**
     * @param event runs whenever the window loaded a page
     */
    public void registerPageLoadEvent(PageLoadEvent event) {
        loadEvents.put(event.uuid(), event);
    }
}

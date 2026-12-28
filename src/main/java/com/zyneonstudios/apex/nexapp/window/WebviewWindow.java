package com.zyneonstudios.apex.nexapp.window;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.app.NEXApp;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.metrics.Metrics;
import com.zyneonstudios.apex.nexapp.server.FrontendAssets;
import com.zyneonstudios.apex.nexapp.auth.AccountManager;
import com.zyneonstudios.apex.nexapp.events.PageLoadEvent;
import com.zyneonstudios.apex.nexapp.logging.LogEntry;
import com.zyneonstudios.apex.nexapp.logging.LogLevel;
import com.zyneonstudios.apex.nexapp.downloads.DownloadManager;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.notifications.NotificationService;
import com.zyneonstudios.apex.nexapp.updater.Updater;
import com.zyneonstudios.apex.nexapp.utils.Json;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import io.avaje.webview.Backdrop;
import io.avaje.webview.DownloadDecision;
import io.avaje.webview.DownloadRequest;
import io.avaje.webview.Permission;
import io.avaje.webview.PermissionDecision;
import io.avaje.webview.TitleBar;
import io.avaje.webview.Webview;
import io.avaje.webview.AsyncWebviewBinding;
import io.avaje.webview.WebviewBinding;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * A NEX App window showing the frontend in a native webview.
 * <p>
 * Every window runs its webview on its own thread. Windows are identified by an id: {@code main} for the main
 * window, the frontend path for secondary windows (for example {@code /skineditor}). The window registers the
 * JavaScript bindings the frontend uses for the window controls, the logger and the skin editor, and the
 * IPC binding of the {@link IpcRouter}, through which the page calls every backend command. Bindings only exist in
 * native windows, there are no browser tabs connected to the app.
 * <p>
 * Frontend logging: the binding {@code nexLog(level, source, message, stackTrace)} logs through the {@link Logger}
 * with the source prefixed by {@code ui/}. New warnings and errors are pushed to every window as
 * {@code window.nexLogReceived(entry)}, changed notifications as {@code window.nexNotificationsChanged()} and changed
 * accounts as {@code window.nexAuthChanged()}.
 */
public class WebviewWindow {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Window");

    /** The open windows by id. */
    private static final Map<String, WebviewWindow> windows = new ConcurrentHashMap<>();
    /** A valid JavaScript function name. */
    private static final Pattern FUNCTION_NAME = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");
    /** How long creating a webview may take. */
    private static final Duration CREATE_TIMEOUT = Duration.ofSeconds(30);
    /** The stack size of the UI threads, independent of {@code -Xss}: the native webview code needs a deep stack. */
    private static final long WINDOW_STACK_SIZE = 8L * 1024 * 1024;
    /** The page shown while the UI loads. */
    private static final String LOADING_PAGE = "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><style>"
            + "html,body{margin:0;height:100%;overflow:hidden;background:#202020}"
            + "body{display:flex;align-items:center;justify-content:center}"
            + "i{width:2.5rem;height:2.5rem;box-sizing:border-box;border-radius:50%;border:.25rem solid #ffffff1a;border-top-color:#8400ff;"
            + "opacity:0;animation:s 1s linear infinite,f .3s .15s forwards}"
            + "@keyframes s{to{rotate:360deg}}@keyframes f{to{opacity:1}}"
            + "</style></head><body><i></i></body></html>";
    /** The window icon extracted to a file, {@code null} until needed. */
    private static volatile Path iconFile;

    /** The page load events by id. */
    private final Map<UUID, PageLoadEvent> loadEvents = new ConcurrentHashMap<>();
    /** Completes when the webview exists. */
    private final CompletableFuture<Webview> created = new CompletableFuture<>();
    /** {@code true} if the window draws its own frame. */
    private final boolean isBorderless = !Main.useNativeFrame();

    /** The webview, {@code null} until it exists. */
    private volatile Webview webview = null;
    /** The id of the window. */
    private String id;
    /** The address the window loads. */
    private String url = Main.getBaseUrl() + "/";
    /** The width of the main window when it opens, in pixels. */
    private static final int MAIN_WIDTH = 1280;
    /** The height of the main window when it opens, in pixels. */
    private static final int MAIN_HEIGHT = 720;
    /** The width of a secondary window when it opens, in pixels. */
    private static final int SECONDARY_WIDTH = 1024;
    /** The height of a secondary window when it opens, in pixels. */
    private static final int SECONDARY_HEIGHT = 576;
    /** The width of the window. */
    private int width = MAIN_WIDTH;
    /** The height of the window. */
    private int height = MAIN_HEIGHT;
    /** {@code true} for a secondary window. */
    private boolean secondary;
    /** {@code true} while the window restarts, so closing it doesn't stop the application. */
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
        windows.put(this.id, this);
    }

    /**
     * Registers a JavaScript binding, a global function the frontend can call.
     *
     * @param name    the name of the function on {@code window}
     * @param binding the handler, gets the arguments as JSON array and returns a JSON result or {@code null}
     */
    public void bind(String name, WebviewBinding binding) {
        Webview view = webview;
        if (view != null) view.bind(name, binding);
    }

    /**
     * Registers an asynchronous JavaScript binding: the promise in the page settles when the returned stage completes.
     *
     * @param name    the name of the function on {@code window}
     * @param binding the handler, gets the arguments as JSON array, runs on the UI thread and has to return at once
     */
    public void bindAsync(String name, AsyncWebviewBinding binding) {
        Webview view = webview;
        if (view != null) view.bindAsync(name, binding);
    }

    /**
     * Calls a global function of the page if the page defines it.
     *
     * @param view     the webview of the window
     * @param function the name of the function on {@code window}
     * @param args     the arguments, sent as JSON
     * @throws IllegalArgumentException if the name is not a function name
     */
    private static void callFunction(Webview view, String function, Object... args) {
        if (!isFunctionName(function)) throw new IllegalArgumentException("Invalid function name: " + function);
        String arguments = Arrays.stream(args).map(arg -> Json.mapper().writeValueAsString(arg)).collect(Collectors.joining(","));
        String script = "window." + function + "&&window." + function + "(" + arguments + ");";
        view.dispatch(() -> view.eval(script));
    }

    /**
     * Shows the window again and takes it out of the minimized state.
     *
     * @param view the webview of the window
     */
    private static void restore(Webview view) {
        if (OperatingSystem.isWindows()) view.minimizeWindow();
        view.showWindow();
        view.unminimizeWindow();
    }

    /**
     * Brings the window to the front.
     *
     * @param view the webview of the window
     */
    private static void showAndRestore(Webview view) {
        view.showWindow();
        restore(view);
    }

    /**
     * @return {@code true} if the main window comes back with its size, position and maximized state, which the
     * personal appearance settings control; it counts from the next start of the window
     */
    private static boolean isRememberWindow() {
        NEXApp app = Main.getNEXApp();
        return app == null || app.getSettings().getBool(NEXApp.REMEMBER_WINDOW_SETTING);
    }

    /**
     * @return {@code true} if the skin editor window comes back with its size, position and maximized state, which the
     * skin editor settings control; it counts from the next start of the window
     */
    private static boolean isRememberSkinEditorWindow() {
        NEXApp app = Main.getNEXApp();
        return app == null || app.getSettings().getBool(NEXApp.REMEMBER_SKIN_EDITOR_WINDOW_SETTING);
    }

    /**
     * Decides what a page may do on its own: only the app itself may read the clipboard, everything else (camera,
     * microphone, location, notifications and so on) is denied without asking.
     *
     * @param origin     the address of the page that asks
     * @param permission what it asks for
     * @return the decision
     */
    private static PermissionDecision decidePermission(String origin, Permission permission) {
        boolean ownPage = origin != null && origin.startsWith(Main.getBaseUrl());
        if (permission == Permission.CLIPBOARD_READ && ownPage) {
            return PermissionDecision.ALLOW;
        }
        LOGGER.debug("Denied the permission " + permission + " to a page");
        return PermissionDecision.DENY;
    }

    /**
     * Decides about a download that the page starts. Files the frontend makes itself ({@code blob:} and {@code data:}
     * addresses, for example exported themes without a save dialog) are saved like the web view does it, downloads of
     * other addresses are cancelled: the download manager of the app is the only way to fetch files.
     *
     * @param request what the page wants to download
     * @return the decision
     */
    private static DownloadDecision decideDownload(DownloadRequest request) {
        String address = request.url();
        if (address != null && (address.startsWith("blob:") || address.startsWith("data:"))) {
            return DownloadDecision.defaultBehavior();
        }
        LOGGER.warn("Blocked a download of the page: " + request.fileName());
        return DownloadDecision.cancel();
    }

    /**
     * Opens a page in the default browser. Addresses without host are taken from the base URL of the frontend, links
     * that are not web links are blocked.
     *
     * @param url the page, on the base URL of the frontend or an external website
     */
    private static void openLink(String url) {
        String target = url != null && url.startsWith("/") && !url.startsWith("//") ? Main.getBaseUrl() + url : url;
        if (!OperatingSystem.isWebLink(target)) {
            LOGGER.warn("Blocked opening a link that is not a web link: " + target);
            return;
        }
        OperatingSystem.openAsync(target);
    }

    /**
     * @param name a name
     * @return {@code true} if it is a valid JavaScript function name
     */
    static boolean isFunctionName(String name) {
        return name != null && FUNCTION_NAME.matcher(name).matches();
    }

    /** @return a copy of the open windows */
    private static Collection<WebviewWindow> allWindows() {
        return List.copyOf(windows.values());
    }

    /** @return the address of the window with the window parameters */
    private String buildUrl() {
        return buildUrl(this.url);
    }

    /**
     * @param targetUrl an address
     * @return it with the window parameters, empty if it is blank
     */
    private String buildUrl(String targetUrl) {
        if (targetUrl == null || targetUrl.isBlank()) return "";
        String mode = secondary ? "secondary" : "primary";
        return withParameter(withParameter(targetUrl, "borderless", String.valueOf(isBorderless)), "mode", mode);
    }

    /**
     * @param url   an address
     * @param key   a query parameter
     * @param value its value
     * @return the address with the parameter set
     */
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
        if (!Main.runOnFirstThread(task)) Thread.ofPlatform().name("nex-window-" + id).stackSize(WINDOW_STACK_SIZE).start(task);
    }

    /** Creates the webview and runs its window loop until it closes. */
    private void runWindow() {
        markPhase("windowStart");
        try {
            Webview.Builder builder = Webview.builder()
                    .dataDirectory(WebviewData.directory())
                    .title("NEX App")
                    .minSize(1024, 576)
                    .width(width)
                    .height(height)
                    .backdrop(Backdrop.AUTO)
                    .enableDeveloperTools(Main.isDev())
                    .browserShortcuts(Main.isDev())
                    .applicationId(Main.linuxApplicationId())
                    .onPermission(WebviewWindow::decidePermission)
                    .onDownload(WebviewWindow::decideDownload)
                    .borderless(isBorderless, isBorderless)
                    .userAgent("Zyneon-NEXApp/"+Main.getNEXApp().getVersion()+" ("+OperatingSystem.current()+")");

            if (!secondary && isRememberWindow()) {
                builder.rememberWindow("main");
            } else if (SkinEditorBridge.WINDOW_ID.equals(id) && isRememberSkinEditorWindow()) {
                builder.rememberWindow("skinEditor");
            }
            if (Main.usesAppScheme()) builder.assets(FrontendAssets.SCHEME, FrontendAssets::handle);
            this.webview = builder.build();
            markPhase("windowCreated");
            this.webview.onPageLoaded(this::markPageLoaded);
            boolean earlyStart = !Main.isReady();
            if (earlyStart) webview.setHTML(LOADING_PAGE);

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

            if (earlyStart) Main.onReady(this::loadFirstPage);
            else loadFirstPage();
            created.complete(this.webview);
            this.webview.run();
        } catch (Throwable e) {
            created.completeExceptionally(e);
            LOGGER.error("Failed to launch the window " + id + ": " + e);
            MissingWebview.explainIfMissing(e);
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

    /**
     * @return the window icon as file
     * @throws IOException if it can't be extracted
     */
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

    /** Registers the bindings of the window buttons: close, minimize, maximize, move and resize. */
    private void initWindowControls() {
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

        bind("resetWindowSize", (_) -> {
            resetSize();
            return null;
        });

        bind("centerWindow", (_) -> {
            center();
            return null;
        });

        bind("windowPlacementSupported", (_) -> String.valueOf(Webview.isWindowPlacementSupported()));

        bind("pointerPosition", (_) -> NativePointer.position());

        bind("movePointer", (args) -> {
            String[] values = argument(args).split("\\s*,\\s*");
            if (values.length < 2) return "false";
            try {
                return String.valueOf(NativePointer.move(Double.parseDouble(values[0]), Double.parseDouble(values[1])));
            } catch (NumberFormatException e) {
                return "false";
            }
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

    /** Registers the general bindings of the window. */
    private void initBindings() {
        bind("openSecondaryFrame", (path) -> {
            String target = argument(path);
            openSecondary(target);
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

        bind("setDevMode", (args) -> {
            boolean enabled = Boolean.parseBoolean(Json.argument(Json.arguments(args), 0));
            if (enabled == Main.isDev()) return null;
            Main.setDev(enabled);
            LOGGER.info("Development mode switched " + (enabled ? "on" : "off") + " while running");
            for (WebviewWindow window : new ArrayList<>(windows.values())) {
                window.restart();
            }
            return null;
        });

        bind("toggleNativeWindow", (_) -> {
            Main.setUseNativeFrame(!Main.useNativeFrame());
            if (Main.getNEXApp() != null) Main.getNEXApp().getSettings().set(NEXApp.NATIVE_FRAME_SETTING, Main.useNativeFrame());
            for (WebviewWindow window : new ArrayList<>(windows.values())) {
                window.restart();
            }
            return null;
        });

        bind("setNativeTitlebar", (args) -> {
            applyTitleBar(Json.arguments(args));
            return null;
        });

        bind("reloadAll", (_) -> {
            for (WebviewWindow window : allWindows()) {
                if (window != this) window.reload();
            }
            return null;
        });

        if (secondary) {
            bind("reloadMain", (_) -> {
                for (WebviewWindow window : allWindows()) {
                    if (!window.isSecondary() && window.id.equals("main")) window.reload();
                }
                return null;
            });

            bind("openMain", (_) -> {
                openMain();
                return null;
            });
        }

        IpcRouter.get().install(this);

        if (Main.isDev()) {
            bind("openDevTools", (_) -> {
                Webview view = webview;
                if (view != null) view.openDevTools();
                return null;
            });
        }

        bind("accountSettings", (_) -> {
            NEXApp app = Main.getNEXApp();
            AccountManager manager = app == null ? null : app.getAccountManager();
            return Json.mapper().writeValueAsString(Map.of(
                    "rememberAvailable", manager != null && manager.canRememberCredentials(),
                    "remember", manager != null && manager.isRememberCredentials()));
        });

        bind("setRememberAccounts", (args) -> {
            NEXApp app = Main.getNEXApp();
            if (app != null) {
                boolean remember = Boolean.parseBoolean(argument(args));
                Thread.ofPlatform().daemon().name("nex-remember-accounts").start(() -> app.setRememberAccounts(remember));
            }
            return null;
        });

        bind("getRememberWindow", (_) -> String.valueOf(isRememberWindow()));

        bind("setRememberWindow", (args) -> {
            NEXApp app = Main.getNEXApp();
            if (app != null) app.getSettings().set(NEXApp.REMEMBER_WINDOW_SETTING, Boolean.parseBoolean(argument(args)));
            return null;
        });

        bind("getRememberSkinEditorWindow", (_) -> String.valueOf(isRememberSkinEditorWindow()));

        bind("setRememberSkinEditorWindow", (args) -> {
            NEXApp app = Main.getNEXApp();
            if (app != null) app.getSettings().set(NEXApp.REMEMBER_SKIN_EDITOR_WINDOW_SETTING, Boolean.parseBoolean(argument(args)));
            return null;
        });

        bind("openUrl", (args) -> {
            openLink(argument(args));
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
        ThemeBridge.register(this);
    }

    /**
     * Runs a script in every open window. Prefer {@link #callAll(String, Object...)}.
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
     * Calls a global function of the page in every open window.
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

    /**
     * Tells the open windows whenever the update state changes, for example when a new build was released while the
     * app runs or a downloaded update is ready, so they can reload the app status.
     *
     * @param updater the updater
     */
    public static void forwardToWindows(Updater updater) {
        updater.addListener(() -> callAll("nexStatusChanged"));
    }

    /**
     * Tells the open windows whenever download groups are added, started, finished or removed, so the download
     * indicator and the download page update at once instead of at their next poll.
     *
     * @param downloads the download manager
     */
    public static void forwardToWindows(DownloadManager downloads) {
        downloads.addListener(() -> callAll("nexDownloadsChanged"));
    }

    /**
     * Colors the title bar of the native window frame, if the system supports it. Does nothing in a window with the own
     * frame.
     *
     * @param params the caption and the text color as hex colors, empty to use the system colors again
     */
    private void applyTitleBar(List<?> params) {
        Webview view = webview;
        if (view == null || isBorderless || !Webview.isTitleBarStyleSupported()) return;
        Integer caption = parseColor(Json.argument(params, 0));
        Integer text = parseColor(Json.argument(params, 1));
        view.setTitleBar(caption == null || text == null ? TitleBar.SYSTEM : TitleBar.of(caption, text));
    }

    /**
     * @param color a hex color like {@code #1a2b3c}, may be {@code null}
     * @return the RGB value, or {@code null} if the text is no hex color
     */
    private static Integer parseColor(String color) {
        if (color == null || !color.matches("#[0-9a-fA-F]{6}")) return null;
        return Integer.parseInt(color.substring(1), 16);
    }

    /**
     * @param args the arguments of a binding call as JSON array
     * @return the first argument as text
     */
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
        Webview view = webview;
        if (view != null) showAndRestore(view);
    }

    /**
     * Runs a script in the page, ignored while the webview doesn't exist. Prefer
     * {@link #call(String, Object...)}, which works everywhere.
     *
     * @param script the JavaScript
     */
    public void eval(String script) {
        Webview view = webview;
        if (view != null) view.dispatch(() -> view.eval(script));
    }

    /**
     * Calls a global function of the page if the page defines it, ignored while the window doesn't exist.
     *
     * @param function the name of the function on {@code window}
     * @param args     the arguments, sent as JSON
     */
    public void call(String function, Object... args) {
        Webview view = webview;
        if (view != null) callFunction(view, function, args);
    }

    /**
     * @param url the page to show, the window parameters are added automatically
     */
    public void loadUrl(String url) {
        this.url = url;
        Webview view = webview;
        if (view != null) view.navigate(buildUrl());
    }

    /** Closes the window. The application quits when the last native window was closed. */
    public void close() {
        Webview view = webview;
        if (view != null) view.close();
    }

    /**
     * Loads the first page of the window, the frontend.
     */
    private void loadFirstPage() {
        markPhase("firstNavigate");
        reload();
    }

    /**
     * Marks when a page finished loading: the first time is when the library shows the window ({@code windowShown}),
     * the first page of the app is {@code appLoaded}.
     *
     * @param url the address of the loaded page
     */
    private void markPageLoaded(String url) {
        markPhase("windowShown");
        if (url != null && url.startsWith(Main.getBaseUrl())) markPhase("appLoaded");
    }

    /**
     * Marks a startup phase of this window for the measurements, with {@code secondary} in front of the name for a
     * secondary window ({@code windowStart} becomes {@code secondaryWindowStart}).
     *
     * @param name the phase of the main window
     */
    private void markPhase(String name) {
        String phase = secondary ? "secondary" + Character.toUpperCase(name.charAt(0)) + name.substring(1) : name;
        Metrics.get().mark(phase);
    }

    /** Loads the current page again. */
    public void reload() {
        Webview view = webview;
        if (view != null) view.navigate(buildUrl());
    }

    /**
     * Replaces the window with a new one, for example after switching between native and custom frame. The old window closes once the new one exists.
     */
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
        Webview view = webview;
        if (view != null) view.setSize(width, height);
    }

    /** Centers the window on its screen. Does nothing where the system doesn't let apps place their windows. */
    public void center() {
        Webview view = webview;
        if (view != null && Webview.isWindowPlacementSupported()) view.center();
    }

    /** Restores the size a window of this kind opens with and leaves the maximized state. */
    public void resetSize() {
        unmaximize();
        if (secondary) {
            setSize(SECONDARY_WIDTH, SECONDARY_HEIGHT);
        } else {
            setSize(MAIN_WIDTH, MAIN_HEIGHT);
        }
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
        Webview view = webview;
        if (view != null) view.maximizeWindow();
    }

    /** Restores the window from the maximized state. */
    public void unmaximize() {
        Webview view = webview;
        if (view != null) view.unmaximizeWindow();
    }

    /**
     * @return {@code true} if the window is maximized
     */
    public boolean isMaximized() {
        Webview view = webview;
        return view != null && view.isMaximized();
    }

    /** Maximizes or restores the window. */
    public void toggleMaximize() {
        if (isMaximized()) unmaximize();
        else maximize();
    }

    /** Minimizes the window. */
    public void minimize() {
        Webview view = webview;
        if (view != null) view.minimizeWindow();
    }

    /** Restores and shows the window. */
    public void unminimize() {
        Webview view = webview;
        if (view != null) restore(view);
    }

    /**
     * @return {@code true} if the window is minimized
     */
    public boolean isMinimized() {
        Webview view = webview;
        return view != null && view.isMinimized();
    }

    /** Minimizes or restores the window. */
    public void toggleMinimize() {
        if (isMinimized()) unminimize();
        else minimize();
    }

    /** Hides the window. */
    public void hide() {
        Webview view = webview;
        if (view != null) view.hideWindow();
    }

    /** Shows the window. */
    public void show() {
        unminimize();
    }

    /**
     * @return {@code true} if the window is hidden
     */
    public boolean isHidden() {
        Webview view = webview;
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
     * @return the webview or {@code null} while it doesn't exist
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

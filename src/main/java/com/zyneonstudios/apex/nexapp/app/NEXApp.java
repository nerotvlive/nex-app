package com.zyneonstudios.apex.nexapp.app;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.app.instance.LaunchRequest;
import com.zyneonstudios.apex.nexapp.auth.AccountManager;
import com.zyneonstudios.apex.nexapp.auth.CredentialStore;
import com.zyneonstudios.apex.nexapp.auth.MicrosoftAuthenticator;
import com.zyneonstudios.apex.nexapp.data.JsonStorage;
import com.zyneonstudios.apex.nexapp.downloads.DownloadManager;
import com.zyneonstudios.apex.nexapp.events.AppSetupEvent;
import com.zyneonstudios.apex.nexapp.integrations.discord.DiscordPresence;
import com.zyneonstudios.apex.nexapp.integrations.discord.DiscordRichPresence;
import com.zyneonstudios.apex.nexapp.integrations.packs.PackLink;
import com.zyneonstudios.apex.nexapp.integrations.packs.PendingPacks;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.InstanceRunner;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.InstanceSettings;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstances;
import com.zyneonstudios.apex.nexapp.ipc.commands.CurseforgeCommands;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.minecraft.MinecraftLauncher;
import com.zyneonstudios.apex.nexapp.minecraft.MinecraftPaths;
import com.zyneonstudios.apex.nexapp.minecraft.MinecraftSession;
import com.zyneonstudios.apex.nexapp.modules.ModuleLoader;
import com.zyneonstudios.apex.nexapp.notifications.NotificationService;
import com.zyneonstudios.apex.nexapp.updater.Updater;
import com.zyneonstudios.apex.nexapp.window.SkinEditorBridge;
import com.zyneonstudios.apex.nexapp.window.WebviewWindow;
import tools.jackson.databind.node.ObjectNode;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/**
 * The running NEX App: its version, settings and data, the main window, the accounts, the updater and the
 * integrations.
 * <p>
 * Created once by {@link Main} and available through {@link Main#getNEXApp()}. Everything that needs the network or
 * slow system services is started in the background by {@link #launch()}, so the window opens as fast as possible.
 */
public class NEXApp {

    private static final Logger LOGGER = Logger.get("NEX App");

    /**
     * How long a forwarded launch waits for a new window before bringing it to the front: a window opened for another
     * process doesn't come to the front by itself, so it would stay behind the main window.
     */
    private static final Duration LAUNCH_WINDOW_TIMEOUT = Duration.ofSeconds(10);

    /** The settings path of the window frame choice, {@code true} for the frame of the operating system. */
    public static final String NATIVE_FRAME_SETTING = "settings.window.nativeFrame";

    /** The setting that lets the main window come back with its size, position and maximized state. */
    public static final String REMEMBER_WINDOW_SETTING = "settings.window.remember";

    /** The setting that lets the skin editor window come back with its size, position and maximized state. */
    public static final String REMEMBER_SKIN_EDITOR_WINDOW_SETTING = "settings.window.skinEditor.remember";

    /** The settings path of the Discord Rich Presence switch, {@code true} to show the activity in Discord. */
    public static final String DISCORD_SETTING = "settings.privacy.discordRichPresence";

    /** The settings path of the switch that keeps sign-ins across restarts. */
    public static final String REMEMBER_ACCOUNTS_SETTING = "settings.privacy.rememberAccounts";

    private final JsonStorage settings = new JsonStorage(Main.getAppDirectory().resolve("data").resolve("settings.json").toFile());
    /** Shared game files and runtime preferences for the desktop launcher. */
    private final MinecraftLauncher minecraft = new MinecraftLauncher(Main.getAppDirectory().resolve("minecraft"),
            slot -> settings.getString(slot.setting()));
    /** The default settings of all game instances. */
    private final InstanceSettings instanceSettings = new InstanceSettings(settings);
    /** The game instances, each described by the files in its own folder and collected in a local Zyndex. */
    private final LocalInstances instances = new LocalInstances(
            Main.getAppDirectory().resolve("data").resolve("instanceFolders.json"),
            () -> instanceSettings.root(Main.getAppDirectory().resolve("instances")));
    /** Prepares and starts the game instances. */
    private final InstanceRunner instanceRunner = new InstanceRunner(instances, instanceSettings, minecraft);
    private final Map<UUID, AppSetupEvent> appSetupEvents = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Set<UUID> executedSetupEvents = Collections.synchronizedSet(new HashSet<>());
    private final CompletableFuture<Void> setup = new CompletableFuture<>();
    private final Updater updater;

    private volatile WebviewWindow window;
    private boolean launched = false;
    private String version = "0.0.0";
    private String versionName = "Unknown";
    private String versionType = "unstable";
    private String versionChannel = Updater.DEFAULT_CHANNEL;
    private String versionBuild = "0";
    private String curseforgeToken = "";
    private String discordAppId = null;
    private String microsoftClientId = null;
    private String mode = "";

    private DiscordRichPresence discordRichPresence;

    /** Decides what Discord shows, {@code null} without a Discord application id. */
    private DiscordPresence discordPresence;
    private ModuleLoader moduleLoader;
    private JsonStorage data;
    private AccountManager accountManager;
    private CompletableFuture<ObjectNode> notificationsLoaded = CompletableFuture.completedFuture(null);
    private NotificationService notifications;

    /**
     * Reads the build information and the settings and prepares the main window. Doesn't touch the network.
     */
    public NEXApp() {
        MinecraftPaths paths = minecraft.paths();
        try {
            for (Path path : List.of(paths.versions(), paths.assets(), paths.libraries(), paths.runtimes())) {
                Files.createDirectories(path);
            }
        } catch (IOException e) {
            LOGGER.error("Could not prepare the shared Minecraft directories", e);
        }
        initTempFolder();
        initResourceData();
        initSettings();
        updater = new Updater(versionChannel, versionBuild);
        WebviewWindow.forwardToWindows(updater);
        WebviewWindow.forwardToWindows(DownloadManager.INSTANCE);
        CurseforgeCommands.setApiKey(curseforgeToken);
        registerMainWindow(new WebviewWindow());
        initDiscord();
    }
    
    /**
     * Deletes a directory with everything inside.
     *
     * @param directory the directory
     * @throws IOException if a file can't be deleted
     */
    private static void deleteDirectory(Path directory) throws IOException {
        try (Stream<Path> files = Files.walk(directory)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
        }
    }

    private void initTempFolder() {
        File tempFolder = Main.getAppDirectory().resolve("temp").toFile();
        if(tempFolder.exists()) {
            try {
                deleteDirectory(tempFolder.toPath());
            } catch (Exception e) {
                LOGGER.error("Failed to delete temp folder", e);
                File[] files = tempFolder.listFiles();
                if(files != null) {
                    for(File file : files) {
                        try {
                            if(!file.delete()) {
                                file.deleteOnExit();
                            }
                        } catch (Exception e_) {
                            LOGGER.error("Failed to delete file in temp folder", e_);
                        }
                    }
                }
                LOGGER.error("Retry temp folder deletion...", e);
                try {
                    deleteDirectory(tempFolder.toPath());
                } catch (Exception e_) {
                    LOGGER.error("Failed to delete temp folder... skipping", e_);
                }
            }
        }
        if(!tempFolder.exists()) {
            LOGGER.debug("Tempfolder created: "+tempFolder.mkdirs());
        }
    }

    /**
     * @return the game instances of this computer
     */
    public LocalInstances getInstances() {
        return instances;
    }

    /**
     * @return the preparation and start of the game instances
     */
    public InstanceRunner getInstanceRunner() {
        return instanceRunner;
    }

    /**
     * @return the default settings of all game instances
     */
    public InstanceSettings getInstanceSettings() {
        return instanceSettings;
    }

    /** {@return the launcher for the application-wide Minecraft directory} */
    public MinecraftLauncher getMinecraftLauncher() {
        return minecraft;
    }

    private void initSettings() {
        settings.ensure(DISCORD_SETTING, true);
        settings.ensure(REMEMBER_ACCOUNTS_SETTING, true);
        settings.ensure(NATIVE_FRAME_SETTING, false);
        settings.ensure(REMEMBER_WINDOW_SETTING, true);
        settings.ensure(REMEMBER_SKIN_EDITOR_WINDOW_SETTING, true);
        if (settings.getBool(NATIVE_FRAME_SETTING)) Main.setUseNativeFrame(true);
        settings.ensure("settings.application.updater.autoUpdate", true);
        settings.ensure("settings.application.updater.channel", versionChannel);
        settings.ensure("settings.application.updater.version", versionBuild);
        String channel = settings.getString("settings.application.updater.channel");
        if (channel != null && !channel.isBlank()) versionChannel = channel;
    }

    /**
     * Prepares the Discord Rich Presence if this build has a Discord application id: what it shows follows the pages
     * and the running games, it connects when the user allows it.
     */
    private void initDiscord() {
        if (discordAppId == null || !discordAppId.matches("\\d+")) {
            LOGGER.info("Discord rich presence disabled: No valid application id");
            return;
        }
        discordRichPresence = new DiscordRichPresence(discordAppId);
        discordPresence = new DiscordPresence(discordRichPresence, settings, "NEX App " + versionType + " " + version + " (" + versionName + ")");
        instanceRunner.setGameListener(new InstanceRunner.GameListener() {
            @Override
            public void started(LocalInstance instance) {
                PackLink link = PackLink.read(instance.directory());
                String name = link != null && link.title() != null && !link.title().isBlank() ? link.title() : instance.name();
                String icon = link != null && link.iconUrl() != null && link.iconUrl().startsWith("https://") ? link.iconUrl() : null;
                discordPresence.gameStarted(new DiscordPresence.Game(instance.id(), name, instance.minecraftVersion(),
                        DiscordPresence.loaderName(instance.loader().name()), icon, Instant.now()));
            }

            @Override
            public void ended(String id) {
                discordPresence.gameEnded(id);
            }
        });
        if (isDiscordRichPresenceEnabled()) discordRichPresence.start();
    }

    /**
     * @return {@code true} if the user allows showing the activity in Discord
     */
    public boolean isDiscordRichPresenceEnabled() {
        return settings.getBool(DISCORD_SETTING);
    }

    /**
     * Chooses whether sign-ins are kept across restarts and stores the choice in {@code data/settings.json}.
     *
     * @param remember {@code true} to keep sign-ins across restarts
     */
    public void setRememberAccounts(boolean remember) {
        settings.set(REMEMBER_ACCOUNTS_SETTING, remember);
        if (accountManager != null) accountManager.setRememberCredentials(remember);
    }

    /**
     * Turns Discord Rich Presence on or off and stores the choice in {@code data/settings.json}. Turning it off removes
     * the activity from Discord right away.
     *
     * @param enabled {@code true} to show the activity in Discord
     */
    public void setDiscordRichPresenceEnabled(boolean enabled) {
        settings.set(DISCORD_SETTING, enabled);
        if (discordRichPresence == null) return;
        if (enabled) discordRichPresence.start();
        else discordRichPresence.stop();
    }

    private void initResourceData() {
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("bootstrap.properties")) {
            if (is == null) return;
            Properties properties = new Properties();
            properties.load(is);
            loadProperty(properties, "version").ifPresent(val -> this.version = val);
            loadProperty(properties, "versionName").ifPresent(val -> this.versionName = val);
            loadProperty(properties, "versionType").ifPresent(val -> this.versionType = val);
            loadProperty(properties, "versionBuild").ifPresent(val -> this.versionBuild = val);
            loadProperty(properties, "curseforgeToken").ifPresent(val -> this.curseforgeToken = val);
            if(Main.isDev()) {
                loadProperty(properties, "discordAppDevId").ifPresent(val -> this.discordAppId = val);
            } else {
                loadProperty(properties, "discordAppId").ifPresent(val -> this.discordAppId = val);
            }
            loadProperty(properties, "microsoftClientId").ifPresent(val -> this.microsoftClientId = val);
        } catch (Exception e) {
            LOGGER.error("Failed to read bootstrap.properties: " + e.getMessage());
        }
    }

    private MicrosoftAuthenticator createAuthenticator() {
        MicrosoftAuthenticator authenticator = new MicrosoftAuthenticator(microsoftClientId);
        if (!authenticator.isConfigured()) LOGGER.warn("No Microsoft application id is set (nexapp.microsoft.clientid), signing in is disabled");
        return authenticator;
    }

    private Optional<String> loadProperty(Properties properties, String key) {
        String val = properties.getProperty(key);
        if (val == null || val.isBlank() || val.startsWith("${") || val.startsWith("@") || val.equals("UNSET")) return Optional.empty();
        return Optional.of(val.trim());
    }

    /**
     * Opens the data storage, starts the background work (accounts, update check, notifications and the setup
     * events) and opens the main window. The page in the window is loaded as soon as the IPC commands are ready.
     *
     * @throws IllegalStateException if NEX App was already launched
     */
    public synchronized void launch() {
        if (launched) throw new IllegalStateException("NEX App already launched!");
        launched = true;

        Path dataDirectory = Main.getAppDirectory().resolve("data");
        notifications = new NotificationService(dataDirectory.resolve("notifications.json"));
        Logger.addListener(notifications);
        WebviewWindow.forwardToWindows(notifications);
        data = new JsonStorage(dataDirectory.resolve("application.json").toFile());
        CredentialStore credentials = new CredentialStore(CredentialStore.prepareDirectory(dataDirectory));
        credentials.setRemember(settings.getBool(REMEMBER_ACCOUNTS_SETTING));
        accountManager = new AccountManager(data, credentials, createAuthenticator());
        SkinEditorBridge.setAccessTokenProvider(accountManager::getAccessToken);
        SkinEditorBridge.setInteractiveAccessTokenProvider(accountManager::getAccessTokenOrReauthenticate);
        WebviewWindow.forwardToWindows(accountManager);
        Thread.ofPlatform().daemon().name("nex-accounts").start(() -> {
            accountManager.load();
            accountManager.prepareActiveAccount();
        });
        updater.start();
        notificationsLoaded = CompletableFuture.supplyAsync(notifications::refresh, runnable -> Thread.ofPlatform().daemon().name("nex-notifications").start(runnable));

        addSetupEvent(new AppSetupEvent() {
            @Override
            public boolean execute() {
                try {
                    notificationsLoaded.join();
                    moduleLoader = new ModuleLoader(NEXApp.this);
                    moduleLoader.activateModules();
                } catch (Exception e) {
                    LOGGER.error("Failed to finish the setup: " + e.getMessage());
                }
                return true;
            }
        });

        Thread.ofPlatform().daemon().name("nex-setup").start(this::runSetup);
        window.launchWindow();
    }

    private void runSetup() {
        try {
            while (true) {
                AppSetupEvent next;
                synchronized (appSetupEvents) {
                    next = appSetupEvents.values().stream().filter(event -> !executedSetupEvents.contains(event.uuid())).findFirst().orElse(null);
                    if (next == null) {
                        setup.complete(null);
                        return;
                    }
                    executedSetupEvents.add(next.uuid());
                }
                if (!execute(next)) {
                    Main.stop(-1);
                    return;
                }
            }
        } catch (RuntimeException e) {
            LOGGER.error("The setup failed: {}", e.getMessage(), e);
            setup.complete(null);
        }
    }

    private boolean execute(AppSetupEvent event) {
        try {
            return event.execute();
        } catch (RuntimeException e) {
            LOGGER.error("A setup event failed: {}", e.getMessage(), e);
            return true;
        }
    }

    /**
     * Handles a launch forwarded by a second NEX App process or files macOS opened the app with, for example a skin or
     * modpack file opened from the file manager. Modpack files are imported by the main window.
     *
     * @param request the forwarded launch
     */
    public void handleLaunchRequest(LaunchRequest request) {
        WebviewWindow window;
        if (request.skinEditor()) {
            SkinEditorBridge.queueFiles(request.files());
            window = WebviewWindow.openSecondary(SkinEditorBridge.WINDOW_ID);
            SkinEditorBridge.notifyPendingFiles();
        } else {
            window = WebviewWindow.openMain();
        }
        if (!request.packs().isEmpty()) {
            PendingPacks.add(request.packs());
            WebviewWindow main = request.skinEditor() ? WebviewWindow.openMain() : window;
            if (main.awaitCreated(LAUNCH_WINDOW_TIMEOUT)) {
                main.call("nexPackFilesPending");
                main.focus();
            }
        }
        if (window.awaitCreated(LAUNCH_WINDOW_TIMEOUT)) {
            window.focus();
        }
    }

    /**
     * Sets the window that counts as main window.
     *
     * @param webviewWindow the main window
     */
    public void registerMainWindow(WebviewWindow webviewWindow) {
        window = webviewWindow;
    }

    /**
     * @return the main window
     */
    public WebviewWindow getWindow() {
        return window;
    }

    /**
     * @return {@code true} after {@link #launch()} was called
     */
    public boolean isLaunched() {
        return launched;
    }

    /**
     * @return the version number, for example {@code 4.0.5}
     */
    public String getVersion() {
        return version;
    }

    /**
     * @return the build number of the running version
     */
    public String getVersionBuild() {
        return versionBuild;
    }

    /**
     * @return the update channel from the settings
     */
    public String getVersionChannel() {
        return versionChannel;
    }

    /**
     * @return the newest known build number
     */
    public String getVersionLatest() {
        return updater.getLatestBuild();
    }

    /**
     * @return {@code true} if an update can be installed
     */
    public boolean isUpdateAvailable() {
        return updater.updateAvailable();
    }

    /**
     * @return the version name, for example {@code Reditus Magnificus}
     */
    public String getVersionName() {
        return versionName;
    }

    /**
     * @return the version type, for example {@code alpha}
     */
    public String getVersionType() {
        return versionType;
    }

    /**
     * @return the updater
     */
    public Updater getUpdater() {
        return updater;
    }

    /**
     * @return a snapshot of the setup events, in the order they were added
     */
    public Collection<AppSetupEvent> getSetupEvents() {
        synchronized (appSetupEvents) {
            return List.copyOf(appSetupEvents.values());
        }
    }

    /**
     * Adds an event that runs once during the setup. The setup starts right when NEX App launches and runs in the
     * background, parallel to the window. An event added after the setup finished runs immediately on the calling
     * thread.
     *
     * @param event the event
     */
    public void addSetupEvent(AppSetupEvent event) {
        synchronized (appSetupEvents) {
            appSetupEvents.put(event.uuid(), event);
            if (!setup.isDone()) return;
            executedSetupEvents.add(event.uuid());
        }
        if (!execute(event)) Main.stop(-1);
    }

    /**
     * @return completes when all setup events ran
     */
    public CompletableFuture<Void> getSetup() {
        return setup;
    }

    /**
     * @return the module loader, {@code null} until the setup ran
     */
    public ModuleLoader getModuleLoader() {
        return moduleLoader;
    }

    /**
     * @param mode the start mode, {@code se} opens the skin editor instead of the main window
     */
    public void setStartMode(String mode) {
        this.mode = mode == null ? "" : mode;
    }

    /**
     * @return the start mode
     */
    public String getStartMode() {
        return mode;
    }

    /**
     * @return the application data, {@code null} until {@link #launch()} was called
     */
    public JsonStorage getData() {
        return data;
    }

    /**
     * @return the settings
     */
    public JsonStorage getSettings() {
        return settings;
    }

    /**
     * @return the account manager, {@code null} until {@link #launch()} was called
     */
    public AccountManager getAccountManager() {
        return accountManager;
    }

    /**
     * @return the launch session of the active account or {@code null} if no account is signed in
     */
    public MinecraftSession getSession() {
        return accountManager == null ? null : accountManager.getSession();
    }

    /**
     * @return what Discord shows, {@code null} if no Discord application id is configured
     */
    public DiscordPresence getDiscordPresence() {
        return discordPresence;
    }

    /**
     * Stops the background services. Called by {@link Main#stop(int)}.
     */
    public void shutdown() {
        if (discordRichPresence != null) discordRichPresence.stop();
    }

    /**
     * @return the notifications of the notification panel, {@code null} until NEX App was launched
     */
    public NotificationService getNotifications() {
        return notifications;
    }
}

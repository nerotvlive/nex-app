package com.zyneonstudios.apex.nexapp.main;

import com.starxg.keytar.Keytar;
import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.data.JsonStorage;
import com.zyneonstudios.apex.nexapp.events.AppSetupEvent;
import com.zyneonstudios.apex.nexapp.integrations.discord.DiscordActivity;
import com.zyneonstudios.apex.nexapp.integrations.discord.DiscordRichPresence;
import com.zyneonstudios.apex.nexapp.integrations.mojang.LegacyAuthenticator;
import com.zyneonstudios.apex.nexapp.modules.ModuleLoader;
import com.zyneonstudios.apex.nexapp.springboot.controllers.CurseforgeController;
import com.zyneonstudios.apex.nexapp.springboot.controllers.NotificationController;
import com.zyneonstudios.apex.nexapp.window.SkinEditorBridge;
import com.zyneonstudios.apex.nexapp.window.WebviewWindow;
import fr.theshark34.openlauncherlib.minecraft.AuthInfos;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class NEXApp {

    private boolean launched = false;
    private WebviewWindow window;
    private String version = "0.0.0";
    private String versionName = "Unknown";
    private String versionType = "unstable";
    private String versionChannel = "stable";
    private String versionBuild = "0";
    private String curseforgeToken = "";
    private String discordAppId = null;
    private String mode = "";

    private DiscordRichPresence discordRichPresence;
    private final Map<UUID, AppSetupEvent> appSetupEvents = Collections.synchronizedMap(new LinkedHashMap<>());
    private ModuleLoader moduleLoader;

    private JsonStorage data;
    private AuthInfos authInfos = null;
    private final JsonStorage settings = new JsonStorage(Main.getAppDirectory() + "/data/settings.json");

    public NEXApp() {
        initResourceData();
        initSettings();
        CurseforgeController.setApiKey(curseforgeToken);
        registerMainWindow(new WebviewWindow());
        initDiscord();
    }

    private void initSettings() {
        settings.ensure("settings.application.updater.autoUpdate",true);
        settings.ensure("settings.application.updater.channel",versionChannel);
        settings.ensure("settings.application.updater.version",versionBuild);
        String channel = settings.getString("settings.application.updater.channel");
        if(channel != null && !channel.isBlank()) {
            versionChannel = channel;
        }
    }

    private void initDiscord() {
        if(discordAppId == null || !discordAppId.matches("\\d+")) {
            System.out.println("Discord rich presence disabled: No valid application id");
            return;
        }
        discordRichPresence = new DiscordRichPresence(discordAppId);
        discordRichPresence.setActivity(DiscordActivity.builder()
                .details("Initializing...").startNow()
                .largeImage("icon", "NEX App "+versionType+" "+version+" ("+versionName+")")
                .build());
        discordRichPresence.start();
    }

    public void registerMainWindow(WebviewWindow webviewWindow) {
        window = webviewWindow;
    }

    private void initResourceData() {
        String[] propertyFiles = {"bootstrap.properties", "application.properties"};
        for (String file : propertyFiles) {
            try (InputStream is = getClass().getClassLoader().getResourceAsStream(file)) {
                if (is != null) {
                    Properties properties = new Properties();
                    properties.load(is);

                    loadProperty(properties, "version")
                            .ifPresent(val -> this.version = val);

                    loadProperty(properties, "versionName")
                            .ifPresent(val -> this.versionName = val);

                    loadProperty(properties, "versionType")
                            .ifPresent(val -> this.versionType = val);

                    loadProperty(properties, "versionBuild")
                            .ifPresent(val -> this.versionBuild = val);

                    loadProperty(properties, "curseforgeToken")
                            .ifPresent(val -> this.curseforgeToken = val);

                    loadProperty(properties, "discordAppId")
                            .ifPresent(val -> this.discordAppId = val);
                }
            } catch (Exception e) {
                System.err.println("Failed to get properties from resource file: " + e.getMessage());
            }
        }
    }

    private Optional<String> loadProperty(Properties properties, String... keys) {
        for (String key : keys) {
            String val = properties.getProperty(key);
            if (val != null && !val.isBlank() && !val.startsWith("${") && !val.startsWith("@") && !val.equals("UNSET")) {
                return Optional.of(val.trim());
            }
        }
        return Optional.empty();
    }

    public void launch() {
        if(launched) {
            throw new IllegalStateException("NEX App already launched!");
        } else {
            launched = true;
            Path dataPath = Main.getAppDirectory().resolve("data").resolve("application.json");
            Path legacyDataPath = Main.getLegacyDirectory().resolve("data").resolve("application.json");
            if(!Files.exists(dataPath) && Files.exists(legacyDataPath)) {
                try {
                    Files.createDirectories(dataPath.getParent());
                    Files.copy(legacyDataPath, dataPath);
                } catch (Exception e) {
                    System.err.println("Failed to copy legacy data: " + e.getMessage());
                }
            }
            data = new JsonStorage(dataPath.toFile());
            LegacyAuthenticator.init();
            Thread.ofPlatform().daemon().name("nex-login").start(() -> {
                System.out.println("Checking if user is logged in...");
                try {
                    String uuid = Keytar.getInstance().getPassword("ZNA||00||00","0");
                    if(uuid != null) {
                        LegacyAuthenticator.refresh(new String(Base64.getDecoder().decode(Keytar.getInstance().getPassword("ZNA||01||00",uuid+"_0"))),true);
                    }
                } catch (Throwable e) {
                    System.err.println("Couldn't initialize key management. Account credentials won't be saved. You'll have to login everytime you restart the application: " + e.getMessage());
                }
            });

            addSetupEvent(new AppSetupEvent() {
                @Override
                public boolean execute() {
                    try {
                        System.out.println("Start notification controller...");
                        NotificationController.fetchNotificationsRoot();

                        System.out.println("Start module loader...");
                        moduleLoader = new ModuleLoader(Main.getNEXApp());
                        moduleLoader.activateModules();

                        if(discordRichPresence != null) {
                            discordRichPresence.setDetails("Just looking...");
                        }
                    } catch (Exception e) {
                        System.err.println("Failed to load modules: " + e.getMessage());
                    }
                    return true;
                }
            });

            window.launchWindow();
        }
    }

    public void handleLaunchRequest(LaunchRequest request) {
        if(request.skinEditor()) {
            SkinEditorBridge.queueFiles(request.files());
            WebviewWindow.openSecondary(SkinEditorBridge.WINDOW_ID);
            SkinEditorBridge.notifyPendingFiles();
        } else {
            WebviewWindow.openMain();
        }
    }

    public WebviewWindow getWindow() {
        return window;
    }

    public boolean isLaunched() {
        return launched;
    }

    public String getVersion() {
        return version;
    }

    public String getVersionBuild() {
        return versionBuild;
    }

    public String getVersionChannel() {
        return versionChannel;
    }

    public String getVersionLatest() {
        try {
            return NotificationController.getUpdater().getLatestBuild();
        } catch (Exception e) {
            return versionBuild;
        }
    }

    public boolean isUpdateAvailable() {
        try {
            return NotificationController.getUpdater().updateAvailable();
        } catch (Exception e) {
            return false;
        }
    }

    public String getVersionName() {
        return versionName;
    }

    public String getVersionType() {
        return versionType;
    }

    public Collection<AppSetupEvent> getSetupEvents() {
        synchronized (appSetupEvents) {
            return List.copyOf(appSetupEvents.values());
        }
    }

    public void addSetupEvent(AppSetupEvent event) {
        appSetupEvents.put(event.uuid(), event);
    }

    public ModuleLoader getModuleLoader() {
        return moduleLoader;
    }

    public void setStartMode(String mode) {
        this.mode = mode;
    }

    public String getStartMode() {
        return mode;
    }

    public JsonStorage getData() {
        return data;
    }

    public void setAuthInfos(AuthInfos authInfos) {
        this.authInfos = authInfos;
        SkinEditorBridge.setAccessTokenProvider(authInfos == null ? null : authInfos::getAccessToken);
    }

    public JsonStorage getSettings() {
        return settings;
    }

    public DiscordRichPresence getDiscordRichPresence() {
        return discordRichPresence;
    }

    public void shutdown() {
        if(discordRichPresence != null) {
            discordRichPresence.stop();
        }
    }
}
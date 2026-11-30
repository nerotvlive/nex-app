package com.zyneonstudios.apex.nexapp.main;

import com.starxg.keytar.Keytar;
import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.data.JsonStorage;
import com.zyneonstudios.apex.nexapp.events.AppSetupEvent;
import com.zyneonstudios.apex.nexapp.integrations.discord.DiscordActivity;
import com.zyneonstudios.apex.nexapp.integrations.discord.DiscordRichPresence;
import com.zyneonstudios.apex.nexapp.integrations.mojang.LegacyAuthenticator;
import com.zyneonstudios.apex.nexapp.modules.ModuleLoader;
import com.zyneonstudios.apex.nexapp.springboot.controllers.ApiController;
import com.zyneonstudios.apex.nexapp.springboot.controllers.CurseforgeController;
import com.zyneonstudios.apex.nexapp.springboot.controllers.NotificationController;
import com.zyneonstudios.apex.nexapp.window.SkinEditorBridge;
import com.zyneonstudios.apex.nexapp.window.WebviewWindow;
import fr.theshark34.openlauncherlib.minecraft.AuthInfos;
import tools.jackson.databind.node.ObjectNode;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;

public class NEXApp {

    private boolean launched = false;
    private WebviewWindow window;
    private String version = "0.0.0";
    private String versionName = "Unknown";
    private String versionType = "unstable";
    private String versionChannel = "stable";
    private String versionBuild = "0";
    private String versionLatest = "0";
    private String curseforgeToken = "";
    private String discordAppId = null;
    private String mode = "";

    private DiscordRichPresence discordRichPresence;
    private HashMap<UUID, AppSetupEvent> appSetupEvents = new HashMap<>();
    private ModuleLoader moduleLoader;

    private JsonStorage data;
    private AuthInfos authInfos = null;
    private final JsonStorage settings = new JsonStorage(Main.getAppDirectory() + "/data/settings.json");

    public NEXApp() {
        initResourceData();
        initSettings();
        initVersion();
        CurseforgeController.setApiKey(curseforgeToken);
        registerMainWindow(new WebviewWindow());
        discordRichPresence = new DiscordRichPresence(discordAppId);
        discordRichPresence.setActivity(DiscordActivity.builder()
                .state("Initializing "+version+" ("+versionName+")...").startNow()
                .largeImage("icon", "NEX App")
                .build());
        discordRichPresence.start();
    }

    private void initSettings() {
        settings.ensure("settings.application.updater.autoUpdate",true);
        settings.ensure("settings.application.updater.channel",versionChannel);
        settings.ensure("settings.application.updater.version",versionBuild);
    }

    private void initVersion() {
        try {
            ObjectNode updaterData = ApiController.fromUrl("https://zyneonapex.github.io/nex-repository/data/application/updater.json");
            if(updaterData==null) {
                throw new Exception("Failed to fetch updater data: Data is null");
            } else {
                if(!updaterData.has(versionChannel)) {
                    versionChannel = "stable";
                    settings.set("settings.application.updater.channel",versionChannel);
                }
                String latest = updaterData.get(versionChannel).get("latest").asString();
                long latestRelease = Long.parseLong(latest);
                long currentLatest = Long.parseLong(versionLatest);
                if(latestRelease > currentLatest) {
                    versionLatest = updaterData.get(versionChannel).get("latest").asString();
                }
            }
        } catch (Exception e) {
            System.out.println("An error occurred while initializing version: " + e.getMessage());
        }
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
                            .ifPresent(val -> {
                                this.versionBuild = val;
                                this.versionLatest = val;
                            });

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
            if (val != null && !val.isBlank() && !val.startsWith("${") && !val.startsWith("@")) {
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
            System.out.println("Created data folder: "+new File(Main.getAppDirectory()+"/data").mkdirs());
            String legacyDataPath = Main.getLegacyDirectory() + "/data/application.json";
            String dataPath = Main.getAppDirectory() + "/data/application.json";
            if(!new File(Main.getAppDirectory() + "/data/application.json").exists()) {
                File legacyData = new File(Main.getLegacyDirectory() + "/data/application.json");
                if(legacyData.exists()) {
                    try {
                        Files.copy(Path.of(legacyDataPath), Path.of(dataPath));
                    } catch (Exception e) {
                        System.err.println("Failed to copy legacy data: " + e.getMessage());
                    }
                }
            }
            data = new JsonStorage(dataPath);
            LegacyAuthenticator.init();
            CompletableFuture.runAsync(()->{
                System.out.println("Checking if user is logged in...");
                try {
                    if(Keytar.getInstance().getPassword("ZNA||00||00","0")!=null) {
                        LegacyAuthenticator.refresh(new String(Base64.getDecoder().decode(Keytar.getInstance().getPassword("ZNA||01||00",Keytar.getInstance().getPassword("ZNA||00||00","0")+"_0"))),true);
                    }

                } catch (Exception e) {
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

                        discordRichPresence.setActivity(DiscordActivity.builder()
                                .state("Looking at the app").startNow()
                                .build());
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
            return versionLatest;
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
        return appSetupEvents.values();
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
}
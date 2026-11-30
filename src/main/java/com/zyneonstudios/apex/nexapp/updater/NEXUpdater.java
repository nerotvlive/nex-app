package com.zyneonstudios.apex.nexapp.updater;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.springboot.controllers.ApiController;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.File;

public abstract class NEXUpdater {

    public static final String METADATA_URL = "https://zyneonapex.github.io/nex-repository/data/application/updater.json";

    private String versionChannel = Main.getNEXApp().getVersionChannel();
    private String versionLatest = Main.getNEXApp().getVersionBuild();

    public static NEXUpdater getUpdater() {
        if (OperatingSystem.isWindows()) return getWindowsUpdater();
        return getJarUpdater();
    }

    private static NEXUpdater getJarUpdater() {
        try {
            File jarFile = new File(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            String fullPath = jarFile.getAbsolutePath();
            if (!fullPath.isBlank() && fullPath.toLowerCase().endsWith(".jar")) {
                return new JarUpdater(fullPath);
            }
        } catch (Exception e) {
            System.err.println("Failed to get java .jar executable path: " + e.getMessage());
        }
        return new DummyUpdater();
    }

    private static NEXUpdater getWindowsUpdater() {
        String executablePath = null;
        try {
            String jpackagePath = System.getProperty("jpackage.app-path");
            if (jpackagePath != null && !jpackagePath.isBlank()) {
                executablePath = jpackagePath;
                return new WindowsUpdater(executablePath);
            }
        } catch (Exception e) {
            System.err.println("Failed to get native windows executable path: " + e.getMessage());
        }
        if (executablePath == null) {
            try {
                File jarFile = new File(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
                String fullPath = jarFile.getAbsolutePath();
                if (!fullPath.isBlank() && fullPath.toLowerCase().endsWith(".jar")) {
                    executablePath = fullPath;
                    return new WindowsJarUpdater(executablePath);
                }
            } catch (Exception e) {
                System.err.println("Failed to get java .jar executable path: " + e.getMessage());
            }
        }
        return new DummyUpdater();
    }

    public abstract String getExecutablePath();

    public abstract String getLatestDownloadUrl();

    public ObjectNode getMetaData() {
        try {
            ObjectNode node = ApiController.fromUrl(METADATA_URL);
            if(node != null) {
                if(!node.has(versionChannel)) {
                    versionChannel = "stable";
                }
                String latest = node.get(versionChannel).get("latest").asString();
                long latestRelease = Long.parseLong(latest);
                long currentLatest = Long.parseLong(versionLatest);
                if(latestRelease > currentLatest) {
                    versionLatest = node.get(versionChannel).get("latest").asString();
                }
                return node;
            } else {
                throw new NullPointerException("Failed to get metadata from updater.json");
            }
        } catch (Exception e) {
            System.err.println("Failed to fetch updatemeta: " + e.getMessage());
        }
        return null;
    }

    protected static JsonNode findVersion(ObjectNode metadata, String version) {
        if (metadata == null || version == null) return null;
        JsonNode versions = metadata.get("versions");
        if (versions == null) return null;
        if (versions.isObject()) return versions.get(version);
        if (versions.isArray()) {
            for (JsonNode entry : versions) {
                if (version.equals(entry.path("version").asString(null))) return entry;
            }
        }
        return null;
    }

    public abstract boolean updateAvailable();

    public String getUpdateChannel() {
        return versionChannel;
    }

    public String getCurrentBuild() {
        return Main.getNEXApp().getVersionBuild();
    }

    public String getLatestBuild() {
        return versionLatest;
    }

    public abstract void update();
}
package com.zyneonstudios.apex.nexapp.updater;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.springboot.controllers.ApiController;
import tools.jackson.databind.node.ObjectNode;

import java.io.File;

public abstract class NEXUpdater {

    private String versionChannel = Main.getNEXApp().getVersionChannel();
    private String versionLatest = Main.getNEXApp().getVersionLatest();

    public static NEXUpdater getUpdater() {
        if (System.getProperty("os.name").toLowerCase().contains("win")) return getWindowsUpdater();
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
            ObjectNode node =  ApiController.fromUrl("https://zyneonapex.github.io/nex-repository/data/application/updater.json");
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
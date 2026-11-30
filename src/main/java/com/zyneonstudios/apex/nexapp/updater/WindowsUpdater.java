package com.zyneonstudios.apex.nexapp.updater;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.utils.FileGetter;
import tools.jackson.databind.node.ObjectNode;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;

public class WindowsUpdater extends NEXUpdater {

    private final String executablePath;
    private ObjectNode metadata;
    private String downloadUrl;
    private boolean updateAvailable = false;

    protected WindowsUpdater(String executablePath) {
        this.executablePath = executablePath;
        this.metadata = this.getMetaData();
    }

    @Override
    public void update() {
        if(updateAvailable) {
            new File(Main.getAppDirectory()+"/temp/").mkdirs();
            File updater = FileGetter.downloadFile(getLatestDownloadUrl(), Main.getAppDirectory()+"/temp/update-"+getLatestBuild()+".exe");
            if (updater != null && updater.exists()) {
                try {
                    Path installerPath = updater.toPath();
                    String fileName = installerPath.getFileName().toString();

                    String extension = "";
                    int lastDot = fileName.lastIndexOf('.');
                    if (lastDot > 0) {
                        extension = fileName.substring(lastDot + 1).toLowerCase();
                    }

                    ProcessBuilder pb;
                    boolean forceOldUpdateBehavior = false;
                    if ("msi".equals(extension) && !forceOldUpdateBehavior) {
                        pb = new ProcessBuilder(
                                "msiexec.exe",
                                "/i", installerPath.toAbsolutePath().toString(),
                                "/passive",
                                "/norestart"
                        );
                    } else if ("exe".equals(extension) && !forceOldUpdateBehavior) {
                        pb = new ProcessBuilder(
                                installerPath.toAbsolutePath().toString(),
                                "/passive",
                                "/norestart"
                        );
                    } else {
                        pb = new ProcessBuilder(
                                updater.getAbsolutePath()
                        ).directory(updater.getParentFile());
                    }

                    pb.start();
                    Main.stop(0);
                    Main.stop(1);
                } catch (IOException e) {
                    System.err.println(e.getMessage());
                }
            }
        }
    }


    private long lastRun = 0;
    @Override
    public ObjectNode getMetaData() {
        long now = System.currentTimeMillis();
        if (now - lastRun < 5 * 60 * 1000) return this.metadata;
        lastRun = now;
        this.metadata = super.getMetaData();
        if(this.metadata!=null) {
            String latestVersion = getLatestBuild();
            ObjectNode versions = this.metadata.get("versions").asObject();
            if(versions.has(latestVersion)) {
                if(versions.get(latestVersion).has("exe-amd64")) {
                    downloadUrl = versions.get(latestVersion).get("exe-amd64").asString();
                }
            }
        }
        checkForUpdate();
        return this.metadata;
    }

    @Override
    public String getLatestBuild() {
        String versionChannel = getUpdateChannel();
        String latestVersion = super.getLatestBuild();
        if (!this.metadata.has(getUpdateChannel())) {
            versionChannel = "stable";
        }
        if(this.metadata.has(versionChannel)) {
            latestVersion = this.metadata.get(versionChannel).get("latest").asString();
        }
        return latestVersion;
    }

    public void checkForUpdate() {
        if(this.downloadUrl != null && getLatestBuild() != null) {
            try {
                long latestBuild = Long.parseLong(getLatestBuild());
                long currentBuild = Long.parseLong(getCurrentBuild());
                updateAvailable = latestBuild > currentBuild;
            } catch (Exception e) {
                updateAvailable = false;
            }
        }
    }

    @Override
    public boolean updateAvailable() {
        return updateAvailable;
    }

    @Override
    public String getExecutablePath() {
        return executablePath;
    }

    @Override
    public String getLatestDownloadUrl() {
        return downloadUrl;
    }
}
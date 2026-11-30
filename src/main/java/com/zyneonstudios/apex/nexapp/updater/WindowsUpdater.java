package com.zyneonstudios.apex.nexapp.updater;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.utils.FileGetter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

public class WindowsUpdater extends NEXUpdater {

    private static final long METADATA_CACHE = 5 * 60 * 1000;

    private final String executablePath;
    private ObjectNode metadata;
    private String downloadUrl;
    private boolean updateAvailable = false;
    private long lastRun = 0;

    protected WindowsUpdater(String executablePath) {
        this.executablePath = executablePath;
        getMetaData();
    }

    protected List<String> downloadKeys() {
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        if (arch.contains("aarch64") || arch.contains("arm64")) return List.of("exe-arm64", "exe-amd64");
        return List.of("exe-amd64");
    }

    @Override
    public void update() {
        if (!updateAvailable || downloadUrl == null) return;
        new File(Main.getAppDirectory() + "/temp/").mkdirs();
        File updater = FileGetter.downloadFile(downloadUrl, Main.getAppDirectory() + "/temp/update-" + getLatestBuild() + ".exe");
        if (updater == null || !updater.exists()) return;
        try {
            Path installerPath = updater.toPath().toAbsolutePath();
            String fileName = installerPath.getFileName().toString().toLowerCase(Locale.ROOT);
            ProcessBuilder process;
            if (fileName.endsWith(".msi")) {
                process = new ProcessBuilder("msiexec.exe", "/i", installerPath.toString(), "/passive", "/norestart");
            } else if (fileName.endsWith(".exe")) {
                process = new ProcessBuilder(installerPath.toString(), "/passive", "/norestart");
            } else {
                process = new ProcessBuilder(installerPath.toString()).directory(updater.getParentFile());
            }
            process.start();
            Main.stop(0);
        } catch (IOException e) {
            System.err.println("Failed to start the update: " + e.getMessage());
        }
    }

    @Override
    public synchronized ObjectNode getMetaData() {
        long now = System.currentTimeMillis();
        if (metadata != null && now - lastRun < METADATA_CACHE) return metadata;
        lastRun = now;
        ObjectNode fetched = super.getMetaData();
        if (fetched != null) metadata = fetched;
        downloadUrl = null;
        JsonNode version = findVersion(metadata, getLatestBuild());
        if (version != null) {
            for (String key : downloadKeys()) {
                if (version.hasNonNull(key)) {
                    downloadUrl = version.get(key).asString();
                    break;
                }
            }
        }
        checkForUpdate();
        return metadata;
    }

    @Override
    public String getLatestBuild() {
        String latestVersion = super.getLatestBuild();
        if (metadata == null) return latestVersion;
        String versionChannel = metadata.has(getUpdateChannel()) ? getUpdateChannel() : "stable";
        JsonNode latest = metadata.path(versionChannel).get("latest");
        return latest != null && !latest.isNull() ? latest.asString() : latestVersion;
    }

    public void checkForUpdate() {
        updateAvailable = false;
        if (downloadUrl == null || getLatestBuild() == null) return;
        try {
            updateAvailable = Long.parseLong(getLatestBuild()) > Long.parseLong(getCurrentBuild());
        } catch (NumberFormatException e) {
            updateAvailable = false;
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

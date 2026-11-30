package com.zyneonstudios.apex.nexapp.updater;

import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

public class WindowsJarUpdater extends WindowsUpdater {

    private ObjectNode metadata;
    private String downloadUrl;

    protected WindowsJarUpdater(String executablePath) {
        super(executablePath);
        this.metadata = this.getMetaData();
    }

    @Override
    public void update() {

    }

    @Override
    public boolean updateAvailable() {
        return false;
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
            ArrayNode versions = this.metadata.get("versions").asArray();
            for (int i = 0; i < versions.size(); i++) {
                if (versions.get(i).get("version").asString().equals(latestVersion)) {
                    if(versions.get(i).has("jar")) {
                        downloadUrl = versions.get(i).get("jar").asString();
                    }
                    break;
                }
            }
        }
        checkForUpdate();
        return this.metadata;
    }

    @Override
    public String getLatestDownloadUrl() {
        return downloadUrl;
    }
}
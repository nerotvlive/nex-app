package com.zyneonstudios.apex.nexapp.updater;

public class DummyUpdater extends NEXUpdater {

    @Override
    public String getExecutablePath() {
        return "";
    }

    @Override
    public String getLatestDownloadUrl() {
        return "";
    }

    @Override
    public boolean updateAvailable() {
        return false;
    }

    @Override
    public void update() {

    }
}
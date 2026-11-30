package com.zyneonstudios.apex.nexapp.updater;

public class JarUpdater extends NEXUpdater {

    private final String executablePath;

    protected JarUpdater(String executablePath) {
        this.executablePath = executablePath;
    }

    @Override
    public void update() {

    }

    @Override
    public String getExecutablePath() {
        return executablePath;
    }

    @Override
    public String getLatestDownloadUrl() {
        return "";
    }

    @Override
    public boolean updateAvailable() {
        return false;
    }
}
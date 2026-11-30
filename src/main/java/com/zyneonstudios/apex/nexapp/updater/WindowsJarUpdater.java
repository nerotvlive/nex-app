package com.zyneonstudios.apex.nexapp.updater;

import java.util.List;

public class WindowsJarUpdater extends WindowsUpdater {

    protected WindowsJarUpdater(String executablePath) {
        super(executablePath);
    }

    @Override
    protected List<String> downloadKeys() {
        return List.of("jar");
    }

    @Override
    public void update() {

    }

    @Override
    public boolean updateAvailable() {
        return false;
    }
}

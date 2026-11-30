package com.zyneonstudios.apex.nexapp.events.module;

import com.zyneonstudios.apex.nexapp.modules.AppModule;

import java.util.UUID;

public abstract class ModuleDisableEvent implements ModuleEvent {

    private final AppModule module;
    private final UUID uuid = UUID.randomUUID();

    public ModuleDisableEvent(AppModule module) {
        this.module = module;
    }

    @Override
    public final UUID uuid() {
        return uuid;
    }

    @Override
    public AppModule module() {
        return module;
    }
}
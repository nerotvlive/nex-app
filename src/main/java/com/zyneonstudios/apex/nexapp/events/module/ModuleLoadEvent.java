package com.zyneonstudios.apex.nexapp.events.module;

import com.zyneonstudios.apex.nexapp.modules.AppModule;

import java.util.UUID;

/** Runs when its module is loaded. */
public abstract class ModuleLoadEvent implements ModuleEvent {

    private final AppModule module;
    private final UUID uuid = UUID.randomUUID();

    /**
     * @param module the module the event belongs to
     */
    public ModuleLoadEvent(AppModule module) {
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
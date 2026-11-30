package com.zyneonstudios.apex.nexapp.events;

import com.zyneonstudios.apex.nexapp.main.NEXApp;

import java.util.UUID;

public abstract class AppSetupEvent implements Event {

    private final UUID uuid = UUID.randomUUID();

    @Override
    public final UUID uuid() {
        return uuid;
    }

    @Override
    public final NEXApp app() {
        return Event.super.app();
    }
}

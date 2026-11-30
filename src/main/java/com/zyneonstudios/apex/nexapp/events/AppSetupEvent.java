package com.zyneonstudios.apex.nexapp.events;

import com.zyneonstudios.apex.nexapp.app.NEXApp;

import java.util.UUID;

/**
 * Runs once while NEX App starts, in the background parallel to the window, see {@link NEXApp#addSetupEvent}.
 * Returning {@code false} quits NEX App.
 */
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

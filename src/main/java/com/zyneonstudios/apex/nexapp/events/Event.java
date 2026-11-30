package com.zyneonstudios.apex.nexapp.events;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.app.NEXApp;

import java.util.UUID;

/** An event that NEX App or a module can register to run at a certain point. */
public interface Event {

    /**
     * @return the id the event is registered with
     */
    default UUID uuid() {
        return UUID.randomUUID();
    }

    /**
     * Runs the event.
     *
     * @return {@code false} to stop the following events from running
     */
    boolean execute();

    /**
     * @return the running application
     */
    default NEXApp app() {
        return Main.getNEXApp();
    }
}

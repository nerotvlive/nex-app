package com.zyneonstudios.apex.nexapp.events;

import java.util.UUID;

/** Runs whenever a window loaded a page. {@link #url()} holds the loaded URL while the event runs. */
public abstract class PageLoadEvent implements Event {

    /** The id of the event. */
    private final UUID uuid = UUID.randomUUID();
    /** The loaded URL while the event runs. */
    String url;

    /** Creates an event without URL. */
    public PageLoadEvent() {
        this(null);
    }

    /**
     * @param url the initial URL
     */
    public PageLoadEvent(String url) {
        super();
        this.url = url;
    }

    @Override
    public final UUID uuid() {
        return uuid;
    }

    /**
     * @param url Overrides the given url. Does not redirect the frame.
     */
    public final void url(String url) {
        this.url = url;
    }

    /**
     * @return The url of the frame if updated
     */
    public final String url() {
        return url;
    }
}

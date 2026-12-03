package com.zyneonstudios.apex.nexapp.window;

/**
 * Where a {@link WebviewWindow} shows the frontend: a native webview of the app or a browser tab connected to the
 * local server. Every window operation goes through this interface, so a new window function only needs an
 * implementation here, in {@link NativeWindowPeer} and in {@link RemoteWindowPeer}.
 */
interface WindowPeer {

    /**
     * Calls a global function of the page, if the page defines it.
     *
     * @param function the name of the function on {@code window}
     * @param args     the arguments, sent as JSON
     */
    void call(String function, Object... args);

    /**
     * Runs a script in the page. Only native webviews support it, browser tabs ignore it.
     *
     * @param script the JavaScript
     */
    void eval(String script);

    /**
     * Shows another page in this window.
     *
     * @param url the page, usually on {@link com.zyneonstudios.apex.nexapp.Main#getBaseUrl()}
     */
    void navigate(String url);

    /**
     * Opens a page outside this window: a new browser tab for a browser tab, the default browser for a native webview.
     *
     * @param url the page, on {@link com.zyneonstudios.apex.nexapp.Main#getBaseUrl()} or an external website
     */
    void openWindow(String url);

    /** Closes the window. */
    void close();

    /** Brings the window to the front. */
    void focus();

    /** Minimizes the window. */
    void minimize();

    /** Restores and shows the window. */
    void unminimize();

    /** Maximizes the window. */
    void maximize();

    /** Restores the window from the maximized state. */
    void unmaximize();

    /** @return {@code true} if the window is maximized */
    boolean isMaximized();

    /** @return {@code true} if the window is minimized */
    boolean isMinimized();

    /** Hides the window. */
    void hide();

    /** @return {@code true} if the window is hidden */
    boolean isHidden();

    /** Starts moving the window with the mouse. */
    void startDrag();

    /**
     * @param width  the width in pixels
     * @param height the height in pixels
     */
    void setSize(int width, int height);

    /** @return {@code true} for a browser tab */
    boolean isRemote();
}

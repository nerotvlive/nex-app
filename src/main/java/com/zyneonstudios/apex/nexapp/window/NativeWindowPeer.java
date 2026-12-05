package com.zyneonstudios.apex.nexapp.window;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;
import io.avaje.webview.Webview;

import java.util.Arrays;
import java.util.stream.Collectors;

/** A {@link WindowPeer} backed by a native webview of the app. */
final class NativeWindowPeer implements WindowPeer {

    private static final Logger LOGGER = Logger.get("Window");

    private final Webview webview;

    NativeWindowPeer(Webview webview) {
        this.webview = webview;
    }

    @Override
    public void call(String function, Object... args) {
        if (!WebviewWindow.isFunctionName(function)) throw new IllegalArgumentException("Invalid function name: " + function);
        String arguments = Arrays.stream(args).map(arg -> Json.mapper().writeValueAsString(arg)).collect(Collectors.joining(","));
        eval("window." + function + "&&window." + function + "(" + arguments + ");");
    }

    @Override
    public void eval(String script) {
        webview.dispatch(() -> webview.eval(script));
    }

    @Override
    public void navigate(String url) {
        webview.navigate(url);
    }

    @Override
    public void openWindow(String url) {
        String target = url != null && url.startsWith("/") && !url.startsWith("//") ? Main.getBaseUrl() + url : url;
        if (!OperatingSystem.isWebLink(target)) {
            LOGGER.warn("Blocked opening a link that is not a web link: " + target);
            return;
        }
        OperatingSystem.openAsync(target);
    }

    @Override
    public void close() {
        webview.close();
    }

    @Override
    public void focus() {
        webview.showWindow();
        unminimize();
    }

    @Override
    public void minimize() {
        webview.minimizeWindow();
    }

    @Override
    public void unminimize() {
        if (OperatingSystem.isWindows()) webview.minimizeWindow();
        webview.showWindow();
        webview.unminimizeWindow();
    }

    @Override
    public void maximize() {
        webview.maximizeWindow();
    }

    @Override
    public void unmaximize() {
        webview.unmaximizeWindow();
    }

    @Override
    public boolean isMaximized() {
        return webview.isMaximized();
    }

    @Override
    public boolean isMinimized() {
        return webview.isMinimized();
    }

    @Override
    public void hide() {
        webview.hideWindow();
    }

    @Override
    public boolean isHidden() {
        return webview.isHidden();
    }

    @Override
    public void startDrag() {
        if (!Main.useNativeFrame()) webview.startWindowDrag();
    }

    @Override
    public void setSize(int width, int height) {
        webview.setSize(width, height);
    }

    @Override
    public boolean isRemote() {
        return false;
    }
}

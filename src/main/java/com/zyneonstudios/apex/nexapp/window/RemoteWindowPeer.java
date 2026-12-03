package com.zyneonstudios.apex.nexapp.window;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * A {@link WindowPeer} for a browser tab connected to the local server. Every operation becomes a JSON command that the
 * {@code sender} delivers to the tab (as a server-sent event), where the frontend runs it.
 * <p>
 * Commands: {@code call} with {@code function} and {@code args}, {@code navigate} with {@code path} (a page of the
 * frontend, relative to the origin of the tab) or {@code url} (an external page), {@code open} with {@code path} or
 * {@code url}, {@code close} and {@code focus}. Operations a browser tab can't do, like minimizing, do nothing.
 */
final class RemoteWindowPeer implements WindowPeer {

    private static final Logger LOGGER = Logger.get("Window");

    private final Consumer<String> sender;

    RemoteWindowPeer(Consumer<String> sender) {
        this.sender = sender;
    }

    private void send(String type, Object... entries) {
        Map<String, Object> command = new LinkedHashMap<>();
        command.put("type", type);
        for (int i = 0; i + 1 < entries.length; i += 2) command.put(String.valueOf(entries[i]), entries[i + 1]);
        try {
            sender.accept(Json.mapper().writeValueAsString(command));
        } catch (RuntimeException e) {
            LOGGER.debug("Failed to send {} to a browser tab: {}", type, e.getMessage());
        }
    }

    private Object[] target(String url) {
        if (url != null && url.startsWith("/") && !url.startsWith("//")) return new Object[]{"path", url};
        String base = Main.getBaseUrl();
        if (url != null && base != null && url.startsWith(base)) {
            String path = url.substring(base.length());
            return new Object[]{"path", path.startsWith("/") ? path : "/" + path};
        }
        return new Object[]{"url", url};
    }

    @Override
    public void call(String function, Object... args) {
        if (!WebviewWindow.isFunctionName(function)) throw new IllegalArgumentException("Invalid function name: " + function);
        send("call", "function", function, "args", Arrays.asList(args));
    }

    @Override
    public void eval(String script) {
        LOGGER.debug("Browser tabs don't run scripts, use call instead");
    }

    @Override
    public void navigate(String url) {
        send("navigate", target(url));
    }

    @Override
    public void openWindow(String url) {
        send("open", target(url));
    }

    @Override
    public void close() {
        send("close");
    }

    @Override
    public void focus() {
        send("focus");
    }

    @Override
    public void minimize() {
    }

    @Override
    public void unminimize() {
        focus();
    }

    @Override
    public void maximize() {
    }

    @Override
    public void unmaximize() {
    }

    @Override
    public boolean isMaximized() {
        return false;
    }

    @Override
    public boolean isMinimized() {
        return false;
    }

    @Override
    public void hide() {
    }

    @Override
    public boolean isHidden() {
        return false;
    }

    @Override
    public void startDrag() {
    }

    @Override
    public void setSize(int width, int height) {
    }

    @Override
    public boolean isRemote() {
        return true;
    }
}

package com.zyneonstudios.apex.nexapp.connect;

import com.zyneonstudios.apex.nexapp.auth.AccountManager;
import com.zyneonstudios.apex.nexapp.auth.CredentialStore;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * No-op replacement of the Apex Connect client for builds without the protocol package. Always disabled.
 */
public final class ApexConnectService {

    /** Not instantiable from outside. */
    private ApexConnectService() {
    }

    /**
     * @param domain      ignored
     * @param urlOverride ignored
     * @param accounts    ignored
     * @param credentials ignored
     * @param userAgent   ignored
     * @return a disabled service
     */
    public static ApexConnectService create(String domain, String urlOverride, AccountManager accounts, CredentialStore credentials, String userAgent) {
        return new ApexConnectService();
    }

    /**
     * @return always {@code false}
     */
    public boolean isEnabled() {
        return false;
    }

    /**
     * @return always {@code null}
     */
    public URI getServer() {
        return null;
    }

    /** Does nothing. */
    public void start() {
    }

    /** Does nothing. */
    public void stop() {
    }

    /**
     * @param listener ignored, the state never changes
     */
    public void addListener(Consumer<Map<String, Object>> listener) {
    }

    /**
     * @return the disabled state
     */
    public Map<String, Object> snapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("enabled", false);
        snapshot.put("status", "disabled");
        return snapshot;
    }
}

package com.zyneonstudios.apex.nexapp.auth;

import com.zyneonstudios.apex.nexapp.data.JsonStorage;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.minecraft.MinecraftSession;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/**
 * Manages all signed in Minecraft accounts and the active one.
 * <p>
 * The account list (profile id and name) and the active account are stored in the application data, the refresh
 * tokens in the {@link CredentialStore}. Loading the accounts needs no network: access tokens are only requested
 * when they are needed, for example by {@link #getAccessToken()}.
 */
public final class AccountManager {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("Accounts");

    /** The key of the account list in the application data. */
    private static final String LIST_KEY = "data.accounts.list";
    /** The key of the active account in the application data. */
    private static final String ACTIVE_KEY = "data.accounts.active";

    /** State of the last sign in started with {@link #login()}. */
    public enum LoginState {
        /** No sign in was started. */
        IDLE,
        /** The sign in window is open or the account is being signed in. */
        RUNNING,
        /** The last sign in succeeded. */
        SUCCESS,
        /** The last sign in failed or was cancelled. */
        ERROR
    }

    /**
     * Public information about an account, without any tokens.
     *
     * @param uuid          the profile id without dashes
     * @param username      the Minecraft name
     * @param active        {@code true} for the active account
     * @param loginRequired {@code true} if the stored credentials are invalid and the account has to sign in again
     */
    public record AccountInfo(String uuid, String username, boolean active, boolean loginRequired) {
    }

    /** The application data the accounts are kept in. */
    private final JsonStorage data;
    /** Keeps the tokens of the accounts. */
    private final CredentialStore credentials;
    /** Signs in with Microsoft. */
    private final MicrosoftAuthenticator authenticator;
    /** The accounts by their UUID. */
    private final Map<String, MinecraftAccount> accounts = new LinkedHashMap<>();
    /** Whether an account has to sign in again, by UUID. */
    private final Map<String, Boolean> loginRequired = new LinkedHashMap<>();
    /** Run when the accounts change. */
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    /** Makes sure only one token refresh runs at a time. */
    private final Object refreshLock = new Object();
    /** The UUID of the active account, {@code null} if there is none. */
    private volatile String activeUuid;
    /** The state of the last sign in. */
    private volatile LoginState loginState = LoginState.IDLE;
    /** The message of the last sign in, {@code null} if there is none. */
    private volatile String loginMessage;
    /** The sign in that runs, {@code null} if there is none. */
    private CompletableFuture<MinecraftAccount> runningLogin;

    /**
     * @param data          the application data the account list is stored in
     * @param credentials   the store for the refresh tokens
     * @param authenticator the Microsoft authenticator
     */
    public AccountManager(JsonStorage data, CredentialStore credentials, MicrosoftAuthenticator authenticator) {
        this.data = data;
        this.credentials = credentials;
        this.authenticator = authenticator;
    }

    /**
     * Loads the stored accounts. Reads the system secret store only when a token is needed, so this is fast and
     * doesn't need the network.
     */
    public void load() {
        synchronized (this) {
            if (data.get(LIST_KEY) instanceof List<?> list) {
                for (Object entry : list) {
                    if (entry instanceof Map<?, ?> map && map.get("uuid") instanceof String uuid && map.get("username") instanceof String name && uuid.matches("[0-9a-f]{32}")) {
                        accounts.put(uuid, MinecraftAccount.stored(uuid, name, null));
                    }
                }
            }
            String active = data.getString(ACTIVE_KEY);
            activeUuid = active != null && accounts.containsKey(active) ? active : accounts.keySet().stream().findFirst().orElse(null);
        }
        notifyListeners();
    }

    /**
     * Opens the Microsoft sign in window and adds the account. An already known account is updated. The new account
     * becomes the active one. Only one sign in runs at a time, a second call returns the running one.
     *
     * @return a future with the signed in account
     */
    public synchronized CompletableFuture<MinecraftAccount> login() {
        if (runningLogin != null && !runningLogin.isDone()) return runningLogin;
        loginState = LoginState.RUNNING;
        loginMessage = null;
        notifyListeners();
        runningLogin = authenticator.login().whenComplete((account, error) -> {
            if (account != null) {
                synchronized (this) {
                    accounts.put(account.uuid(), account);
                    loginRequired.remove(account.uuid());
                    credentials.save(account.uuid(), account.refreshToken());
                    activeUuid = account.uuid();
                    save();
                }
                loginState = LoginState.SUCCESS;
                loginMessage = account.username();
                LOGGER.debug("Signed in as " + account.username());
            } else {
                Throwable cause = unwrap(error);
                loginState = LoginState.ERROR;
                loginMessage = cause.getMessage();
                LOGGER.warn("Sign in failed: " + cause.getMessage());
            }
            notifyListeners();
        });
        return runningLogin;
    }

    /**
     * Chooses whether the sign-ins are kept across restarts. Loads the stored tokens of all accounts first, so turning it
     * off removes every one of them from the system store while the current session stays signed in.
     *
     * @param remember {@code true} to keep sign-ins across restarts
     */
    public void setRememberCredentials(boolean remember) {
        List<String> keys;
        synchronized (this) {
            keys = new ArrayList<>(accounts.keySet());
        }
        for (String key : keys) credentials.load(key);
        credentials.setRemember(remember);
    }

    /**
     * @return {@code true} if sign-ins are kept across restarts
     */
    public boolean isRememberCredentials() {
        return credentials.isRemember();
    }

    /**
     * @return {@code true} if a secret store of the operating system is available to keep sign-ins
     */
    public boolean canRememberCredentials() {
        return credentials.hasSystemStore();
    }

    /**
     * Signs every account out and deletes all stored credentials (refresh tokens) of NEX App accounts.
     *
     * @return how many accounts were signed out
     */
    public int logoutAll() {
        int count;
        synchronized (this) {
            count = accounts.size();
            for (String key : accounts.keySet()) credentials.delete(key);
            accounts.clear();
            loginRequired.clear();
            activeUuid = null;
            save();
        }
        notifyListeners();
        return count;
    }

    /**
     * Signs an account out and deletes its stored credentials.
     *
     * @param uuid the profile id
     * @return {@code true} if the account was known
     */
    public boolean logout(String uuid) {
        String key = normalize(uuid);
        synchronized (this) {
            if (accounts.remove(key) == null) return false;
            loginRequired.remove(key);
            credentials.delete(key);
            if (key.equals(activeUuid)) activeUuid = accounts.keySet().stream().findFirst().orElse(null);
            save();
        }
        notifyListeners();
        return true;
    }

    /**
     * Makes an account the active one. Doesn't need the network, the access token is refreshed when it's needed.
     *
     * @param uuid the profile id
     * @return {@code true} if the account exists
     */
    public boolean switchAccount(String uuid) {
        String key = normalize(uuid);
        synchronized (this) {
            if (!accounts.containsKey(key)) return false;
            activeUuid = key;
            save();
        }
        notifyListeners();
        return true;
    }

    /**
     * Returns the active account with a valid access token and refreshes it if needed. Blocks on the network while
     * refreshing, so don't call it from a UI thread.
     *
     * @return the active account
     * @throws AuthenticationException if there is no active account or the refresh failed
     */
    public MinecraftAccount getActiveAccount() throws AuthenticationException {
        String uuid = activeUuid;
        if (uuid == null) throw new AuthenticationException("No account is signed in", true);
        return getAccount(uuid);
    }

    /**
     * Returns an account with a valid access token and refreshes it if needed. Blocks on the network while
     * refreshing.
     *
     * @param uuid the profile id
     * @return the account
     * @throws AuthenticationException if the account is unknown or the refresh failed
     */
    public MinecraftAccount getAccount(String uuid) throws AuthenticationException {
        String key = normalize(uuid);
        synchronized (refreshLock) {
            MinecraftAccount account;
            synchronized (this) {
                account = accounts.get(key);
            }
            if (account == null) throw new AuthenticationException("Unknown account " + uuid, true);
            if (account.hasValidAccessToken()) return account;
            String refreshToken = account.refreshToken() != null ? account.refreshToken() : credentials.load(key);
            try {
                MinecraftAccount refreshed = authenticator.refresh(refreshToken);
                if (!refreshed.uuid().equals(key)) throw new AuthenticationException("The stored credentials belong to another account", true);
                synchronized (this) {
                    if (!accounts.containsKey(key)) throw new AuthenticationException("The account was signed out", true);
                    accounts.put(key, refreshed);
                    loginRequired.remove(key);
                    if (!refreshed.username().equals(account.username())) save();
                }
                if (refreshed.refreshToken() != null && !refreshed.refreshToken().equals(refreshToken)) credentials.save(key, refreshed.refreshToken());
                return refreshed;
            } catch (AuthenticationException e) {
                if (e.isLoginRequired()) {
                    synchronized (this) {
                        loginRequired.put(key, true);
                    }
                    notifyListeners();
                }
                throw e;
            }
        }
    }

    /**
     * @return the access token of the active account, refreshed if needed, or {@code null} if there is no active
     * account or it couldn't be refreshed
     */
    public String getAccessToken() {
        try {
            return getActiveAccount().accessToken();
        } catch (AuthenticationException e) {
            if (activeUuid != null) LOGGER.warn("Failed to refresh the active account: " + e.getMessage());
            return null;
        }
    }

    /**
     * Returns the access token of the active account for an action the user started. If the account has to sign in
     * again (expired or revoked credentials) or no account is signed in, the Microsoft sign in starts and the call waits
     * for it (at most ten minutes). Blocks, so don't call it from a UI thread.
     *
     * @return the access token, or {@code null} if signing in failed, was cancelled or ended with another account
     */
    public String getAccessTokenOrReauthenticate() {
        String expected = activeUuid;
        try {
            return getActiveAccount().accessToken();
        } catch (AuthenticationException e) {
            if (!e.isLoginRequired()) {
                LOGGER.warn("Failed to refresh the active account: " + e.getMessage());
                return null;
            }
        }
        LOGGER.info(expected == null ? "No account is signed in, starting the sign in" : "The account has to sign in again, starting the sign in");
        try {
            MinecraftAccount account = login().get(10, TimeUnit.MINUTES);
            if (account == null) return null;
            if (expected != null && !expected.equals(account.uuid())) {
                LOGGER.warn("Signed in with another account than the one that had to sign in again");
                return null;
            }
            return account.accessToken();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            LOGGER.warn("Signing in again failed: " + e.getMessage());
            return null;
        }
    }

    /**
     * Returns the launch session of the active account for a game start, signing in again first if the account
     * expired, see {@link #getAccessTokenOrReauthenticate()}.
     *
     * @return the session, or {@code null} if there is no usable account
     */
    public MinecraftSession getSessionOrReauthenticate() {
        return getAccessTokenOrReauthenticate() == null ? null : getSession();
    }

    /**
     * @return the launch session of the active account, refreshed if needed, or {@code null} if there is none
     */
    public MinecraftSession getSession() {
        try {
            return getActiveAccount().toSession();
        } catch (AuthenticationException e) {
            return null;
        }
    }

    /**
     * Refreshes the active account in the background, so the first request that needs a token is fast.
     */
    public void prepareActiveAccount() {
        if (activeUuid == null) return;
        Thread.ofPlatform().daemon().name("nex-account-refresh").start(this::getAccessToken);
    }

    /**
     * @return {@code true} if an account is active
     */
    public boolean isLoggedIn() {
        return activeUuid != null;
    }

    /**
     * @return information about the active account or {@code null} if there is none
     */
    public synchronized AccountInfo getActive() {
        MinecraftAccount account = activeUuid == null ? null : accounts.get(activeUuid);
        return account == null ? null : info(account);
    }

    /**
     * @return information about all accounts, in the order they were added
     */
    public synchronized List<AccountInfo> getAccounts() {
        List<AccountInfo> list = new ArrayList<>();
        for (MinecraftAccount account : accounts.values()) list.add(info(account));
        return list;
    }

    /**
     * @param account an account
     * @return what the frontend shows of it
     */
    private AccountInfo info(MinecraftAccount account) {
        return new AccountInfo(account.uuid(), account.username(), account.uuid().equals(activeUuid), loginRequired.getOrDefault(account.uuid(), false));
    }

    /**
     * @return the state of the last sign in
     */
    public LoginState getLoginState() {
        return loginState;
    }

    /**
     * @return the name of the signed in account or the error of the last sign in, {@code null} while none finished
     */
    public String getLoginMessage() {
        return loginMessage;
    }

    /**
     * Registers a listener that is called whenever the accounts, the active account or the sign in state change.
     *
     * @param listener the listener
     */
    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    /** Tells the listeners that the accounts changed. */
    private void notifyListeners() {
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException e) {
                LOGGER.warn("Listener failed: " + e.getMessage());
            }
        }
    }

    /** Writes the account list and the active account into the application data. */
    private void save() {
        List<Map<String, String>> list = new ArrayList<>();
        for (MinecraftAccount account : accounts.values()) list.add(Map.of("uuid", account.uuid(), "username", account.username()));
        data.set(LIST_KEY, list);
        if (activeUuid == null) data.delete(ACTIVE_KEY);
        else data.set(ACTIVE_KEY, activeUuid);
    }

    /**
     * @param uuid a UUID with or without dashes
     * @return the UUID in lower case without dashes, empty if it is {@code null}
     */
    private static String normalize(String uuid) {
        return uuid == null ? "" : uuid.trim().replace("-", "").toLowerCase();
    }

    /**
     * @param error an error, possibly wrapped
     * @return the first cause that isn't just a wrapper
     */
    private static Throwable unwrap(Throwable error) {
        Throwable cause = error;
        while ((cause instanceof CompletionException || cause instanceof RuntimeException) && cause.getCause() != null) cause = cause.getCause();
        return cause;
    }
}

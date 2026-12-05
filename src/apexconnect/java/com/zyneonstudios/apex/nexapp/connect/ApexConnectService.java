package com.zyneonstudios.apex.nexapp.connect;

import com.zyneonstudios.apex.connect.protocol.error.ErrorCode;
import com.zyneonstudios.apex.connect.protocol.realtime.AuthRenew;
import com.zyneonstudios.apex.connect.protocol.realtime.CloseCodes;
import com.zyneonstudios.apex.connect.protocol.realtime.Envelope;
import com.zyneonstudios.apex.connect.protocol.realtime.EventTypes;
import com.zyneonstudios.apex.connect.protocol.realtime.Hello;
import com.zyneonstudios.apex.connect.protocol.realtime.OperationError;
import com.zyneonstudios.apex.nexapp.auth.AccountManager;
import com.zyneonstudios.apex.nexapp.auth.CredentialStore;
import com.zyneonstudios.apex.nexapp.logging.Logger;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Runs Apex Connect for the active Minecraft account: signs in, keeps the WebSocket open, reconnects with exponential
 * backoff and jitter (1 to 60 seconds) and follows account switches.
 * <p>
 * The server URL is {@code https://<domain>} from the build ({@code nexapp.apexconnect.domain}), a start parameter
 * can override it for development (plain {@code http} only for {@code localhost} and {@code 127.0.0.1}). Without a URL
 * Apex Connect stays off and nothing touches the network. Everything runs in the background, a server that can't be
 * reached never blocks or breaks NEX App.
 * <p>
 * State changes run on one thread, network calls on virtual threads. Every connection attempt belongs to a generation;
 * results of an older generation (after an account switch or a stop) are dropped.
 */
public final class ApexConnectService {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("ApexConnect");
    /** What a configured domain may look like: a host name with an optional port. */
    private static final Pattern DOMAIN = Pattern.compile("[A-Za-z0-9](?:[A-Za-z0-9.-]{0,251}[A-Za-z0-9])?(?::\\d{1,5})?");
    /** The shortest reconnect delay. */
    private static final Duration MIN_BACKOFF = Duration.ofSeconds(1);
    /** The longest reconnect delay. */
    private static final Duration MAX_BACKOFF = Duration.ofSeconds(60);
    /** How long the server may take to send {@code hello} after the handshake. */
    private static final Duration HELLO_TIMEOUT = Duration.ofSeconds(20);

    /** The server URL, {@code null} if Apex Connect is off. */
    private final URI server;
    /** The Minecraft accounts. */
    private final AccountManager accounts;
    /** The state for the frontend. */
    private final ApexStateStore state = new ApexStateStore();
    /** The REST client, {@code null} if Apex Connect is off. */
    private final ApexHttpClient http;
    /** The login and the sessions, {@code null} if Apex Connect is off. */
    private final ApexAuth auth;
    /** Runs all state changes one after another. */
    private final ScheduledExecutorService executor;

    /** The current generation, changed on every account switch and stop. */
    private int generation;
    /** The account that is connected or being connected, {@code null} if none. */
    private String activeUuid;
    /** The accounts known at the last account change, to notice removed ones. */
    private Set<String> knownAccounts = Set.of();
    /** The open connection, {@code null} if there is none. */
    private ApexSocket socket;
    /** The scheduled reconnect or hello check, {@code null} if there is none. */
    private ScheduledFuture<?> pending;
    /** The failed attempts since the last successful connection. */
    private int attempts;
    /** Set once {@link #stop()} was called. */
    private boolean stopped;

    /**
     * @param server      the server URL or {@code null} to keep Apex Connect off
     * @param accounts    the Minecraft accounts
     * @param credentials the secret store for the refresh tokens
     * @param userAgent   the {@code User-Agent} header
     */
    private ApexConnectService(URI server, AccountManager accounts, CredentialStore credentials, String userAgent) {
        this.server = server;
        this.accounts = accounts;
        if (server == null) {
            this.http = null;
            this.auth = null;
            this.executor = null;
            return;
        }
        this.http = new ApexHttpClient(server, userAgent);
        this.auth = new ApexAuth(http, new TokenStore(credentials), accounts, "NEX App (" + System.getProperty("os.name", "unknown") + ")", Clock.systemUTC());
        this.executor = Executors.newSingleThreadScheduledExecutor(runnable -> Thread.ofPlatform().daemon().name("nex-apex-connect").unstarted(runnable));
    }

    /**
     * Creates the service.
     *
     * @param domain      the domain from the build, {@code null} or blank if none is configured
     * @param urlOverride the server URL of the start parameter, {@code null} if none was given
     * @param accounts    the Minecraft accounts
     * @param credentials the secret store for the refresh tokens
     * @param userAgent   the {@code User-Agent} header
     * @return the service, switched off if there is no valid server URL
     */
    public static ApexConnectService create(String domain, String urlOverride, AccountManager accounts, CredentialStore credentials, String userAgent) {
        URI server = resolveServer(domain, urlOverride);
        if (server == null) LOGGER.info("Apex Connect is disabled, no server is configured");
        else LOGGER.info("Apex Connect server: " + server);
        return new ApexConnectService(server, accounts, credentials, userAgent);
    }

    /**
     * Works out the server URL.
     *
     * @param domain      the domain from the build
     * @param urlOverride the URL of the start parameter
     * @return the URL without trailing slash, {@code null} if there is no valid one
     */
    static URI resolveServer(String domain, String urlOverride) {
        if (urlOverride != null && !urlOverride.isBlank()) {
            URI uri = parseOverride(urlOverride.strip());
            if (uri == null) LOGGER.warn("Ignored the Apex Connect URL of the start parameter, only https or http on localhost is allowed");
            return uri;
        }
        if (domain == null || domain.isBlank()) return null;
        String clean = domain.strip();
        if (!DOMAIN.matcher(clean).matches()) {
            LOGGER.warn("The configured Apex Connect domain is invalid");
            return null;
        }
        return URI.create("https://" + clean.toLowerCase(Locale.ROOT));
    }

    /**
     * @param value the URL of the start parameter
     * @return the URL without trailing slash, {@code null} if it is no plain {@code https} URL or {@code http} on
     * {@code localhost} or {@code 127.0.0.1}
     */
    private static URI parseOverride(String value) {
        try {
            URI uri = URI.create(value);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            if (host.isEmpty() || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) return null;
            if (uri.getPath() != null && !uri.getPath().isEmpty() && !uri.getPath().equals("/")) return null;
            boolean local = host.equals("localhost") || host.equals("127.0.0.1");
            if (!scheme.equals("https") && !(scheme.equals("http") && local)) return null;
            return URI.create(scheme + "://" + host + (uri.getPort() == -1 ? "" : ":" + uri.getPort()));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * @return {@code true} if a server is configured
     */
    public boolean isEnabled() {
        return server != null;
    }

    /**
     * @return the server URL, {@code null} if Apex Connect is off
     */
    public URI getServer() {
        return server;
    }

    /**
     * Starts Apex Connect in the background and follows the account changes from now on. Call it after the accounts
     * were loaded.
     */
    public void start() {
        if (server == null) {
            state.setStatus(ApexConnectStatus.DISABLED);
            return;
        }
        accounts.addListener(() -> executor.execute(this::onAccountsChanged));
        executor.execute(this::onAccountsChanged);
    }

    /**
     * Closes the connection without signing out, for example when NEX App exits.
     */
    public void stop() {
        if (executor == null) return;
        executor.execute(() -> {
            stopped = true;
            generation++;
            cancelPending();
            closeSocket();
        });
        executor.shutdown();
    }

    /**
     * Registers a listener for state changes.
     *
     * @param listener gets the new state, the same as {@link #snapshot()}
     */
    public void addListener(Consumer<Map<String, Object>> listener) {
        state.addListener(() -> listener.accept(state.snapshot()));
    }

    /**
     * @return the state for the frontend, without tokens: {@code enabled}, {@code status}, {@code user},
     * {@code retryAt}, {@code banReason} and {@code banExpiresAt}
     */
    public Map<String, Object> snapshot() {
        Map<String, Object> snapshot = state.snapshot();
        snapshot.put("enabled", server != null);
        return snapshot;
    }

    /**
     * Reacts to account changes: signs removed accounts out of Apex Connect and switches to the new active account.
     */
    private void onAccountsChanged() {
        if (stopped) return;
        Set<String> current = new HashSet<>();
        for (AccountManager.AccountInfo account : accounts.getAccounts()) current.add(account.uuid());
        for (String removed : knownAccounts) {
            if (!current.contains(removed)) Thread.ofVirtual().name("nex-apex-logout").start(() -> auth.logout(removed));
        }
        knownAccounts = Set.copyOf(current);
        AccountManager.AccountInfo active = accounts.getActive();
        String uuid = active == null ? null : active.uuid();
        if (!Objects.equals(uuid, activeUuid)) {
            switchTo(uuid);
        } else if (uuid != null && state.status() == ApexConnectStatus.MINECRAFT_LOGIN_REQUIRED && !active.loginRequired()) {
            attempts = 0;
            connect();
        }
    }

    /**
     * Closes the connection of the old account, clears the state and connects the new one.
     *
     * @param uuid the new active account, {@code null} if none
     */
    private void switchTo(String uuid) {
        generation++;
        cancelPending();
        closeSocket();
        state.clear();
        activeUuid = uuid;
        attempts = 0;
        if (uuid == null) {
            state.setStatus(ApexConnectStatus.NO_ACCOUNT);
            return;
        }
        connect();
    }

    /**
     * Signs in and opens the WebSocket on a virtual thread. The result comes back to the state thread.
     */
    private void connect() {
        cancelPending();
        closeSocket();
        if (activeUuid == null || stopped) return;
        int gen = generation;
        String uuid = activeUuid;
        if (state.status() != ApexConnectStatus.OFFLINE) state.setStatus(ApexConnectStatus.CONNECTING);
        Thread.ofVirtual().name("nex-apex-connect-attempt").start(() -> {
            try {
                ApexAuth.Session session = auth.session(uuid);
                ApexSocket opened = ApexSocket.connect(http.http(), server, session.accessToken(), http.userAgent(), new ApexSocket.Handler() {
                    @Override
                    public void onEnvelope(Envelope envelope) {
                        executor.execute(() -> handle(gen, envelope));
                    }

                    @Override
                    public void onClosed(int code, String reason) {
                        executor.execute(() -> closed(gen, code, reason));
                    }
                }).get(30, TimeUnit.SECONDS);
                executor.execute(() -> opened(gen, opened));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                Throwable cause = e instanceof java.util.concurrent.ExecutionException && e.getCause() != null ? e.getCause() : e;
                executor.execute(() -> failed(gen, cause));
            }
        });
    }

    /**
     * Keeps a freshly opened connection and waits for {@code hello}.
     *
     * @param gen    the generation of the attempt
     * @param opened the connection
     */
    private void opened(int gen, ApexSocket opened) {
        if (gen != generation || stopped) {
            opened.close();
            return;
        }
        socket = opened;
        cancelPending();
        pending = executor.schedule(() -> {
            if (gen == generation && state.status() != ApexConnectStatus.CONNECTED) {
                LOGGER.warn("The Apex Connect server sent no hello, reconnecting");
                closeSocket();
                scheduleRetry(null);
            }
        }, HELLO_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
    }

    /**
     * Handles an envelope of the server.
     *
     * @param gen      the generation of the connection
     * @param envelope the envelope
     */
    private void handle(int gen, Envelope envelope) {
        if (gen != generation || stopped) return;
        switch (envelope.type()) {
            case EventTypes.HELLO -> {
                Hello hello = convert(envelope, Hello.class);
                cancelPending();
                attempts = 0;
                state.setConnected(hello == null ? null : hello.user());
                LOGGER.info("Connected to Apex Connect");
            }
            case EventTypes.SESSION_EXPIRING -> renewOnSocket(gen);
            case EventTypes.AUTH_RENEWED -> LOGGER.debug("Apex Connect session renewed");
            case EventTypes.SESSION_REVOKED -> revoke();
            case EventTypes.ERROR -> {
                OperationError error = convert(envelope, OperationError.class);
                LOGGER.warn("Apex Connect rejected an operation: " + (error == null || error.code() == null ? "unknown" : error.code().code()));
            }
            default -> {
            }
        }
    }

    /**
     * Refreshes the access token and sends {@code auth.renew} on the open connection.
     *
     * @param gen the generation of the connection
     */
    private void renewOnSocket(int gen) {
        ApexSocket current = socket;
        String uuid = activeUuid;
        if (current == null || uuid == null) return;
        Thread.ofVirtual().name("nex-apex-renew").start(() -> {
            try {
                ApexAuth.Session old = auth.session(uuid);
                ApexAuth.Session renewed = auth.renew(uuid, old.accessToken());
                if (!current.send(EventTypes.AUTH_RENEW, new AuthRenew(renewed.accessToken()))) {
                    LOGGER.warn("Failed to send the renewed Apex Connect token");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                executor.execute(() -> {
                    if (gen != generation) return;
                    closeSocket();
                    failed(gen, e);
                });
            }
        });
    }

    /**
     * Handles the end of a connection.
     *
     * @param gen    the generation of the connection
     * @param code   the close code, {@code -1} without one
     * @param reason the reason
     */
    private void closed(int gen, int code, String reason) {
        if (gen != generation || stopped) return;
        socket = null;
        cancelPending();
        switch (code) {
            case CloseCodes.SESSION_REVOKED -> revoke();
            case CloseCodes.TOKEN_EXPIRED -> {
                auth.invalidate(activeUuid);
                LOGGER.info("The Apex Connect token expired, reconnecting");
                schedule(Duration.ZERO);
            }
            case CloseCodes.SERVICE_RESTART -> {
                LOGGER.info("The Apex Connect server restarts, reconnecting shortly");
                schedule(Duration.ofMillis(2000 + ThreadLocalRandom.current().nextLong(3000)));
            }
            default -> {
                LOGGER.info("The Apex Connect connection ended (" + code + "), reconnecting");
                scheduleRetry(null);
            }
        }
    }

    /**
     * Handles a failed login or connection attempt.
     *
     * @param gen   the generation of the attempt
     * @param error the error
     */
    private void failed(int gen, Throwable error) {
        if (gen != generation || stopped) return;
        if (error instanceof ApexAuth.MinecraftLoginRequiredException) {
            LOGGER.info("Apex Connect waits until the Minecraft account signed in again");
            state.setStatus(ApexConnectStatus.MINECRAFT_LOGIN_REQUIRED);
            return;
        }
        if (error instanceof ApexApiException api) {
            if (api.code() == ErrorCode.NOT_ON_ALLOWLIST) {
                LOGGER.info("The account is not on the Apex Connect allowlist");
                state.setStatus(ApexConnectStatus.NOT_ON_ALLOWLIST);
                return;
            }
            if (api.code() == ErrorCode.ACCOUNT_BANNED) {
                LOGGER.info("The account is banned from Apex Connect");
                state.setBanned(api.banReason(), api.banExpiresAt());
                if (api.banExpiresAt() != null) {
                    Duration wait = Duration.between(Instant.now(), api.banExpiresAt()).plusSeconds(5);
                    cancelPending();
                    pending = executor.schedule(() -> {
                        if (gen == generation) {
                            attempts = 0;
                            connect();
                        }
                    }, Math.max(0, wait.toMillis()), TimeUnit.MILLISECONDS);
                }
                return;
            }
            if (api.status() == 401) auth.invalidate(activeUuid);
            LOGGER.warn("Apex Connect sign in failed: " + api.getMessage());
            scheduleRetry(api.retryAfter());
            return;
        }
        LOGGER.warn("Apex Connect is not reachable: " + (error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()));
        scheduleRetry(null);
    }

    /**
     * Ends the session after the server revoked it: deletes the refresh token and stays disconnected until the next
     * start or account switch.
     */
    private void revoke() {
        cancelPending();
        closeSocket();
        if (activeUuid != null) auth.forget(activeUuid);
        LOGGER.info("The Apex Connect session was ended by the server");
        state.setStatus(ApexConnectStatus.SIGNED_OUT);
    }

    /**
     * Schedules the next attempt with exponential backoff and jitter.
     *
     * @param minimum the shortest wait the server asked for, {@code null} if none
     */
    private void scheduleRetry(Duration minimum) {
        attempts++;
        long cap = Math.min(MAX_BACKOFF.toMillis(), MIN_BACKOFF.toMillis() << Math.min(attempts - 1, 10));
        long delay = cap / 2 + ThreadLocalRandom.current().nextLong(cap / 2 + 1);
        if (minimum != null) delay = Math.max(delay, minimum.toMillis());
        Duration wait = Duration.ofMillis(Math.max(delay, MIN_BACKOFF.toMillis() / 2));
        state.setOffline(Instant.now().plus(wait));
        schedule(wait);
    }

    /**
     * Schedules a connection attempt.
     *
     * @param delay the delay
     */
    private void schedule(Duration delay) {
        cancelPending();
        int gen = generation;
        pending = executor.schedule(() -> {
            if (gen == generation) connect();
        }, delay.toMillis(), TimeUnit.MILLISECONDS);
    }

    /**
     * Cancels the scheduled attempt or hello check.
     */
    private void cancelPending() {
        if (pending != null) {
            pending.cancel(false);
            pending = null;
        }
    }

    /**
     * Closes the open connection, if there is one.
     */
    private void closeSocket() {
        if (socket != null) {
            socket.close();
            socket = null;
        }
    }

    /**
     * @param envelope an envelope
     * @param type     the class of its data
     * @param <T>      the type of the data
     * @return the data or {@code null} if it can't be read
     */
    private static <T> T convert(Envelope envelope, Class<T> type) {
        try {
            return envelope.data() == null ? null : ApexJson.MAPPER.convertValue(envelope.data(), type);
        } catch (RuntimeException e) {
            return null;
        }
    }
}

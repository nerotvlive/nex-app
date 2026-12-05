package com.zyneonstudios.apex.nexapp.connect;

import com.zyneonstudios.apex.connect.protocol.ApexProtocol;
import com.zyneonstudios.apex.connect.protocol.auth.ChallengeRequest;
import com.zyneonstudios.apex.connect.protocol.auth.ChallengeResponse;
import com.zyneonstudios.apex.connect.protocol.auth.LogoutRequest;
import com.zyneonstudios.apex.connect.protocol.auth.RefreshRequest;
import com.zyneonstudios.apex.connect.protocol.auth.TokenResponse;
import com.zyneonstudios.apex.connect.protocol.auth.VerifyRequest;
import com.zyneonstudios.apex.connect.protocol.user.UserProfile;
import com.zyneonstudios.apex.nexapp.auth.AccountManager;
import com.zyneonstudios.apex.nexapp.auth.AuthenticationException;
import com.zyneonstudios.apex.nexapp.auth.MinecraftAccount;
import com.zyneonstudios.apex.nexapp.logging.Logger;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;

/**
 * Signs Minecraft accounts in to Apex Connect and keeps their sessions.
 * <p>
 * Login: {@code POST /v1/auth/challenge}, the Mojang join with the Minecraft access token of the account, then
 * {@code POST /v1/auth/verify}. The Apex server never sees a Microsoft or Minecraft token. Access tokens only live in
 * memory, refresh tokens in the {@link TokenStore}. Every refresh returns a new refresh token, which replaces the old
 * one right away. Refreshes are serialized per account: while one runs, every other caller waits for its result, a
 * refresh token is never used twice. A rejected refresh token is deleted and the account signs in again without user
 * interaction.
 */
final class ApexAuth {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("ApexConnect");
    /** The Mojang endpoint for joining a server. */
    private static final URI MOJANG_JOIN = URI.create("https://sessionserver.mojang.com/session/minecraft/join");
    /** Access tokens closer than this to their end are renewed before use. */
    private static final Duration RENEW_MARGIN = Duration.ofSeconds(60);

    /**
     * A signed in Apex session.
     *
     * @param uuid                 the Minecraft profile id, as the account manager uses it
     * @param accessToken          the access token, only in memory
     * @param accessTokenExpiresAt the end of the access token
     * @param sessionId            the Apex session id
     * @param user                 the Apex user
     */
    record Session(String uuid, String accessToken, Instant accessTokenExpiresAt, UUID sessionId, UserProfile user) {

        /**
         * @return a text without the token
         */
        @Override
        public String toString() {
            return "Session[" + sessionId + ", " + (user == null ? "?" : user.name()) + "]";
        }
    }

    /**
     * Thrown when the Minecraft account itself has to sign in again in NEX App.
     */
    static final class MinecraftLoginRequiredException extends Exception {

        /**
         * @param cause the error of the account manager
         */
        MinecraftLoginRequiredException(AuthenticationException cause) {
            super(cause.getMessage(), cause);
        }
    }

    /** The REST client. */
    private final ApexHttpClient http;
    /** The refresh tokens. */
    private final TokenStore tokens;
    /** The Minecraft accounts. */
    private final AccountManager accounts;
    /** The device name shown in the session list of the user. */
    private final String deviceName;
    /** The clock. */
    private final Clock clock;
    /** The current session per account. */
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    /** The running renewal per account. */
    private final Map<String, CompletableFuture<Session>> renewals = new ConcurrentHashMap<>();

    /**
     * @param http       the REST client
     * @param tokens     the refresh tokens
     * @param accounts   the Minecraft accounts
     * @param deviceName the device name shown in the session list
     * @param clock      the clock
     */
    ApexAuth(ApexHttpClient http, TokenStore tokens, AccountManager accounts, String deviceName, Clock clock) {
        this.http = http;
        this.tokens = tokens;
        this.accounts = accounts;
        this.deviceName = deviceName;
        this.clock = clock;
    }

    /**
     * Returns a session with a usable access token, renewing it if needed. Blocks on the network.
     *
     * @param uuid the Minecraft profile id
     * @return the session
     * @throws Exception if the session couldn't be renewed, see {@link #renew(String, String)}
     */
    Session session(String uuid) throws Exception {
        Session session = sessions.get(uuid);
        if (session != null && clock.instant().plus(RENEW_MARGIN).isBefore(session.accessTokenExpiresAt())) return session;
        return renew(uuid, session == null ? null : session.accessToken());
    }

    /**
     * Renews the session of an account: refresh, or a new login if there is no usable refresh token. If another
     * caller already renewed the session that had the stale access token, its result is returned instead. Only one
     * renewal per account runs at a time, everyone else waits for it.
     *
     * @param uuid       the Minecraft profile id
     * @param staleToken the access token the caller found unusable, {@code null} if it had none
     * @return the renewed session
     * @throws ApexApiException                 if the server refused the login
     * @throws MinecraftLoginRequiredException if the Minecraft account has to sign in again
     * @throws IOException                      if the server or Mojang couldn't be reached
     * @throws InterruptedException             if the thread was interrupted
     */
    Session renew(String uuid, String staleToken) throws Exception {
        Session current = sessions.get(uuid);
        if (current != null && staleToken != null && !current.accessToken().equals(staleToken)
                && clock.instant().plus(RENEW_MARGIN).isBefore(current.accessTokenExpiresAt())) {
            return current;
        }
        CompletableFuture<Session> mine = new CompletableFuture<>();
        CompletableFuture<Session> running = renewals.putIfAbsent(uuid, mine);
        if (running != null) return await(running);
        try {
            Session session = refreshOrLogin(uuid);
            sessions.put(uuid, session);
            mine.complete(session);
            return session;
        } catch (Exception e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            renewals.remove(uuid, mine);
        }
    }

    /**
     * Forgets the access token of an account, the next {@link #session(String)} renews it.
     *
     * @param uuid the Minecraft profile id
     */
    void invalidate(String uuid) {
        sessions.remove(uuid);
    }

    /**
     * Forgets the session and deletes the refresh token without telling the server, for example after the server
     * revoked the session.
     *
     * @param uuid the Minecraft profile id
     */
    void forget(String uuid) {
        sessions.remove(uuid);
        tokens.delete(uuid);
    }

    /**
     * Signs an account out: ends the session on the server and deletes the refresh token. Network errors are only
     * logged, the token is deleted anyway.
     *
     * @param uuid the Minecraft profile id
     */
    void logout(String uuid) {
        String refreshToken = tokens.load(uuid);
        forget(uuid);
        if (refreshToken == null) return;
        try {
            http.post("/v1/auth/logout", new LogoutRequest(refreshToken), null, Void.class);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            LOGGER.warn("Failed to end the Apex Connect session on the server: " + e.getMessage());
        }
    }

    /**
     * Uses the stored refresh token, or signs in again if there is none or it was rejected.
     *
     * @param uuid the Minecraft profile id
     * @return the new session
     * @throws Exception if both failed
     */
    private Session refreshOrLogin(String uuid) throws Exception {
        String refreshToken = tokens.load(uuid);
        if (refreshToken != null) {
            try {
                return store(uuid, http.post("/v1/auth/refresh", new RefreshRequest(refreshToken), null, TokenResponse.class));
            } catch (ApexApiException e) {
                if (e.status() != 401) throw e;
                LOGGER.info("The Apex Connect refresh token was rejected, signing in again");
                tokens.delete(uuid);
            }
        }
        return login(uuid);
    }

    /**
     * Signs in with the Minecraft account: challenge, Mojang join, verify.
     *
     * @param uuid the Minecraft profile id
     * @return the new session
     * @throws Exception if a step failed
     */
    private Session login(String uuid) throws Exception {
        MinecraftAccount account;
        try {
            account = accounts.getAccount(uuid);
        } catch (AuthenticationException e) {
            if (e.isLoginRequired()) throw new MinecraftLoginRequiredException(e);
            throw new IOException("The Minecraft account couldn't be refreshed: " + e.getMessage(), e);
        }
        ChallengeResponse challenge = http.post("/v1/auth/challenge", new ChallengeRequest(ApexProtocol.CLIENT_NEX_APP), null, ChallengeResponse.class);
        if (challenge == null || challenge.challengeId() == null || challenge.serverId() == null) throw new IOException("The Apex server sent no challenge");
        joinMojang(account, challenge.serverId());
        TokenResponse response = http.post("/v1/auth/verify", new VerifyRequest(challenge.challengeId(), account.username(), deviceName), null, TokenResponse.class);
        LOGGER.info("Signed in to Apex Connect as " + account.username());
        return store(uuid, response);
    }

    /**
     * Tells Mojang that the account joins the server id of the challenge, which the Apex server then checks.
     *
     * @param account  the Minecraft account with a valid access token
     * @param serverId the server id of the challenge
     * @throws IOException          if Mojang refused or couldn't be reached
     * @throws InterruptedException if the thread was interrupted
     */
    private void joinMojang(MinecraftAccount account, String serverId) throws IOException, InterruptedException {
        String body = ApexJson.MAPPER.writeValueAsString(Map.of(
                "accessToken", account.accessToken(),
                "selectedProfile", account.uuid().replace("-", ""),
                "serverId", serverId));
        HttpRequest request = HttpRequest.newBuilder(MOJANG_JOIN)
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json")
                .header("User-Agent", http.userAgent())
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<Void> response = http.http().send(request, HttpResponse.BodyHandlers.discarding());
        if (response.statusCode() / 100 != 2) throw new IOException("The Mojang join failed with HTTP " + response.statusCode());
    }

    /**
     * Stores the tokens of a login or refresh.
     *
     * @param uuid     the Minecraft profile id
     * @param response the answer of the server
     * @return the session
     * @throws IOException if the answer is incomplete
     */
    private Session store(String uuid, TokenResponse response) throws IOException {
        if (response == null || response.accessToken() == null || response.refreshToken() == null || response.accessTokenExpiresAt() == null) {
            throw new IOException("The Apex server sent no tokens");
        }
        tokens.save(uuid, response.refreshToken());
        return new Session(uuid, response.accessToken(), response.accessTokenExpiresAt(), response.sessionId(), response.user());
    }

    /**
     * Waits for a renewal of another caller.
     *
     * @param running the running renewal
     * @return its session
     * @throws Exception its error
     */
    private static Session await(CompletableFuture<Session> running) throws Exception {
        try {
            return running.get();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof Exception cause) throw cause;
            throw e;
        } catch (CancellationException e) {
            throw new IOException("The renewal was cancelled", e);
        }
    }
}

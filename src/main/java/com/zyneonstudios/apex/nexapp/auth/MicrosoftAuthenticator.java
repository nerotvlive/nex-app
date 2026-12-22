package com.zyneonstudios.apex.nexapp.auth;

import com.zyneonstudios.apex.nexapp.utils.Http;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * Signs Minecraft Java accounts in through Microsoft.
 * <p>
 * The flow is Microsoft OAuth (in a {@link MicrosoftLoginWindow}) → Xbox Live → XSTS → Minecraft services.
 * <p>
 * The id of the Azure application is set at build time with the Gradle property {@code nexapp.microsoft.clientid} and
 * read from {@code bootstrap.properties}. Without it signing in fails with a clear error.
 */
public final class MicrosoftAuthenticator {

    /** The port of the redirect URI registered for the Azure application. */
    public static final int REDIRECT_PORT = 48521;
    /** The redirect URI registered for the Azure application. */
    public static final String REDIRECT_URI = "http://localhost:" + REDIRECT_PORT;
    /** The requested Microsoft scopes. */
    public static final String SCOPE = "XboxLive.signin XboxLive.offline_access";

    /** Where people sign in with Microsoft. */
    private static final String AUTHORIZE_URL = "https://login.live.com/oauth20_authorize.srf";
    /** Where codes and refresh tokens are exchanged. */
    private static final String TOKEN_URL = "https://login.live.com/oauth20_token.srf";
    /** Where the Xbox Live token is requested. */
    private static final String XBOX_URL = "https://user.auth.xboxlive.com/user/authenticate";
    /** Where the XSTS token is requested. */
    private static final String XSTS_URL = "https://xsts.auth.xboxlive.com/xsts/authorize";
    /** Where the Minecraft token is requested. */
    private static final String MINECRAFT_LOGIN_URL = "https://api.minecraftservices.com/authentication/login_with_xbox";
    /** Where the Minecraft profile is read. */
    private static final String MINECRAFT_PROFILE_URL = "https://api.minecraftservices.com/minecraft/profile";
    /** The message if the build has no Microsoft application id. */
    private static final String NOT_CONFIGURED = "This build has no Microsoft application id, signing in is not available";

    /** The Microsoft application id, {@code null} if the build has none. */
    private final String clientId;

    /**
     * @param clientId the id of the Azure application, {@code null} or an invalid id disables signing in
     */
    public MicrosoftAuthenticator(String clientId) {
        this.clientId = clientId != null && clientId.trim().matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}") ? clientId.trim() : null;
    }

    /**
     * @return {@code true} if an application id is configured, so accounts can sign in
     */
    public boolean isConfigured() {
        return clientId != null;
    }

    /**
     * Opens the sign in window and signs the chosen account in. The window always offers the account selection,
     * so further accounts can be added.
     *
     * @return a future with the signed in account
     */
    public CompletableFuture<MinecraftAccount> login() {
        if (clientId == null) return CompletableFuture.failedFuture(new AuthenticationException(NOT_CONFIGURED, false));
        String url = AUTHORIZE_URL + "?" + form(Map.of(
                "client_id", clientId,
                "response_type", "code",
                "scope", SCOPE,
                "redirect_uri", REDIRECT_URI,
                "prompt", "select_account"
        ));
        return new MicrosoftLoginWindow(REDIRECT_PORT).open(url).thenApplyAsync(code -> {
            try {
                return authenticate(microsoftToken(Map.of("code", code, "grant_type", "authorization_code")));
            } catch (AuthenticationException e) {
                throw new RuntimeException(e);
            }
        }, runnable -> Thread.ofPlatform().daemon().name("nex-login").start(runnable));
    }

    /**
     * Gets a new access token for a signed in account. Blocks on the network.
     *
     * @param refreshToken the Microsoft refresh token of the account
     * @return the refreshed account with a new refresh token
     * @throws AuthenticationException if the refresh fails, {@link AuthenticationException#isLoginRequired()} tells
     *                                 whether the account has to sign in again
     */
    public MinecraftAccount refresh(String refreshToken) throws AuthenticationException {
        if (refreshToken == null || refreshToken.isBlank()) throw new AuthenticationException("No refresh token stored", true);
        return authenticate(microsoftToken(Map.of("refresh_token", refreshToken, "grant_type", "refresh_token")));
    }

    /**
     * Goes from the Microsoft token over Xbox Live and XSTS to the Minecraft token and profile.
     *
     * @param microsoft the token answer of Microsoft
     * @return the signed in account
     * @throws AuthenticationException if a step fails
     */
    private MinecraftAccount authenticate(JsonNode microsoft) throws AuthenticationException {
        String microsoftToken = microsoft.path("access_token").asString(null);
        String refreshToken = microsoft.path("refresh_token").asString(null);
        if (microsoftToken == null) throw new AuthenticationException("Microsoft returned no access token", false);

        ObjectNode xboxRequest = Json.object();
        xboxRequest.putObject("Properties").put("AuthMethod", "RPS").put("SiteName", "user.auth.xboxlive.com").put("RpsTicket", "d=" + microsoftToken);
        xboxRequest.put("RelyingParty", "http://auth.xboxlive.com").put("TokenType", "JWT");
        JsonNode xbox = postJson(XBOX_URL, xboxRequest, null);
        String xboxToken = xbox.path("Token").asString(null);
        String userHash = xbox.path("DisplayClaims").path("xui").path(0).path("uhs").asString(null);
        if (xboxToken == null || userHash == null) throw new AuthenticationException("Xbox Live returned no token", false);

        ObjectNode xstsRequest = Json.object();
        ObjectNode properties = xstsRequest.putObject("Properties").put("SandboxId", "RETAIL");
        properties.putArray("UserTokens").add(xboxToken);
        xstsRequest.put("RelyingParty", "rp://api.minecraftservices.com/").put("TokenType", "JWT");
        JsonNode xsts = postJson(XSTS_URL, xstsRequest, null);
        String xstsToken = xsts.path("Token").asString(null);
        if (xstsToken == null) throw new AuthenticationException(xstsError(xsts), false);

        JsonNode minecraft = postJson(MINECRAFT_LOGIN_URL, Json.object().put("identityToken", "XBL3.0 x=" + userHash + ";" + xstsToken), null);
        String accessToken = minecraft.path("access_token").asString(null);
        if (accessToken == null) throw new AuthenticationException("Minecraft returned no access token", false);
        Instant expiresAt = Instant.now().plusSeconds(minecraft.path("expires_in").asLong(86400));

        JsonNode profile = getJson(MINECRAFT_PROFILE_URL, accessToken);
        String uuid = profile.path("id").asString(null);
        String name = profile.path("name").asString(null);
        if (uuid == null || name == null) throw new AuthenticationException("This Microsoft account doesn't own Minecraft: Java Edition", false);
        return new MinecraftAccount(uuid.replace("-", "").toLowerCase(), name, accessToken, expiresAt, refreshToken);
    }

    /**
     * @param grant the grant, for example an authorization code or a refresh token
     * @return the token answer of Microsoft
     * @throws AuthenticationException if Microsoft refuses or can't be reached
     */
    private JsonNode microsoftToken(Map<String, String> grant) throws AuthenticationException {
        if (clientId == null) throw new AuthenticationException(NOT_CONFIGURED, false);
        Map<String, String> parameters = new LinkedHashMap<>(grant);
        parameters.put("client_id", clientId);
        parameters.put("redirect_uri", REDIRECT_URI);
        parameters.put("scope", SCOPE);
        HttpRequest request = Http.request(TOKEN_URL)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(form(parameters)))
                .build();
        JsonNode response = send(request, "Microsoft");
        if (response.has("error")) {
            String error = response.path("error").asString("");
            boolean loginRequired = error.equals("invalid_grant") || error.equals("interaction_required");
            throw new AuthenticationException("Microsoft sign in failed: " + response.path("error_description").asString(error), loginRequired);
        }
        return response;
    }

    /**
     * @param url    the address
     * @param body   the JSON to send
     * @param bearer the token, {@code null} for none
     * @return the answer
     * @throws AuthenticationException if the service refuses or can't be reached
     */
    private JsonNode postJson(String url, JsonNode body, String bearer) throws AuthenticationException {
        HttpRequest.Builder request = Http.request(url)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        if (bearer != null) request.header("Authorization", "Bearer " + bearer);
        return send(request.build(), url);
    }

    /**
     * @param url    the address
     * @param bearer the token
     * @return the answer
     * @throws AuthenticationException if the service refuses or can't be reached
     */
    private JsonNode getJson(String url, String bearer) throws AuthenticationException {
        return send(Http.request(url).header("Accept", "application/json").header("Authorization", "Bearer " + bearer).GET().build(), url);
    }

    /**
     * @param request the request
     * @param service the address, named in error messages
     * @return the answer as JSON
     * @throws AuthenticationException if the service refuses or can't be reached
     */
    private JsonNode send(HttpRequest request, String service) throws AuthenticationException {
        try {
            HttpResponse<String> response = Http.client().send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode body = response.body() == null || response.body().isBlank() ? Json.object() : Json.mapper().readTree(response.body());
            if (response.statusCode() >= 500) throw new AuthenticationException(service + " is not available (HTTP " + response.statusCode() + ")", false);
            if (response.statusCode() == 404 && request.uri().toString().equals(MINECRAFT_PROFILE_URL)) return Json.object();
            if (response.statusCode() >= 400 && !body.has("error") && !body.has("XErr")) {
                throw new AuthenticationException(service + " rejected the request (HTTP " + response.statusCode() + ")", false);
            }
            return body;
        } catch (AuthenticationException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AuthenticationException("Interrupted while signing in", e);
        } catch (Exception e) {
            throw new AuthenticationException("Failed to reach " + service + ": " + e.getMessage(), e);
        }
    }

    /**
     * @param xsts the error answer of XSTS
     * @return a message people understand
     */
    private static String xstsError(JsonNode xsts) {
        long code = xsts.path("XErr").asLong(0);
        if (code == 2148916233L) return "This Microsoft account has no Xbox profile yet, sign in on minecraft.net once";
        if (code == 2148916235L) return "Xbox Live is not available in your country";
        if (code == 2148916236L || code == 2148916237L) return "This account needs an adult verification on xbox.com";
        if (code == 2148916238L) return "This child account has to be added to a family by an adult";
        return "Xbox Live authorization failed" + (code != 0 ? " (" + code + ")" : "");
    }

    /**
     * @param value a text
     * @return it encoded for a form
     */
    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /**
     * @param parameters the form fields
     * @return them as {@code application/x-www-form-urlencoded} body
     */
    private static String form(Map<String, String> parameters) {
        return parameters.entrySet().stream()
                .map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue()))
                .collect(Collectors.joining("&"));
    }
}

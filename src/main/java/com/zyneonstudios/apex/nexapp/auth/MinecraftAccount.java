package com.zyneonstudios.apex.nexapp.auth;

import fr.theshark34.openlauncherlib.minecraft.AuthInfos;

import java.time.Duration;
import java.time.Instant;

/**
 * A Minecraft Java account signed in through Microsoft.
 *
 * @param uuid         the Minecraft profile id without dashes
 * @param username     the Minecraft name
 * @param accessToken  the Minecraft access token, {@code null} until the account was refreshed in this session
 * @param expiresAt    when the access token expires, {@code null} if there is no access token
 * @param refreshToken the Microsoft refresh token used to get new access tokens
 */
public record MinecraftAccount(String uuid, String username, String accessToken, Instant expiresAt, String refreshToken) {

    private static final Duration EXPIRY_MARGIN = Duration.ofMinutes(5);

    /**
     * Creates an account that is only known by its profile, for example after loading it from disk.
     *
     * @param uuid         the profile id
     * @param username     the Minecraft name
     * @param refreshToken the stored refresh token, may be {@code null}
     * @return the account without access token
     */
    public static MinecraftAccount stored(String uuid, String username, String refreshToken) {
        return new MinecraftAccount(uuid, username, null, null, refreshToken);
    }

    /**
     * @return {@code true} if the access token exists and is valid for at least five more minutes
     */
    public boolean hasValidAccessToken() {
        return accessToken != null && expiresAt != null && Instant.now().plus(EXPIRY_MARGIN).isBefore(expiresAt);
    }

    /**
     * @return the account data in the format OpenLauncherLib needs to launch the game
     */
    public AuthInfos toAuthInfos() {
        return new AuthInfos(username, accessToken, uuid);
    }

    @Override
    public String toString() {
        return "MinecraftAccount[" + username + ", " + uuid + "]";
    }
}

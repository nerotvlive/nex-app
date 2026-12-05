package com.zyneonstudios.apex.nexapp.minecraft;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/**
 * The player a game is launched for.
 *
 * @param username    the Minecraft name
 * @param uuid        the profile id without dashes
 * @param accessToken the Minecraft access token
 * @param xuid        the Xbox user id, empty if unknown
 * @param clientId    the client id of the launcher, empty if unknown
 * @param userType    {@code msa} for Microsoft accounts, {@code legacy} for offline sessions
 */
public record MinecraftSession(String username, String uuid, String accessToken, String xuid, String clientId, String userType) {

    /**
     * Checks the values and replaces missing optional ones with empty texts.
     *
     * @param username    the Minecraft name
     * @param uuid        the profile id, dashes are removed
     * @param accessToken the access token
     * @param xuid        the Xbox user id or {@code null}
     * @param clientId    the client id or {@code null}
     * @param userType    the user type or {@code null} for {@code msa}
     */
    public MinecraftSession {
        Objects.requireNonNull(username, "username");
        uuid = Objects.requireNonNull(uuid, "uuid").replace("-", "");
        Objects.requireNonNull(accessToken, "accessToken");
        xuid = xuid == null ? "" : xuid;
        clientId = clientId == null ? "" : clientId;
        userType = userType == null || userType.isBlank() ? "msa" : userType;
    }

    /**
     * Creates the session of a Microsoft account.
     *
     * @param username    the Minecraft name
     * @param uuid        the profile id
     * @param accessToken the Minecraft access token
     */
    public MinecraftSession(String username, String uuid, String accessToken) {
        this(username, uuid, accessToken, "", "", "msa");
    }

    /**
     * Creates an offline session, which can only join servers in offline mode and singleplayer worlds.
     *
     * @param username the name to play with
     * @return the session with the offline profile id Minecraft servers use for this name
     */
    public static MinecraftSession offline(String username) {
        UUID uuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8));
        return new MinecraftSession(username, uuid.toString(), "0", "", "", "legacy");
    }

    @Override
    public String toString() {
        return "MinecraftSession[" + username + ", " + uuid + "]";
    }
}

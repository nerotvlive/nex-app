package com.zyneonstudios.apex.nexapp.integrations.discord;

import tools.jackson.databind.JsonNode;

/**
 * A Discord user.
 *
 * @param id         the user id
 * @param username   the unique user name
 * @param globalName the display name, may be {@code null}
 * @param avatar     the avatar hash, may be {@code null}
 */
public record DiscordUser(String id, String username, String globalName, String avatar) {

    /**
     * @param user the user object of the ready event
     * @return the user
     */
    static DiscordUser of(JsonNode user) {
        if (user == null || user.isMissingNode() || user.isNull()) return null;
        return new DiscordUser(text(user, "id"), text(user, "username"), text(user, "global_name"), text(user, "avatar"));
    }

    /**
     * @param node  an object
     * @param field the name of a field
     * @return its text, {@code null} if it is missing
     */
    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }

    /**
     * @return the display name or the user name if there is none
     */
    public String displayName() {
        return globalName != null && !globalName.isBlank() ? globalName : username;
    }
}

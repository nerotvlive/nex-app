package com.zyneonstudios.apex.nexapp.integrations.discord;

import tools.jackson.databind.JsonNode;

public record DiscordUser(String id, String username, String globalName, String avatar) {

    static DiscordUser of(JsonNode user) {
        if (user == null || user.isMissingNode() || user.isNull()) return null;
        return new DiscordUser(text(user, "id"), text(user, "username"), text(user, "global_name"), text(user, "avatar"));
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }

    public String displayName() {
        return globalName != null && !globalName.isBlank() ? globalName : username;
    }
}

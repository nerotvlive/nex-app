package com.zyneonstudios.apex.nexapp.integrations.discord;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public record DiscordActivity(Type type, String details, String state, Instant start, Instant end, String largeImage, String largeText, String smallImage, String smallText, String partyId, int partySize, int partyMax, List<Button> buttons) {

    private static final int MAX_TEXT = 128;
    private static final int MAX_BUTTON_LABEL = 32;
    private static final int MAX_BUTTON_URL = 512;
    private static final int MAX_BUTTONS = 2;

    public enum Type {
        PLAYING(0),
        LISTENING(2),
        WATCHING(3),
        COMPETING(5);

        private final int code;

        Type(int code) {
            this.code = code;
        }

        public int getCode() {
            return code;
        }
    }

    public record Button(String label, String url) {
    }

    public DiscordActivity {
        buttons = buttons == null ? List.of() : List.copyOf(buttons.subList(0, Math.min(buttons.size(), MAX_BUTTONS)));
    }

    public static Builder builder() {
        return new Builder();
    }

    public Builder toBuilder() {
        Builder builder = new Builder().type(type).details(details).state(state).start(start).end(end).largeImage(largeImage, largeText).smallImage(smallImage, smallText);
        if (partyId != null) builder.party(partyId, partySize, partyMax);
        for (Button button : buttons) builder.button(button.label(), button.url());
        return builder;
    }

    ObjectNode toJson(ObjectMapper mapper) {
        ObjectNode activity = mapper.createObjectNode();
        if (type != null) activity.put("type", type.getCode());
        putText(activity, "details", details);
        putText(activity, "state", state);
        if (start != null || end != null) {
            ObjectNode timestamps = activity.putObject("timestamps");
            if (start != null) timestamps.put("start", start.toEpochMilli());
            if (end != null) timestamps.put("end", end.toEpochMilli());
        }
        if (largeImage != null || smallImage != null) {
            ObjectNode assets = activity.putObject("assets");
            putText(assets, "large_image", largeImage);
            putText(assets, "large_text", largeText);
            putText(assets, "small_image", smallImage);
            putText(assets, "small_text", smallText);
        }
        if (partyId != null) {
            ObjectNode party = activity.putObject("party");
            party.put("id", partyId);
            if (partySize > 0 && partyMax >= partySize) party.putArray("size").add(partySize).add(partyMax);
        }
        if (!buttons.isEmpty()) {
            ArrayNode array = activity.putArray("buttons");
            for (Button button : buttons) {
                if (button.label() == null || button.label().isBlank() || button.url() == null || button.url().isBlank()) continue;
                array.addObject().put("label", limit(button.label(), MAX_BUTTON_LABEL)).put("url", limit(button.url(), MAX_BUTTON_URL));
            }
            if (array.isEmpty()) activity.remove("buttons");
        }
        return activity;
    }

    private static void putText(ObjectNode node, String field, String value) {
        if (value == null || value.isBlank()) return;
        String text = limit(value.strip(), MAX_TEXT);
        node.put(field, text.length() < 2 ? text + "​" : text);
    }

    private static String limit(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max - 1) + "…";
    }

    public static final class Builder {

        private Type type = Type.PLAYING;
        private String details;
        private String state;
        private Instant start;
        private Instant end;
        private String largeImage;
        private String largeText;
        private String smallImage;
        private String smallText;
        private String partyId;
        private int partySize;
        private int partyMax;
        private final List<Button> buttons = new ArrayList<>();

        public Builder type(Type type) {
            this.type = type;
            return this;
        }

        public Builder details(String details) {
            this.details = details;
            return this;
        }

        public Builder state(String state) {
            this.state = state;
            return this;
        }

        public Builder start(Instant start) {
            this.start = start;
            return this;
        }

        public Builder startNow() {
            return start(Instant.now());
        }

        public Builder clearTimestamps() {
            this.start = null;
            this.end = null;
            return this;
        }

        public Builder end(Instant end) {
            this.end = end;
            return this;
        }

        public Builder largeImage(String key, String text) {
            this.largeImage = key;
            this.largeText = text;
            return this;
        }

        public Builder smallImage(String key, String text) {
            this.smallImage = key;
            this.smallText = text;
            return this;
        }

        public Builder party(String id, int size, int max) {
            this.partyId = id;
            this.partySize = size;
            this.partyMax = max;
            return this;
        }

        public Builder clearParty() {
            return party(null, 0, 0);
        }

        public Builder button(String label, String url) {
            if (buttons.size() < MAX_BUTTONS) buttons.add(new Button(label, url));
            return this;
        }

        public Builder clearButtons() {
            buttons.clear();
            return this;
        }

        public DiscordActivity build() {
            return new DiscordActivity(type, details, state, start, end, largeImage, largeText, smallImage, smallText, partyId, partySize, partyMax, buttons);
        }
    }
}

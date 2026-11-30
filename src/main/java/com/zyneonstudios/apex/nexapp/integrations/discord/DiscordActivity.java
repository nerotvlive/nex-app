package com.zyneonstudios.apex.nexapp.integrations.discord;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * A Discord activity. Texts are cut to the lengths Discord accepts.
 *
 * @param type       the activity type
 * @param details    the first line
 * @param state      the second line
 * @param start      the start shown as elapsed time
 * @param end        the end shown as remaining time
 * @param largeImage an image key of the Discord application or an image URL
 * @param largeText  the tooltip of the large image
 * @param smallImage an image key of the Discord application or an image URL
 * @param smallText  the tooltip of the small image
 * @param partyId    the party id
 * @param partySize  the current party size
 * @param partyMax   the maximum party size
 * @param buttons    up to two buttons
 */
public record DiscordActivity(Type type, String details, String state, Instant start, Instant end, String largeImage, String largeText, String smallImage, String smallText, String partyId, int partySize, int partyMax, List<Button> buttons) {

    private static final int MAX_TEXT = 128;
    private static final int MAX_BUTTON_LABEL = 32;
    private static final int MAX_BUTTON_URL = 512;
    private static final int MAX_BUTTONS = 2;

    /** The activity types Discord accepts from rich presence clients. */
    public enum Type {
        PLAYING(0),
        LISTENING(2),
        WATCHING(3),
        COMPETING(5);

        private final int code;

        Type(int code) {
            this.code = code;
        }

        /**
         * @return the code Discord uses for the type
         */
        public int getCode() {
            return code;
        }
    }

    /**
     * A link button.
     *
     * @param label the label, up to 32 characters
     * @param url   the link
     */
    public record Button(String label, String url) {
    }

    public DiscordActivity {
        buttons = buttons == null ? List.of() : List.copyOf(buttons.subList(0, Math.min(buttons.size(), MAX_BUTTONS)));
    }

    /**
     * @return a builder for a new activity
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * @return a builder with the values of this activity
     */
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

    /** Builds a {@link DiscordActivity}. */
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

        /**
         * @param type the activity type
         * @return this builder
         */
        public Builder type(Type type) {
            this.type = type;
            return this;
        }

        /**
         * @param details the first line
         * @return this builder
         */
        public Builder details(String details) {
            this.details = details;
            return this;
        }

        /**
         * @param state the second line
         * @return this builder
         */
        public Builder state(String state) {
            this.state = state;
            return this;
        }

        /**
         * @param start the start shown as elapsed time
         * @return this builder
         */
        public Builder start(Instant start) {
            this.start = start;
            return this;
        }

        /**
         * @return this builder with the elapsed time starting now
         */
        public Builder startNow() {
            return start(Instant.now());
        }

        /**
         * @return this builder without elapsed and remaining time
         */
        public Builder clearTimestamps() {
            this.start = null;
            this.end = null;
            return this;
        }

        /**
         * @param end the end shown as remaining time
         * @return this builder
         */
        public Builder end(Instant end) {
            this.end = end;
            return this;
        }

        /**
         * @param key  an image key or URL
         * @param text the tooltip
         * @return this builder
         */
        public Builder largeImage(String key, String text) {
            this.largeImage = key;
            this.largeText = text;
            return this;
        }

        /**
         * @param key  an image key or URL
         * @param text the tooltip
         * @return this builder
         */
        public Builder smallImage(String key, String text) {
            this.smallImage = key;
            this.smallText = text;
            return this;
        }

        /**
         * @param id   the party id
         * @param size the current party size
         * @param max  the maximum party size
         * @return this builder
         */
        public Builder party(String id, int size, int max) {
            this.partyId = id;
            this.partySize = size;
            this.partyMax = max;
            return this;
        }

        /**
         * @return this builder without party
         */
        public Builder clearParty() {
            return party(null, 0, 0);
        }

        /**
         * Adds a button, ignored once there are two.
         *
         * @param label the label
         * @param url   the link
         * @return this builder
         */
        public Builder button(String label, String url) {
            if (buttons.size() < MAX_BUTTONS) buttons.add(new Button(label, url));
            return this;
        }

        /**
         * @return this builder without buttons
         */
        public Builder clearButtons() {
            buttons.clear();
            return this;
        }

        /**
         * @return the activity
         */
        public DiscordActivity build() {
            return new DiscordActivity(type, details, state, start, end, largeImage, largeText, smallImage, smallText, partyId, partySize, partyMax, buttons);
        }
    }
}

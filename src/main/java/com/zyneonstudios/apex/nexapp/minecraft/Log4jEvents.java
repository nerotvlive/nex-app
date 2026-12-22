package com.zyneonstudios.apex.nexapp.minecraft;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the log4j XML events Minecraft writes to its console (the logging configuration of the version uses an XML
 * layout for launchers) into readable lines like {@code [12:00:00] [Render thread/INFO] [Minecraft]: Setting user}.
 * Lines that aren't part of an event, for example output of the JVM, pass through unchanged. Not thread-safe; one
 * instance reads one stream.
 */
public final class Log4jEvents implements Consumer<String> {

    /** The start of an event. */
    private static final String EVENT_START = "<log4j:Event";

    /** The end of an event. */
    private static final String EVENT_END = "</log4j:Event>";

    /** An attribute of the start tag. */
    private static final Pattern ATTRIBUTE = Pattern.compile("(\\w+)=\"([^\"]*)\"");

    /** The most lines one event may have before it is given up and passed through as it is. */
    static final int MAX_EVENT_LINES = 5_000;

    /** The time of the lines. */
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    /** Receives the readable lines. */
    private final Consumer<String> output;

    /** The zone of the times. */
    private final ZoneId zone;

    /** The raw lines of the event that is read, {@code null} outside of an event. */
    private List<String> event;

    /**
     * @param output receives the readable lines
     */
    public Log4jEvents(Consumer<String> output) {
        this(output, ZoneId.systemDefault());
    }

    /**
     * @param output receives the readable lines
     * @param zone   the zone of the times
     */
    Log4jEvents(Consumer<String> output, ZoneId zone) {
        this.output = output;
        this.zone = zone;
    }

    /**
     * Reads the next line of the console.
     *
     * @param line the line
     */
    @Override
    public void accept(String line) {
        if (event == null) {
            int start = line.indexOf(EVENT_START);
            if (start < 0 || !line.substring(0, start).isBlank()) {
                output.accept(line);
                return;
            }
            event = new ArrayList<>();
        }
        event.add(line);
        if (line.contains(EVENT_END)) {
            List<String> lines = event;
            event = null;
            emit(String.join("\n", lines));
        } else if (event.size() > MAX_EVENT_LINES) {
            flush();
        }
    }

    /**
     * Passes the lines of an unfinished event through as they are, for example when the stream ends.
     */
    public void flush() {
        List<String> lines = event;
        event = null;
        if (lines != null) lines.forEach(output);
    }

    /**
     * Writes one event as readable lines: the head with the first line of the message, then the other lines of the
     * message and of the exception.
     *
     * @param xml the whole event
     */
    private void emit(String xml) {
        int tagEnd = xml.indexOf('>');
        String tag = tagEnd < 0 ? xml : xml.substring(0, tagEnd);
        String logger = "";
        String level = "INFO";
        String thread = "";
        long timestamp = -1;
        Matcher matcher = ATTRIBUTE.matcher(tag);
        while (matcher.find()) {
            String value = unescape(matcher.group(2));
            switch (matcher.group(1)) {
                case "logger" -> logger = value;
                case "level" -> level = value;
                case "thread" -> thread = value;
                case "timestamp" -> {
                    try {
                        timestamp = Long.parseLong(value);
                    } catch (NumberFormatException e) {
                        timestamp = -1;
                    }
                }
                default -> {
                }
            }
        }
        String message = content(xml, "log4j:Message");
        String throwable = content(xml, "log4j:Throwable");
        StringBuilder head = new StringBuilder();
        if (timestamp >= 0) head.append('[').append(TIME.format(Instant.ofEpochMilli(timestamp).atZone(zone))).append("] ");
        head.append('[').append(thread).append('/').append(level).append("] ");
        if (!logger.isEmpty()) head.append('[').append(shortLogger(logger)).append("] ");
        String[] lines = (message == null ? "" : message).split("\\r?\\n", -1);
        output.accept(head.toString().stripTrailing() + ": " + lines[0]);
        for (int index = 1; index < lines.length; index++) {
            if (index < lines.length - 1 || !lines[index].isEmpty()) output.accept(lines[index]);
        }
        if (throwable != null) {
            for (String line : throwable.split("\\r?\\n")) {
                if (!line.isEmpty()) output.accept(line);
            }
        }
    }

    /**
     * @param logger the name of a logger, often a class name
     * @return the simple class name for class names, the name itself otherwise
     */
    static String shortLogger(String logger) {
        if (logger.matches("([a-z_$][\\w$]*\\.)+[A-Z][\\w$]*")) return logger.substring(logger.lastIndexOf('.') + 1);
        return logger;
    }

    /**
     * @param xml an event
     * @param tag the name of an element in it
     * @return the text of the element, from a CDATA section or with entities resolved; {@code null} if it is missing
     */
    static String content(String xml, String tag) {
        int open = xml.indexOf("<" + tag + ">");
        if (open < 0) return null;
        int start = open + tag.length() + 2;
        int close = xml.indexOf("</" + tag + ">", start);
        if (close < 0) return null;
        String inner = xml.substring(start, close);
        StringBuilder text = new StringBuilder();
        int index = 0;
        while (index < inner.length()) {
            int cdata = inner.indexOf("<![CDATA[", index);
            if (cdata < 0) {
                text.append(unescape(inner.substring(index)));
                break;
            }
            text.append(unescape(inner.substring(index, cdata)));
            int end = inner.indexOf("]]>", cdata + 9);
            if (end < 0) {
                text.append(inner.substring(cdata + 9));
                break;
            }
            text.append(inner, cdata + 9, end);
            index = end + 3;
        }
        return text.toString();
    }

    /**
     * @param text XML text
     * @return the text with the predefined entities resolved
     */
    static String unescape(String text) {
        if (text.indexOf('&') < 0) return text;
        return text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
    }
}

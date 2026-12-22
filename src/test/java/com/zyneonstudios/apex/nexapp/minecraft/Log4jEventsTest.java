package com.zyneonstudios.apex.nexapp.minecraft;

import org.junit.jupiter.api.Test;

import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests the conversion of the log4j XML console output into readable lines.
 */
class Log4jEventsTest {

    /**
     * @param input console lines
     * @return what the converter makes of them
     */
    private static List<String> convert(String... input) {
        List<String> lines = new ArrayList<>();
        Log4jEvents events = new Log4jEvents(lines::add, ZoneOffset.UTC);
        for (String line : input) events.accept(line);
        events.flush();
        return lines;
    }

    /**
     * Events become one line with time, thread, level and logger; other lines pass through.
     */
    @Test
    void convertsEvents() {
        assertEquals(List.of("[00:00:01] [Render thread/INFO] [Minecraft]: Setting user: Dev", "WARNING: A terminally deprecated method"),
                convert("<log4j:Event logger=\"net.minecraft.client.Minecraft\" timestamp=\"1000\" level=\"INFO\" thread=\"Render thread\">",
                        "  <log4j:Message><![CDATA[Setting user: Dev]]></log4j:Message>",
                        "</log4j:Event>",
                        "WARNING: A terminally deprecated method"));
        assertEquals(List.of("[00:00:00] [main/WARN] [FabricLoader/Mixin]: a < b"),
                convert("<log4j:Event logger=\"FabricLoader/Mixin\" timestamp=\"0\" level=\"WARN\" thread=\"main\"><log4j:Message>a &lt; b</log4j:Message></log4j:Event>"));
    }

    /**
     * Messages over several lines and exceptions keep their lines.
     */
    @Test
    void keepsStackTraces() {
        assertEquals(List.of("[00:00:00] [main/ERROR] [Test]: Failed", "second line", "java.lang.IllegalStateException: boom", "\tat a.B.c(B.java:1)"),
                convert("<log4j:Event logger=\"Test\" timestamp=\"0\" level=\"ERROR\" thread=\"main\">",
                        "<log4j:Message><![CDATA[Failed",
                        "second line]]></log4j:Message>",
                        "<log4j:Throwable><![CDATA[java.lang.IllegalStateException: boom",
                        "\tat a.B.c(B.java:1)",
                        "]]></log4j:Throwable>",
                        "</log4j:Event>"));
    }

    /**
     * An event that never ends is passed through when the stream ends.
     */
    @Test
    void flushesUnfinishedEvents() {
        assertEquals(List.of("<log4j:Event logger=\"x\">", "half"), convert("<log4j:Event logger=\"x\">", "half"));
    }
}

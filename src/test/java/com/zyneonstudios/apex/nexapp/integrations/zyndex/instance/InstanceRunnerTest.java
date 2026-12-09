package com.zyneonstudios.apex.nexapp.integrations.zyndex.instance;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests how the argument fields of the instance settings are read.
 */
class InstanceRunnerTest {

    /**
     * Arguments are split at spaces, quotes keep text together.
     */
    @Test
    void argumentsAreSplitAtSpaces() {
        assertEquals(List.of("-Dfoo=bar", "-XX:+UseG1GC"), InstanceRunner.split("  -Dfoo=bar   -XX:+UseG1GC "));
        assertEquals(List.of("-Dname=My World", "-Xss1m"), InstanceRunner.split("\"-Dname=My World\" -Xss1m"));
        assertEquals(List.of(), InstanceRunner.split("   "));
    }

    /**
     * Only entries with a valid variable name are used.
     */
    @Test
    void environmentNeedsValidNames() {
        Map<String, String> variables = InstanceRunner.environment("MESA_GL_VERSION_OVERRIDE=4.6 1BAD=x NOVALUE =x EMPTY=");

        assertEquals(Map.of("MESA_GL_VERSION_OVERRIDE", "4.6", "EMPTY", ""), variables);
    }
}

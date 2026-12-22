package com.zyneonstudios.apex.nexapp.minecraft;

import tools.jackson.databind.JsonNode;

import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Evaluates the {@code rules} of libraries and arguments in version files.
 */
final class Rules {

    /** Only static methods. */
    private Rules() {
    }

    /**
     * Applies the rules like the official launcher: without rules everything is allowed, otherwise the last matching
     * rule decides and nothing is allowed if no rule matches.
     *
     * @param rules    the rule array, may be {@code null}
     * @param features the launcher features that are enabled
     * @return {@code true} if the element applies to this system and these features
     */
    static boolean allowed(JsonNode rules, Map<String, Boolean> features) {
        if (rules == null || !rules.isArray() || rules.size() == 0) return true;
        boolean allowed = false;
        for (JsonNode rule : rules) {
            if (matches(rule, features)) allowed = "allow".equals(Nodes.text(rule, "action"));
        }
        return allowed;
    }

    /**
     * @param rule     a rule
     * @param features the enabled features
     * @return {@code true} if the rule applies to this system and these features
     */
    private static boolean matches(JsonNode rule, Map<String, Boolean> features) {
        JsonNode os = rule.get("os");
        if (os != null && os.isObject()) {
            String name = Nodes.text(os, "name");
            if (name != null && !name.equals(Platform.osName())) return false;
            String arch = Nodes.text(os, "arch");
            if (arch != null && !arch.equals(Platform.ruleArch())) return false;
            String version = Nodes.text(os, "version");
            if (version != null) {
                try {
                    if (!Pattern.compile(version).matcher(System.getProperty("os.version", "")).find()) return false;
                } catch (PatternSyntaxException e) {
                    return false;
                }
            }
        }
        JsonNode required = rule.get("features");
        if (required != null && required.isObject()) {
            for (Map.Entry<String, JsonNode> feature : required.properties()) {
                boolean wanted = feature.getValue().isBoolean() && feature.getValue().asBoolean();
                if (features.getOrDefault(feature.getKey(), false) != wanted) return false;
            }
        }
        return true;
    }
}

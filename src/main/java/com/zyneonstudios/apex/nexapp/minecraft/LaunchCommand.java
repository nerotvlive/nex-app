package com.zyneonstudios.apex.nexapp.minecraft;

import tools.jackson.databind.JsonNode;

import java.io.File;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds the command line of a game from its version files, like the official launcher does.
 */
final class LaunchCommand {

    /** A {@code ${name}} placeholder of the version files. */
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}]+)}");
    /** The port used if a server address has none. */
    private static final int DEFAULT_PORT = 25565;

    /** Only static methods. */
    private LaunchCommand() {
    }

    /**
     * @param paths      the shared Minecraft directory
     * @param version    the version to start
     * @param options    the launch options
     * @param java       the Java executable
     * @param natives    the directory with the extracted native libraries
     * @param gameAssets the asset directory of old versions
     * @param logging    the log4j configuration or {@code null}
     * @param legacyTweaker the early directory helper classpath or {@code null}
     * @param patches    the legacy compatibility overlay or {@code null}
     * @return the full command line
     * @throws GameInstallException if the version has no main class
     */
    static List<String> build(MinecraftPaths paths, ResolvedVersion version, LaunchOptions options, Path java, Path natives, Path gameAssets, Path logging, Path legacyTweaker, LegacyPatches patches) throws GameInstallException {
        String mainClass = version.mainClass();
        if (mainClass == null) throw new GameInstallException("Version " + version.id() + " has no main class");
        boolean resolution = options.width() > 0 && options.height() > 0;
        String server = options.server() == null ? null : serverAddress(options.server());
        boolean quickPlay = server != null && version.usesFeature("is_quick_play_multiplayer");
        Map<String, Boolean> features = new HashMap<>();
        features.put("is_demo_user", false);
        features.put("has_custom_resolution", resolution);
        features.put("is_quick_play_multiplayer", quickPlay);

        Set<String> classpath = new LinkedHashSet<>();
        for (Library library : version.libraries(paths)) {
            if (!library.natives()) classpath.add(library.path().toString());
        }
        classpath.add(paths.versionJar(version.id()).toString());
        if (legacyTweaker != null) classpath.add(legacyTweaker.toString());

        MinecraftSession session = options.session();
        Map<String, String> values = new HashMap<>();
        values.put("auth_player_name", session.username());
        values.put("auth_uuid", session.uuid());
        values.put("auth_access_token", session.accessToken());
        values.put("auth_session", patches != null ? patches.sessionArgument(session) : "token:" + session.accessToken() + ":" + session.uuid());
        values.put("auth_xuid", session.xuid());
        values.put("clientid", session.clientId());
        values.put("user_type", session.userType());
        values.put("user_properties", "{}");
        values.put("version_name", version.id());
        values.put("version_type", version.type());
        values.put("game_directory", options.gameDirectory().toString());
        values.put("assets_root", paths.assets().toString());
        values.put("assets_index_name", version.assetsId());
        values.put("game_assets", gameAssets.toString());
        values.put("natives_directory", natives.toString());
        values.put("launcher_name", options.launcherName());
        values.put("launcher_version", options.launcherVersion());
        values.put("classpath", String.join(File.pathSeparator, classpath));
        values.put("classpath_separator", File.pathSeparator);
        values.put("library_directory", paths.libraries().toString());
        if (resolution) {
            values.put("resolution_width", String.valueOf(options.width()));
            values.put("resolution_height", String.valueOf(options.height()));
        }
        if (quickPlay) values.put("quickPlayMultiplayer", server);

        List<String> command = new ArrayList<>();
        command.add(java.toString());
        if (patches != null) command.add(patches.agentArgument());
        if (options.minMemory() > 0) command.add("-Xms" + options.minMemory() + "M");
        if (options.maxMemory() > 0) command.add("-Xmx" + options.maxMemory() + "M");
        List<String> jvm = new ArrayList<>();
        if (!version.hasJvmArguments()) {
            jvm.add("-Djava.library.path=${natives_directory}");
            jvm.add("-Dminecraft.launcher.brand=${launcher_name}");
            jvm.add("-Dminecraft.launcher.version=${launcher_version}");
            jvm.add("-cp");
            jvm.add("${classpath}");
        }
        jvm.addAll(raw(version.arguments("jvm"), features));
        command.addAll(substitute(jvm, values, false));
        if (logging != null) {
            String argument = Nodes.text(version.logging(), "argument");
            if (argument != null) command.add(argument.replace("${path}", logging.toString()));
        }
        command.addAll(options.jvmArguments());
        command.add(mainClass);

        List<String> game = new ArrayList<>();
        String legacy = version.minecraftArguments();
        if (legacy != null && !legacy.isBlank()) game.addAll(Arrays.asList(legacy.strip().split("\\s+")));
        game.addAll(raw(version.arguments("game"), features));
        command.addAll(substitute(game, values, true));
        if (resolution && !version.usesFeature("has_custom_resolution")) {
            command.addAll(List.of("--width", String.valueOf(options.width()), "--height", String.valueOf(options.height())));
        }
        if (server != null && !quickPlay) {
            int colon = server.lastIndexOf(':');
            command.addAll(List.of("--server", server.substring(0, colon), "--port", server.substring(colon + 1)));
        }
        if (legacyTweaker != null) command.addAll(List.of("--tweakClass", LegacyTweaker.NAME));
        command.addAll(options.gameArguments());
        return command;
    }

    /**
     * @param arguments the arguments of a version file
     * @param features  the enabled features of the rules
     * @return the arguments whose rules allow them
     */
    private static List<String> raw(List<JsonNode> arguments, Map<String, Boolean> features) {
        List<String> result = new ArrayList<>();
        for (JsonNode argument : arguments) {
            if (argument.isString()) {
                result.add(argument.stringValue());
            } else if (argument.isObject() && Rules.allowed(argument.get("rules"), features)) {
                JsonNode value = argument.get("value");
                if (value == null) continue;
                if (value.isString()) result.add(value.stringValue());
                else if (value.isArray()) for (JsonNode part : value) if (part.isString()) result.add(part.stringValue());
            }
        }
        return result;
    }

    /**
     * @param arguments the arguments
     * @param values    the values of the placeholders
     * @param game      {@code true} for game arguments, where the option before an argument that is left out goes too
     * @return the arguments with the placeholders filled in, those with unknown placeholders left out
     */
    private static List<String> substitute(List<String> arguments, Map<String, String> values, boolean game) {
        List<String> result = new ArrayList<>();
        for (String argument : arguments) {
            Matcher matcher = PLACEHOLDER.matcher(argument);
            StringBuilder text = new StringBuilder();
            boolean unresolved = false;
            while (matcher.find()) {
                String value = values.get(matcher.group(1));
                if (value == null) unresolved = true;
                matcher.appendReplacement(text, Matcher.quoteReplacement(value == null ? matcher.group() : value));
            }
            matcher.appendTail(text);
            if (unresolved) {
                if (game && !result.isEmpty() && result.getLast().startsWith("--")) result.removeLast();
                continue;
            }
            result.add(text.toString());
        }
        return result;
    }

    /**
     * @param server {@code host}, {@code host:port} or {@code [ipv6]:port}
     * @return the address with an explicit port
     */
    static String serverAddress(String server) {
        if (server.startsWith("[")) {
            int end = server.indexOf(']');
            return end > 0 && server.startsWith(":", end + 1) && server.substring(end + 2).matches("\\d{1,5}") ? server : server + ":" + DEFAULT_PORT;
        }
        int colon = server.lastIndexOf(':');
        if (colon > 0 && server.indexOf(':') == colon && server.substring(colon + 1).matches("\\d{1,5}")) return server;
        return server + ":" + DEFAULT_PORT;
    }
}

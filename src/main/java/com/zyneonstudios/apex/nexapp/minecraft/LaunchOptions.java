package com.zyneonstudios.apex.nexapp.minecraft;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * How a game is started.
 *
 * @param session         the player
 * @param gameDirectory   the directory with saves, mods and options of this game
 * @param minMemory       the initial heap in megabytes, 0 for the Java default
 * @param maxMemory       the maximum heap in megabytes, 0 for the Java default
 * @param width           the window width, 0 for the game default
 * @param height          the window height, 0 for the game default
 * @param javaExecutable  a Java executable to use instead of the managed runtime, or {@code null}
 * @param server          a server address ({@code host} or {@code host:port}) to join directly, or {@code null}
 * @param jvmArguments    additional JVM arguments
 * @param gameArguments   additional game arguments
 * @param launcherName    the launcher name reported to the game
 * @param launcherVersion the launcher version reported to the game
 * @param output          receives every line the game prints, {@code null} to discard the output
 * @param environment     additional environment variables of the game process
 */
public record LaunchOptions(MinecraftSession session, Path gameDirectory, int minMemory, int maxMemory, int width, int height,
                            Path javaExecutable, String server, List<String> jvmArguments, List<String> gameArguments,
                            String launcherName, String launcherVersion, Consumer<String> output,
                            Map<String, String> environment) {

    /**
     * Checks the values.
     *
     * @param session         the player
     * @param gameDirectory   the game directory, made absolute
     * @param minMemory       the initial heap in megabytes
     * @param maxMemory       the maximum heap in megabytes
     * @param width           the window width
     * @param height          the window height
     * @param javaExecutable  a Java executable or {@code null}
     * @param server          a server address or {@code null}
     * @param jvmArguments    additional JVM arguments, {@code null} for none
     * @param gameArguments   additional game arguments, {@code null} for none
     * @param launcherName    the launcher name, {@code null} for {@code NEX App}
     * @param launcherVersion the launcher version, {@code null} for {@code unknown}
     * @param output          the output receiver or {@code null}
     * @param environment     additional environment variables, {@code null} for none
     */
    public LaunchOptions {
        Objects.requireNonNull(session, "session");
        gameDirectory = Objects.requireNonNull(gameDirectory, "gameDirectory").toAbsolutePath().normalize();
        jvmArguments = jvmArguments == null ? List.of() : List.copyOf(jvmArguments);
        gameArguments = gameArguments == null ? List.of() : List.copyOf(gameArguments);
        launcherName = launcherName == null || launcherName.isBlank() ? "NEX App" : launcherName;
        launcherVersion = launcherVersion == null || launcherVersion.isBlank() ? "unknown" : launcherVersion;
        server = server == null || server.isBlank() ? null : server.strip();
        environment = environment == null ? Map.of() : Map.copyOf(environment);
    }

    /**
     * @param session       the player
     * @param gameDirectory the game directory
     * @return a builder with default values
     */
    public static Builder builder(MinecraftSession session, Path gameDirectory) {
        return new Builder(session, gameDirectory);
    }

    /**
     * Builds {@link LaunchOptions} step by step.
     */
    public static final class Builder {

        private final MinecraftSession session;
        private final Path gameDirectory;
        private int minMemory;
        private int maxMemory;
        private int width;
        private int height;
        private Path javaExecutable;
        private String server;
        private final List<String> jvmArguments = new ArrayList<>();
        private final List<String> gameArguments = new ArrayList<>();
        private String launcherName;
        private String launcherVersion;
        private Consumer<String> output;
        private final Map<String, String> environment = new HashMap<>();

        private Builder(MinecraftSession session, Path gameDirectory) {
            this.session = session;
            this.gameDirectory = gameDirectory;
        }

        /**
         * @param minMemory the initial heap in megabytes
         * @param maxMemory the maximum heap in megabytes
         * @return this builder
         */
        public Builder memory(int minMemory, int maxMemory) {
            this.minMemory = Math.max(0, minMemory);
            this.maxMemory = Math.max(0, maxMemory);
            return this;
        }

        /**
         * @param width  the window width
         * @param height the window height
         * @return this builder
         */
        public Builder resolution(int width, int height) {
            this.width = Math.max(0, width);
            this.height = Math.max(0, height);
            return this;
        }

        /**
         * @param javaExecutable a Java executable to use instead of the managed runtime
         * @return this builder
         */
        public Builder java(Path javaExecutable) {
            this.javaExecutable = javaExecutable;
            return this;
        }

        /**
         * @param server a server address to join directly
         * @return this builder
         */
        public Builder server(String server) {
            this.server = server;
            return this;
        }

        /**
         * @param arguments additional JVM arguments
         * @return this builder
         */
        public Builder jvmArguments(List<String> arguments) {
            jvmArguments.addAll(arguments);
            return this;
        }

        /**
         * @param arguments additional game arguments
         * @return this builder
         */
        public Builder gameArguments(List<String> arguments) {
            gameArguments.addAll(arguments);
            return this;
        }

        /**
         * @param name    the launcher name reported to the game
         * @param version the launcher version reported to the game
         * @return this builder
         */
        public Builder launcher(String name, String version) {
            this.launcherName = name;
            this.launcherVersion = version;
            return this;
        }

        /**
         * @param output receives every line the game prints
         * @return this builder
         */
        public Builder output(Consumer<String> output) {
            this.output = output;
            return this;
        }

        /**
         * @return the options
         */
        /**
         * @param variables additional environment variables of the game process
         * @return this builder
         */
        public Builder environment(Map<String, String> variables) {
            environment.putAll(variables);
            return this;
        }

        public LaunchOptions build() {
            return new LaunchOptions(session, gameDirectory, minMemory, maxMemory, width, height, javaExecutable, server,
                    jvmArguments, gameArguments, launcherName, launcherVersion, output, environment);
        }
    }
}

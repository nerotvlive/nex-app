package com.zyneonstudios.apex.nexapp.integrations.zyndex.instance;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.downloads.DownloadManager;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.minecraft.InstallListener;
import com.zyneonstudios.apex.nexapp.minecraft.LaunchOptions;
import com.zyneonstudios.apex.nexapp.minecraft.MinecraftLauncher;
import com.zyneonstudios.apex.nexapp.minecraft.MinecraftSession;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import com.zyneonstudios.apex.nexapp.window.WebviewWindow;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Prepares and starts instances. Preparing installs the Minecraft version, the mod loader and the Java runtime,
 * as one group of the download manager, and is skipped when everything is already there.
 */
public final class InstanceRunner {

    /** What an instance is doing right now. */
    public enum State {

        /** The game is being installed. */
        PREPARING,

        /** The game is running. */
        RUNNING,

        /** The game could not be started or ended with an error. */
        FAILED
    }

    /** The logger of the game starts. */
    private static final Logger LOGGER = Logger.get("Game");

    /** The format of the name of an environment variable. */
    private static final Pattern VARIABLE_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    /** The instances. */
    private final LocalInstances instances;

    /** The default settings of all instances. */
    private final InstanceSettings settings;

    /** The launcher that installs and starts the game. */
    private final MinecraftLauncher launcher;

    /** What the instances are doing, by id. Instances that do nothing are missing. */
    private final Map<String, State> states = new HashMap<>();

    /**
     * @param instances the instances
     * @param settings  the default settings of all instances
     * @param launcher  the launcher that installs and starts the game
     */
    public InstanceRunner(LocalInstances instances, InstanceSettings settings, MinecraftLauncher launcher) {
        this.instances = instances;
        this.settings = settings;
        this.launcher = launcher;
    }

    /**
     * @return a copy of what the instances are doing, by id
     */
    public synchronized Map<String, State> states() {
        return new HashMap<>(states);
    }

    /**
     * @param id the id of an instance
     * @return {@code true} if the instance is being installed or the game is running
     */
    public synchronized boolean isActive(String id) {
        State state = states.get(id);
        return state == State.PREPARING || state == State.RUNNING;
    }

    /**
     * Prepares and starts an instance in the background.
     *
     * @param instance the instance
     * @param session  the player
     * @throws IllegalStateException if the instance is already starting or running
     */
    public void start(LocalInstance instance, MinecraftSession session) {
        String id = instance.id();
        synchronized (this) {
            if (isActive(id)) {
                throw new IllegalStateException("The instance is already starting or running");
            }
            states.put(id, State.PREPARING);
        }
        Thread.ofVirtual().name("instance-" + id).start(() -> run(instance, session));
    }

    /**
     * Installs and starts the game, runs on its own thread.
     *
     * @param instance the instance
     * @param session  the player
     */
    private void run(LocalInstance instance, MinecraftSession session) {
        String id = instance.id();
        try {
            String versionId = prepare(instance);
            launch(instance, versionId, session);
        } catch (DownloadManager.Cancelled e) {
            LOGGER.info("Preparing instance " + id + " was cancelled");
            setState(id, null);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not start instance " + id + ": " + e.getMessage());
            setState(id, State.FAILED);
        }
    }

    /**
     * Installs the Minecraft version, the mod loader and the Java runtime, unless the instance started with them
     * before and they are still there.
     *
     * @param instance the instance
     * @return the id of the game version to start
     * @throws IOException if something can't be installed or the download group is cancelled
     */
    private String prepare(LocalInstance instance) throws IOException {
        String known = instance.installedVersion();
        if (known != null && launcher.isReady(known)) {
            return known;
        }

        DownloadManager.Job job = DownloadManager.INSTANCE.enqueue("minecraft", label(instance));
        InstallListener listener = new InstallListener() {

            @Override
            public void onProgress(long done, long total) {
                job.progress(done, total);
            }
        };
        String versionId = job.execute(() -> {
            String installed = launcher.install(instance.target(), listener);
            launcher.ensureJava(installed, listener);
            return installed;
        });
        instances.setInstalledVersion(instance.id(), versionId);
        return versionId;
    }

    /**
     * Starts the game with the settings of the instance and watches it until it ends.
     *
     * @param instance  the instance
     * @param versionId the id of the game version to start
     * @param session   the player
     * @throws IOException if the game can't be started
     */
    private void launch(LocalInstance instance, String versionId, MinecraftSession session) throws IOException {
        String id = instance.id();
        ObjectNode values = settings.effective(instance.settings());

        LaunchOptions.Builder builder = LaunchOptions.builder(session, instance.directory())
                .memory(0, values.path("memory").asInt(0))
                .resolution(values.path("width").asInt(0), values.path("height").asInt(0))
                .jvmArguments(split(values.path("jvmArguments").asString("")))
                .environment(environment(values.path("environmentArguments").asString("")))
                .launcher("NEX App", Main.getNEXApp().getVersion())
                .output(line -> LOGGER.debug("[" + id + "] " + line));
        if (values.path("fullscreen").asBoolean(false)) {
            builder.gameArguments(List.of("--fullscreen"));
        }

        Process process = launcher.launch(versionId, builder.build());
        instances.markPlayed(id);
        setState(id, State.RUNNING);

        if (values.path("minimizeOnStart").asBoolean(false)) {
            WebviewWindow window = Main.getNEXApp().getWindow();
            if (window != null) {
                window.minimize();
            }
        }

        boolean restore = values.path("restoreOnExit").asBoolean(false);
        process.onExit().thenRun(() -> {
            int exitCode = process.exitValue();
            LOGGER.info("Instance " + id + " ended with exit code " + exitCode);
            if (exitCode == 0) {
                setState(id, null);
            } else {
                setState(id, State.FAILED);
            }
            if (restore) {
                WebviewWindow window = Main.getNEXApp().getWindow();
                if (window != null) {
                    window.unminimize();
                }
            }
        });
    }

    /**
     * @param id    the id of an instance
     * @param state the new state, {@code null} when the instance does nothing
     */
    private synchronized void setState(String id, State state) {
        if (state == null) {
            states.remove(id);
        } else {
            states.put(id, state);
        }
    }

    /**
     * @param instance an instance
     * @return the text shown in the download manager, the version and the mod loader
     */
    static String label(LocalInstance instance) {
        ModLoader loader = instance.loader();
        String version = instance.minecraftVersion();
        return switch (loader) {
            case VANILLA -> version;
            case FABRIC -> version + " Fabric";
            case QUILT -> version + " Quilt";
            case FORGE -> version + " Forge";
            case NEOFORGE -> version + " NeoForge";
        };
    }

    /**
     * Splits arguments at spaces. Text in double quotes stays together.
     *
     * @param text the arguments as the user typed them
     * @return the single arguments
     */
    static List<String> split(String text) {
        List<String> arguments = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        boolean started = false;

        for (int i = 0; i < text.length(); i++) {
            char character = text.charAt(i);
            if (character == '"') {
                quoted = !quoted;
                started = true;
            } else if (Character.isWhitespace(character) && !quoted) {
                if (started) {
                    arguments.add(current.toString());
                    current.setLength(0);
                    started = false;
                }
            } else {
                current.append(character);
                started = true;
            }
        }
        if (started) {
            arguments.add(current.toString());
        }
        return arguments;
    }

    /**
     * @param text environment variables as {@code NAME=value}, separated by spaces
     * @return the variables, entries without a valid name are left out
     */
    static Map<String, String> environment(String text) {
        Map<String, String> variables = new HashMap<>();
        for (String argument : split(text)) {
            int separator = argument.indexOf('=');
            if (separator < 1) {
                continue;
            }
            String name = argument.substring(0, separator);
            if (VARIABLE_NAME.matcher(name).matches()) {
                variables.put(name, argument.substring(separator + 1));
            }
        }
        return variables;
    }
}

package com.zyneonstudios.apex.nexapp.integrations.zyndex.instance;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.downloads.DownloadManager;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.minecraft.GameTarget;
import com.zyneonstudios.apex.nexapp.minecraft.InstallListener;
import com.zyneonstudios.apex.nexapp.minecraft.LaunchOptions;
import com.zyneonstudios.apex.nexapp.minecraft.MinecraftLauncher;
import com.zyneonstudios.apex.nexapp.minecraft.MinecraftSession;
import com.zyneonstudios.apex.nexapp.minecraft.ModLoader;
import com.zyneonstudios.apex.nexapp.utils.Json;
import com.zyneonstudios.apex.nexapp.window.WebviewWindow;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Prepares, starts and stops instances. Preparing installs the Minecraft version, the mod loader and the Java runtime,
 * as one group of the download manager, and is skipped when everything is already there. An instance can run more
 * than once; it counts as running while one of its games runs.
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

    /** How long a stopped game may take to quit before it is killed, in seconds. */
    private static final long STOP_TIMEOUT_SECONDS = 10;

    /** How long a restart waits for the old game to quit, in seconds. */
    private static final long RESTART_TIMEOUT_SECONDS = 30;

    /** What the instances are doing, by id. Instances that do nothing are missing. */
    private final Map<String, State> states = new HashMap<>();

    /**
     * The running games of the instances by id, each by its number. An instance can run more than once; a new game
     * gets the lowest free number starting at 1.
     */
    private final Map<String, TreeMap<Integer, Process>> processes = new HashMap<>();

    /** The games the user stopped, their ending isn't a failure. */
    private final Set<Process> stopping = new HashSet<>();

    /** The console output of the games. */
    private final GameLogs logs = new GameLogs();

    /** Why the last start or game failed, by instance id. */
    private final Map<String, GameProblem> problems = new HashMap<>();

    /** How far a crash report may be older than the start of its game, in milliseconds. */
    private static final long CRASH_REPORT_SLACK = 5_000;

    /**
     * Learns when games start and end, for example to show them in Discord.
     */
    public interface GameListener {

        /**
         * @param instance the instance whose game started
         */
        void started(LocalInstance instance);

        /**
         * @param id the id of the instance whose last game ended
         */
        void ended(String id);
    }

    /** Learns when games start and end, {@code null} for nobody. */
    private volatile GameListener gameListener;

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
     * @param listener learns when games start and end, {@code null} for nobody
     */
    public void setGameListener(GameListener listener) {
        gameListener = listener;
    }

    /**
     * @return the console output of the games
     */
    public GameLogs logs() {
        return logs;
    }

    /**
     * @param id the id of an instance
     * @return why its last start or game failed, {@code null} if nothing failed since then
     */
    public synchronized GameProblem problem(String id) {
        return problems.get(id);
    }

    /**
     * Forgets the failure of an instance after the user saw it.
     *
     * @param id the id of an instance
     */
    public synchronized void dismissProblem(String id) {
        problems.remove(id);
    }

    /**
     * Remembers why a start or game failed and logs it as an error, so it also shows up in the notifications.
     *
     * @param id      the id of the instance
     * @param problem what failed
     */
    private void fail(String id, GameProblem problem) {
        synchronized (this) {
            problems.put(id, problem);
        }
        LocalInstance instance = instances.get(id);
        String name = instance == null ? id : instance.name();
        String text = switch (problem.kind()) {
            case "crash" -> name + " crashed" + (problem.exitCode() == null ? "" : " (exit code " + problem.exitCode() + ")")
                    + (problem.crashReport() == null ? "" : ", see " + problem.crashReport());
            case "prepare" -> name + " couldn't be installed: " + problem.message();
            case "install" -> name + " couldn't be repaired: " + problem.message();
            default -> name + " didn't start: " + problem.message();
        };
        LOGGER.error(text);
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
     * @param id the id of an instance
     * @return {@code true} if a game of the instance is running
     */
    public synchronized boolean isRunning(String id) {
        TreeMap<Integer, Process> running = processes.get(id);
        return running != null && !running.isEmpty();
    }

    /**
     * @return the numbers of the running games by instance id, ascending; instances without a running game are
     * missing
     */
    public synchronized Map<String, List<Integer>> games() {
        Map<String, List<Integer>> games = new HashMap<>();
        processes.forEach((id, running) -> games.put(id, new ArrayList<>(running.keySet())));
        return games;
    }

    /**
     * Prepares and starts an instance in the background.
     *
     * @param instance        the instance
     * @param session         the player
     * @param defaultSettings {@code true} to start with the default settings instead of the ones of the instance
     * @throws IllegalStateException if the instance is already starting or running
     */
    public void start(LocalInstance instance, MinecraftSession session, boolean defaultSettings) {
        start(instance, session, defaultSettings, Join.NONE);
    }

    /**
     * Prepares and starts an instance in the background and lets the game join a world or a server right away.
     *
     * @param instance        the instance
     * @param session         the player
     * @param defaultSettings {@code true} to start with the default settings instead of the ones of the instance
     * @param join            the world or server to join
     * @throws IllegalStateException if the instance is already starting or running
     */
    public void start(LocalInstance instance, MinecraftSession session, boolean defaultSettings, Join join) {
        String id = instance.id();
        synchronized (this) {
            if (isActive(id)) {
                throw new IllegalStateException("The instance is already starting or running");
            }
            states.put(id, State.PREPARING);
        }
        Thread.ofVirtual().name("instance-" + id).start(() -> run(instance, session, defaultSettings, join));
    }

    /**
     * Installs the game of an instance again in the background: already downloaded files are checked and broken or
     * missing ones are downloaded again.
     *
     * @param instance the instance
     * @throws IllegalStateException if the instance is starting or running
     */
    public void reinstall(LocalInstance instance) {
        String id = instance.id();
        synchronized (this) {
            if (isActive(id)) {
                throw new IllegalStateException("The instance is starting or running");
            }
            states.put(id, State.PREPARING);
        }
        instances.setInstalledVersion(id, null);
        LocalInstance fresh = instances.get(id);
        Thread.ofVirtual().name("instance-" + id).start(() -> {
            try {
                prepare(fresh == null ? instance : fresh);
                endStart(id, null);
            } catch (DownloadManager.Cancelled e) {
                endStart(id, null);
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("Could not install instance " + id + " again: " + e.getMessage());
                fail(id, new GameProblem("install", e.getMessage(), null, null, null, System.currentTimeMillis()));
                endStart(id, State.FAILED);
            }
        });
    }

    /**
     * Starts one more game of a running instance in the background, the running ones keep running.
     *
     * @param instance        the instance
     * @param session         the player
     * @param defaultSettings {@code true} to start with the default settings instead of the ones of the instance
     * @throws IllegalStateException if no game of the instance is running
     */
    public void startAgain(LocalInstance instance, MinecraftSession session, boolean defaultSettings) {
        String id = instance.id();
        if (!isRunning(id)) {
            throw new IllegalStateException("The instance is not running");
        }
        Thread.ofVirtual().name("instance-" + id).start(() -> run(instance, session, defaultSettings, Join.NONE));
    }

    /**
     * Stops all games of an instance, then starts it again in the background. Starts it right away if it doesn't run.
     *
     * @param instance        the instance
     * @param session         the player
     * @param defaultSettings {@code true} to start with the default settings instead of the ones of the instance
     * @throws IllegalStateException if the instance is being installed
     */
    public void restart(LocalInstance instance, MinecraftSession session, boolean defaultSettings) {
        String id = instance.id();
        synchronized (this) {
            if (states.get(id) == State.PREPARING) {
                throw new IllegalStateException("The instance is being installed");
            }
            if (!isRunning(id)) {
                states.put(id, State.PREPARING);
                Thread.ofVirtual().name("instance-" + id).start(() -> run(instance, session, defaultSettings, Join.NONE));
                return;
            }
        }
        stop(id);
        Thread.ofVirtual().name("instance-" + id).start(() -> {
            if (!awaitStopped(id)) {
                LOGGER.warn("Instance " + id + " did not quit, it is not started again");
                return;
            }
            synchronized (this) {
                if (isActive(id)) {
                    return;
                }
                states.put(id, State.PREPARING);
            }
            run(instance, session, defaultSettings, Join.NONE);
        });
    }

    /**
     * Stops all running games of an instance. They get {@value #STOP_TIMEOUT_SECONDS} seconds to quit, then they
     * are killed.
     *
     * @param id the id of the instance
     * @return {@code true} if a game was running
     */
    public boolean stop(String id) {
        return stop(id, null);
    }

    /**
     * Stops one or all running games of an instance. They get {@value #STOP_TIMEOUT_SECONDS} seconds to quit, then
     * they are killed.
     *
     * @param id   the id of the instance
     * @param game the number of the game, {@code null} for all games
     * @return {@code true} if a matching game was running
     */
    public boolean stop(String id, Integer game) {
        List<Process> running = new ArrayList<>();
        synchronized (this) {
            TreeMap<Integer, Process> games = processes.get(id);
            if (games == null) {
                return false;
            }
            if (game == null) {
                running.addAll(games.values());
            } else if (games.containsKey(game)) {
                running.add(games.get(game));
            }
            if (running.isEmpty()) {
                return false;
            }
            stopping.addAll(running);
        }
        LOGGER.info("Stopping instance " + id + (game == null ? "" : " #" + game));
        for (Process process : running) {
            process.descendants().forEach(ProcessHandle::destroy);
            process.destroy();
            process.onExit()
                    .completeOnTimeout(null, STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .thenRun(() -> {
                        if (process.isAlive()) {
                            process.descendants().forEach(ProcessHandle::destroyForcibly);
                            process.destroyForcibly();
                        }
                    });
        }
        return true;
    }

    /**
     * Waits until no game of an instance runs any more.
     *
     * @param id the id of the instance
     * @return {@code true} if the games quit within {@value #RESTART_TIMEOUT_SECONDS} seconds
     */
    private synchronized boolean awaitStopped(String id) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(RESTART_TIMEOUT_SECONDS);
        try {
            while (isRunning(id)) {
                long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                if (remaining <= 0) {
                    return false;
                }
                wait(remaining);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        return true;
    }

    /**
     * Installs and starts the game, runs on its own thread. If other games of the instance run, a failure only ends
     * this start and the instance stays running.
     *
     * @param instance        the instance
     * @param session         the player
     * @param defaultSettings {@code true} to start with the default settings instead of the ones of the instance
     * @param join            the world or server to join
     */
    private void run(LocalInstance instance, MinecraftSession session, boolean defaultSettings, Join join) {
        String id = instance.id();
        dismissProblem(id);
        String versionId;
        try {
            versionId = prepare(instance);
        } catch (DownloadManager.Cancelled e) {
            LOGGER.info("Preparing instance " + id + " was cancelled");
            endStart(id, null);
            return;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not prepare instance " + id + ": " + e.getMessage());
            fail(id, new GameProblem("prepare", e.getMessage(), null, null, null, System.currentTimeMillis()));
            endStart(id, State.FAILED);
            return;
        }
        try {
            launch(instance, versionId, session, defaultSettings, join);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not start instance " + id + ": " + e.getMessage());
            fail(id, new GameProblem("launch", e.getMessage(), null, null, null, System.currentTimeMillis()));
            endStart(id, State.FAILED);
        }
    }

    /**
     * Sets the state after a start that didn't lead to a game, unless another game of the instance runs.
     *
     * @param id    the id of the instance
     * @param state the new state, {@code null} when the instance does nothing
     */
    private synchronized void endStart(String id, State state) {
        if (isRunning(id)) {
            return;
        }
        setState(id, state);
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
        GameTarget target = pinLoaderVersion(instance);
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
            String installed = launcher.install(target, listener);
            launcher.ensureJava(installed, listener);
            return installed;
        });
        instances.setInstalledVersion(instance.id(), versionId);
        return versionId;
    }

    /**
     * Stores the recommended loader version in an instance that has none yet (created offline or by an older
     * version), so it keeps that version instead of following newer recommendations.
     *
     * @param instance the instance
     * @return the target to install, with the stored loader version if one could be looked up
     */
    private GameTarget pinLoaderVersion(LocalInstance instance) {
        GameTarget target = instance.target();
        if (target.loader() == ModLoader.VANILLA || target.loaderVersion() != null) {
            return target;
        }
        try {
            String version = launcher.recommendedLoaderVersion(target.loader(), target.minecraftVersion());
            if (version == null) {
                return target;
            }
            instances.setLoaderVersion(instance.id(), version);
            return new GameTarget(target.minecraftVersion(), target.loader(), version);
        } catch (IOException e) {
            LOGGER.warn("Couldn't look up the recommended " + target.loader() + " version: " + e.getMessage());
            return target;
        }
    }

    /**
     * Starts the game with the settings of the instance and watches it until it ends.
     *
     * @param instance        the instance
     * @param versionId       the id of the game version to start
     * @param session         the player
     * @param defaultSettings {@code true} to use the default settings instead of the ones of the instance
     * @param join            the world or server to join
     * @throws IOException if the game can't be started
     */
    private void launch(LocalInstance instance, String versionId, MinecraftSession session, boolean defaultSettings, Join join)
            throws IOException {
        String id = instance.id();
        ObjectNode values = settings.effective(defaultSettings ? Json.object() : instance.settings());
        String logSession = logs.open(id);
        long started = System.currentTimeMillis();

        LaunchOptions.Builder builder = LaunchOptions.builder(session, instance.directory())
                .memory(0, values.path("memory").asInt(0))
                .resolution(values.path("width").asInt(0), values.path("height").asInt(0))
                .jvmArguments(split(values.path("jvmArguments").asString("")))
                .environment(environment(values.path("environmentArguments").asString("")))
                .launcher("NEX App", Main.getNEXApp().getVersion())
                .output(line -> logs.add(id, logSession, line));
        if (values.path("fullscreen").asBoolean(false)) {
            builder.gameArguments(List.of("--fullscreen"));
        }
        if (join.server() != null) {
            builder.server(join.server());
        } else if (join.world() != null) {
            builder.gameArguments(List.of("--quickPlaySingleplayer", join.world()));
        }

        Process process;
        try {
            process = launcher.launch(versionId, builder.build());
        } catch (IOException | RuntimeException e) {
            logs.close(id, logSession, null);
            throw e;
        }
        synchronized (this) {
            TreeMap<Integer, Process> games = processes.computeIfAbsent(id, _ -> new TreeMap<>());
            int number = 1;
            while (games.containsKey(number)) {
                number++;
            }
            games.put(number, process);
            logs.numbered(id, logSession, number);
            setState(id, State.RUNNING);
        }
        instances.markPlayed(id);
        GameListener listener = gameListener;
        if (listener != null) listener.started(instance);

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
            logs.close(id, logSession, exitCode);
            boolean failed = ended(id, process, exitCode);
            GameListener ending = gameListener;
            if (ending != null && !isRunning(id)) ending.ended(id);
            if (failed) {
                fail(id, new GameProblem("crash", null, exitCode, crashReport(instance.directory(), started), logSession,
                        System.currentTimeMillis()));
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
     * Forgets a game that ended, its number is free again. When it was the last game of the instance, the state
     * follows its exit code, unless the user stopped it. Wakes up a waiting restart.
     *
     * @param id       the id of the instance
     * @param process  the game that ended
     * @param exitCode its exit code
     * @return {@code true} if the game failed: it ended with an error and the user didn't stop it
     */
    private synchronized boolean ended(String id, Process process, int exitCode) {
        TreeMap<Integer, Process> running = processes.get(id);
        if (running != null) {
            running.values().remove(process);
            if (running.isEmpty()) {
                processes.remove(id);
            }
        }
        boolean stopped = stopping.remove(process);
        if (!isRunning(id)) {
            if (stopped || exitCode == 0) {
                setState(id, null);
            } else {
                setState(id, State.FAILED);
            }
        }
        notifyAll();
        return !stopped && exitCode != 0;
    }

    /**
     * @param directory the game directory
     * @param started   when the game started in milliseconds
     * @return the newest crash report or JVM error file the game wrote, {@code null} if there is none
     */
    static String crashReport(Path directory, long started) {
        String newest = null;
        long newestTime = started - CRASH_REPORT_SLACK;
        List<Path> candidates = new ArrayList<>();
        try (DirectoryStream<Path> reports = Files.newDirectoryStream(directory.resolve("crash-reports"), "*.txt")) {
            reports.forEach(candidates::add);
        } catch (IOException e) {
            LOGGER.debug("No crash reports in " + directory);
        }
        try (DirectoryStream<Path> errors = Files.newDirectoryStream(directory, "hs_err_pid*.log")) {
            errors.forEach(candidates::add);
        } catch (IOException e) {
            LOGGER.debug("No JVM error files in " + directory);
        }
        for (Path candidate : candidates) {
            try {
                long time = Files.getLastModifiedTime(candidate).toMillis();
                if (time >= newestTime) {
                    newestTime = time;
                    newest = directory.relativize(candidate).toString().replace('\\', '/');
                }
            } catch (IOException e) {
                LOGGER.debug("Couldn't read the time of " + candidate);
            }
        }
        return newest;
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

    /**
     * What a game joins right after it started.
     *
     * @param world  the folder of a world in {@code saves} to open, {@code null} for none
     * @param server the address of a server to join, {@code null} for none; wins over the world
     */
    public record Join(String world, String server) {

        /** Joins nothing, the game shows its title screen. */
        public static final Join NONE = new Join(null, null);
    }
}

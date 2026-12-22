package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.integrations.imports.LauncherImporter;
import com.zyneonstudios.apex.nexapp.integrations.imports.LauncherImports;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.ipc.IpcRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import com.zyneonstudios.apex.nexapp.utils.Json;
import tools.jackson.core.JacksonException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Takes the instances of the NEX App 3 over by itself: a while after the start every instance that wasn't taken over
 * yet is copied (one that fails is tried again on the next start), linked to its NEX or Modrinth pack where possible. The library then asks whether the old folders shall be
 * deleted ({@code imports.nexApp3}, {@code imports.nexApp3Cleanup}). An instance is only taken over once, also if the
 * user deletes it again.
 */
final class NexApp3Commands {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("NexApp3Import");

    /** How long after the start the import begins, in milliseconds. */
    private static final long DELAY = 5_000;

    /**
     * An imported instance whose old folder may be deleted.
     *
     * @param folder   the game directory in the NEX App 3
     * @param instance the new instance
     * @param name     the name of the instance
     */
    record Imported(String folder, String instance, String name) {
    }

    /**
     * What is kept in {@code <app>/data/nexApp3Import.json}.
     *
     * @param tried   the game directories that were taken over
     * @param pending the imports whose old folders the user wasn't asked about yet
     */
    record State(List<String> tried, List<Imported> pending) {
    }

    /**
     * What the library shows.
     *
     * @param running {@code true} while instances are taken over
     * @param pending the imports whose old folders the user wasn't asked about yet
     */
    record Status(boolean running, List<Imported> pending) {
    }

    /**
     * What deleting the old folders did.
     *
     * @param deleted the deleted folders
     * @param failed  the folders that couldn't be deleted
     */
    record Cleanup(List<String> deleted, List<String> failed) {
    }

    /** {@code true} while instances are taken over. */
    private static volatile boolean running;

    /**
     * Only static methods.
     */
    private NexApp3Commands() {
    }

    /**
     * Registers the commands and starts the import in the background.
     *
     * @param router the router
     */
    static void register(IpcRouter router) {
        router.register("imports.nexApp3", _ -> status());
        router.register("imports.nexApp3Cleanup", NexApp3Commands::cleanup);
        running = true;
        Thread.ofVirtual().name("nex-app-3-import").start(NexApp3Commands::importInBackground);
    }

    /**
     * @return the file the state is kept in
     */
    private static Path file() {
        return Main.getAppDirectory().resolve("data").resolve("nexApp3Import.json");
    }

    /**
     * @return the state, empty if there is none or it is broken
     */
    private static synchronized State read() {
        Path file = file();
        if (Files.isRegularFile(file)) {
            try {
                State state = Json.mapper().readValue(file.toFile(), State.class);
                if (state != null) {
                    return new State(state.tried() == null ? List.of() : state.tried(), state.pending() == null ? List.of() : state.pending());
                }
            } catch (JacksonException e) {
                LOGGER.warn("The NEX App 3 import state is broken: " + e.getMessage());
            }
        }
        return new State(List.of(), List.of());
    }

    /**
     * @param state the state to keep
     */
    private static synchronized void write(State state) {
        Path file = file();
        try {
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Json.mapper().writeValue(temporary.toFile(), state);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | JacksonException e) {
            LOGGER.warn("The NEX App 3 import state couldn't be saved: " + e.getMessage());
        }
    }

    /**
     * Copies every instance of the NEX App 3 that wasn't tried yet.
     */
    private static void importInBackground() {
        try {
            Thread.sleep(DELAY);
            LauncherImports.Launcher launcher = LauncherImports.nexApp3(folder -> PackCommands.registry().imported(folder));
            if (launcher == null) return;
            LauncherImporter importer = PackCommands.importer();
            for (LauncherImports.Found found : launcher.instances()) {
                State state = read();
                if (state.tried().contains(found.folder())) continue;
                List<Imported> pending = new ArrayList<>(state.pending());
                if (found.imported() == null) {
                    if (found.minecraft() == null) {
                        LOGGER.warn("The NEX App 3 instance " + found.name() + " names no Minecraft version, it is tried again on the next start");
                        continue;
                    }
                    try {
                        LocalInstance instance = importer.importInstance(found, launcher.folder(), LauncherImporter.Mode.COPY);
                        pending.add(new Imported(found.folder(), instance.id(), found.name()));
                    } catch (IOException | RuntimeException e) {
                        LOGGER.warn("The NEX App 3 instance " + found.name() + " couldn't be taken over, it is tried again on the next start: " + e.getMessage());
                        continue;
                    }
                }
                Set<String> tried = new LinkedHashSet<>(state.tried());
                tried.add(found.folder());
                write(new State(List.copyOf(tried), pending));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            LOGGER.warn("The NEX App 3 import stopped: " + e.getMessage());
        } finally {
            running = false;
        }
    }

    /**
     * @return whether instances are taken over and the imports the user wasn't asked about yet; imports whose
     * instance was deleted meanwhile are left out
     */
    private static Status status() {
        List<Imported> pending = new ArrayList<>();
        for (Imported imported : read().pending()) {
            if (Main.getNEXApp().getInstances().get(imported.instance()) != null) pending.add(imported);
        }
        return new Status(running, pending);
    }

    /**
     * Answers the question about the old folders.
     *
     * @param request the payload contains {@code delete}, {@code true} to delete the old folders of the imports the
     *                user was asked about, {@code false} to keep them
     * @return what was deleted
     */
    private static Cleanup cleanup(IpcRequest request) {
        State state = read();
        List<String> deleted = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        if (request.bool("delete", false)) {
            Path home = Path.of(System.getProperty("user.home"));
            LauncherImports.Launcher launcher = LauncherImports.nexApp3(_ -> null);
            Path root = launcher == null ? null : Path.of(launcher.folder()).toAbsolutePath().normalize();
            for (Imported imported : state.pending()) {
                Path folder = Path.of(imported.folder()).toAbsolutePath().normalize();
                boolean safe = root != null && folder.getParent() != null && folder.getParent().equals(root) && !folder.equals(home)
                        && Files.isRegularFile(folder.resolve(LauncherImports.NEX_APP_3_INSTANCE), LinkOption.NOFOLLOW_LINKS)
                        && Main.getNEXApp().getInstances().get(imported.instance()) != null;
                if (!safe) {
                    failed.add(imported.folder());
                    continue;
                }
                try {
                    deleteTree(folder);
                    deleted.add(imported.folder());
                } catch (IOException e) {
                    LOGGER.warn("The old folder of " + imported.name() + " couldn't be deleted: " + e.getMessage());
                    failed.add(imported.folder());
                }
            }
        }
        write(new State(state.tried(), List.of()));
        return new Cleanup(deleted, failed);
    }

    /**
     * @param folder a folder
     * @throws IOException if something can't be deleted
     */
    private static void deleteTree(Path folder) throws IOException {
        try (Stream<Path> entries = Files.walk(folder)) {
            for (Path entry : entries.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(entry);
            }
        }
    }
}

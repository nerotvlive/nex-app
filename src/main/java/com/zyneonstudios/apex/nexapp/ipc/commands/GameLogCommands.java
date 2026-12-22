package com.zyneonstudios.apex.nexapp.ipc.commands;

import com.zyneonstudios.apex.nexapp.Main;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.GameLogs;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.GameProblem;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.InstanceRunner;
import com.zyneonstudios.apex.nexapp.integrations.zyndex.instance.LocalInstance;
import com.zyneonstudios.apex.nexapp.ipc.IpcException;
import com.zyneonstudios.apex.nexapp.ipc.IpcRequest;
import com.zyneonstudios.apex.nexapp.ipc.IpcRouter;
import com.zyneonstudios.apex.nexapp.logging.Logger;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * The commands of the game output and failures of instances: {@code instances.problem}, {@code instances.dismissProblem},
 * {@code gameLogs.sessions}, {@code gameLogs.read}, {@code gameLogs.forget}, {@code gameLogs.files} and
 * {@code gameLogs.file}. Every command takes the instance {@code id}.
 */
final class GameLogCommands {

    /** The logger. */
    private static final Logger LOGGER = Logger.get("GameLogs");

    /** The folders of the game directory whose files can be read. */
    private static final List<String> FOLDERS = List.of("logs", "crash-reports");

    /** The names of readable files: logs, compressed logs, crash reports and JVM error files. */
    private static final Pattern FILE_NAME = Pattern.compile("[A-Za-z0-9 ._()+-]+\\.(log|log\\.gz|txt)");

    /** The most text one read returns; larger files return their end. */
    private static final int MAX_TEXT = 8 * 1024 * 1024;

    /** The most files listed per folder. */
    private static final int MAX_FILES = 500;

    /**
     * A log file of an instance.
     *
     * @param path     the path in the game directory with {@code /}
     * @param folder   {@code logs}, {@code crash-reports} or empty for the game directory
     * @param name     the file name
     * @param size     the size on disk in bytes
     * @param modified when it was changed in milliseconds
     */
    record LogFile(String path, String folder, String name, long size, long modified) {
    }

    /**
     * The text of a log file.
     *
     * @param text      the text
     * @param truncated {@code true} if only the end of the file is returned
     */
    record LogText(String text, boolean truncated) {
    }

    /**
     * Not to be instantiated.
     */
    private GameLogCommands() {
    }

    /**
     * @param router the router to register the commands at
     */
    static void register(IpcRouter router) {
        router.register("instances.problem", request -> runner().problem(instance(request).id()));
        router.register("instances.dismissProblem", GameLogCommands::dismissProblem);
        router.register("gameLogs.sessions", request -> runner().logs().sessions(instance(request).id()));
        router.register("gameLogs.read", GameLogCommands::read);
        router.register("gameLogs.forget", GameLogCommands::forget);
        router.register("gameLogs.files", GameLogCommands::files);
        router.register("gameLogs.file", GameLogCommands::file);
    }

    /**
     * @return the runner of the games
     */
    private static InstanceRunner runner() {
        return Main.getNEXApp().getInstanceRunner();
    }

    /**
     * @param request the payload contains the instance {@code id}
     * @return the instance
     * @throws IpcException with status {@code 404} if it doesn't exist
     */
    private static LocalInstance instance(IpcRequest request) {
        LocalInstance instance = Main.getNEXApp().getInstances().get(request.string("id"));
        if (instance == null) throw IpcException.notFound("Instance not found");
        return instance;
    }

    /**
     * @param request the payload contains the instance {@code id}
     * @return {@code null}
     */
    private static GameProblem dismissProblem(IpcRequest request) {
        runner().dismissProblem(instance(request).id());
        return null;
    }

    /**
     * @param request the payload contains the instance {@code id}, the {@code session} and {@code after}, the number of
     *                the first wanted line
     * @return the lines
     * @throws IpcException with status {@code 404} if the session is gone
     */
    private static GameLogs.Chunk read(IpcRequest request) {
        JsonNode after = request.field("after");
        GameLogs.Chunk chunk = runner().logs().read(instance(request).id(), String.valueOf(request.string("session")),
                after == null ? 0 : Math.max(0, after.asLong(0)));
        if (chunk == null) throw IpcException.notFound("Session not found");
        return chunk;
    }

    /**
     * @param request the payload contains the instance {@code id} and the {@code session} of an ended game
     * @return {@code null}
     */
    private static GameLogs.Chunk forget(IpcRequest request) {
        runner().logs().remove(instance(request).id(), String.valueOf(request.string("session")));
        return null;
    }

    /**
     * @param request the payload contains the instance {@code id}
     * @return the log files, crash reports and JVM error files of the instance, newest first
     */
    private static List<LogFile> files(IpcRequest request) {
        Path directory = instance(request).directory();
        List<LogFile> files = new ArrayList<>();
        for (String folder : FOLDERS) {
            collect(directory, folder, directory.resolve(folder), "*", files);
        }
        collect(directory, "", directory, "hs_err_pid*.log", files);
        files.sort(Comparator.comparingLong(LogFile::modified).reversed());
        return files;
    }

    /**
     * @param directory the game directory
     * @param folder    the folder name for the list
     * @param path      the folder
     * @param glob      the files to take
     * @param files     receives the files
     */
    private static void collect(Path directory, String folder, Path path, String glob, List<LogFile> files) {
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) return;
        int count = 0;
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(path, glob)) {
            for (Path entry : entries) {
                String name = entry.getFileName().toString();
                if (!Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS) || !FILE_NAME.matcher(name).matches()) continue;
                if (++count > MAX_FILES) break;
                files.add(new LogFile(directory.relativize(entry).toString().replace('\\', '/'), folder, name, Files.size(entry),
                        Files.getLastModifiedTime(entry).toMillis()));
            }
        } catch (IOException e) {
            LOGGER.debug("Couldn't list " + path + ": " + e.getMessage());
        }
    }

    /**
     * Reads a log file; compressed logs are unpacked.
     *
     * @param request the payload contains the instance {@code id} and the {@code path} as {@code gameLogs.files} lists it
     * @return the text, the end of it for very large files
     * @throws IpcException with status {@code 404} if the file isn't a log file of the instance
     */
    private static LogText file(IpcRequest request) {
        Path directory = instance(request).directory().toAbsolutePath().normalize();
        String path = String.valueOf(request.string("path"));
        Path file = directory.resolve(path).normalize();
        String folder = file.getParent() == null ? "" : directory.relativize(file.getParent()).toString();
        boolean allowed = file.startsWith(directory) && FILE_NAME.matcher(file.getFileName().toString()).matches()
                && (FOLDERS.contains(folder) || (folder.isEmpty() && file.getFileName().toString().startsWith("hs_err_pid")));
        if (!allowed || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw IpcException.notFound("No such log file");
        try (InputStream raw = Files.newInputStream(file);
             InputStream input = file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".gz") ? new GZIPInputStream(raw) : raw) {
            return tail(input);
        } catch (IOException e) {
            LOGGER.warn("Couldn't read the log " + file.getFileName() + ": " + e.getMessage());
            throw IpcException.internal("The log couldn't be read");
        }
    }

    /**
     * @param input a stream of text
     * @return its text, only the last {@link #MAX_TEXT} bytes if it is longer
     * @throws IOException if it can't be read
     */
    private static LogText tail(InputStream input) throws IOException {
        byte[] ring = new byte[MAX_TEXT];
        long total = 0;
        byte[] buffer = new byte[64 * 1024];
        int read;
        while ((read = input.read(buffer)) != -1) {
            int offset = 0;
            while (offset < read) {
                int position = (int) ((total + offset) % MAX_TEXT);
                int length = Math.min(read - offset, MAX_TEXT - position);
                System.arraycopy(buffer, offset, ring, position, length);
                offset += length;
            }
            total += read;
        }
        if (total <= MAX_TEXT) return new LogText(new String(ring, 0, (int) total, StandardCharsets.UTF_8), false);
        int start = (int) (total % MAX_TEXT);
        byte[] ordered = new byte[MAX_TEXT];
        System.arraycopy(ring, start, ordered, 0, MAX_TEXT - start);
        System.arraycopy(ring, 0, ordered, MAX_TEXT - start, start);
        String text = new String(ordered, StandardCharsets.UTF_8);
        int firstLine = text.indexOf('\n');
        return new LogText(firstLine >= 0 ? text.substring(firstLine + 1) : text, true);
    }
}

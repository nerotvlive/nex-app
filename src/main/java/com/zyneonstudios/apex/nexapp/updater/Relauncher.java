package com.zyneonstudios.apex.nexapp.updater;

import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;

/**
 * Starts NEX App again after it quit. A small script waits until the old process is gone, so the new one doesn't hand
 * its launch over to the old instance of the same app directory, optionally replaces files that can't be replaced
 * while the app runs, and then starts the new version. Paths are passed to the script as arguments, never written
 * into it.
 * <p>
 * The script gets the process id, one operation and the command to start: {@code start} only starts,
 * {@code swap <new> <target>} replaces the file or folder {@code target} with {@code new} (and puts the old one back if
 * that fails), {@code remove <file>} deletes a file first. If the old process doesn't quit within a minute, the script
 * ends it.
 */
final class Relauncher {

    /** The log of the script, it is kept until the next restart so failed restarts can be looked into. */
    static final String LOG_FILE = "restart.log";

    /** The script for Linux and macOS, run with {@code /bin/sh}. */
    static final String UNIX_SCRIPT = """
            #!/bin/sh
            log() {
                echo "[$(date '+%H:%M:%S')] $*"
            }
            pid="$1"
            shift
            log "Waiting for process $pid to quit"
            waited=0
            while kill -0 "$pid" 2>/dev/null; do
                sleep 0.2
                waited=$((waited + 1))
                if [ "$waited" -eq 300 ]; then
                    log "Process $pid is still running, asking it to quit"
                    kill "$pid" 2>/dev/null
                elif [ "$waited" -eq 450 ]; then
                    log "Process $pid is still running, killing it"
                    kill -9 "$pid" 2>/dev/null
                fi
            done
            case "$1" in
                swap)
                    log "Replacing $3"
                    old="$3.nex-old"
                    rm -rf "$old"
                    if mv "$3" "$old"; then
                        if mv "$2" "$3"; then
                            rm -rf "$old"
                        else
                            log "Could not move the new version into place, keeping the old one"
                            mv "$old" "$3"
                        fi
                    else
                        log "Could not move the old version away"
                    fi
                    rmdir "$(dirname "$2")" 2>/dev/null
                    shift 3
                    ;;
                remove)
                    log "Removing $2"
                    rm -f "$2"
                    shift 2
                    ;;
                start)
                    shift
                    ;;
            esac
            log "Starting $*"
            exec "$@"
            """;

    /** The script for Windows, run with PowerShell. It only knows {@code start} and {@code remove}. */
    static final String WINDOWS_SCRIPT = """
            $processId = [int]$args[0]
            $operation = $args[1]
            Wait-Process -Id $processId -ErrorAction SilentlyContinue
            $rest = @($args | Select-Object -Skip 2)
            if ($operation -eq 'remove') {
                Remove-Item -LiteralPath $rest[0] -Force -ErrorAction SilentlyContinue
                $rest = @($rest | Select-Object -Skip 1)
            }
            $arguments = @($rest | Select-Object -Skip 1 | ForEach-Object { '"' + $_ + '"' })
            if ($arguments.Count -gt 0) {
                Start-Process -FilePath $rest[0] -ArgumentList $arguments
            } else {
                Start-Process -FilePath $rest[0]
            }
            """;

    /**
     * Variables of the running process that must not reach the new one. The jpackage launcher on Linux passes its launch
     * data to its own child in {@code _JPACKAGE_LAUNCHER}; a launcher that finds it set skips its setup and doesn't
     * start the app. The AppImage runtime sets the others for the mounted image of the old version.
     */
    static final List<String> REMOVED_VARIABLES = List.of("_JPACKAGE_LAUNCHER", "APPDIR", "APPIMAGE", "ARGV0", "OWD");

    /** Not instantiable. */
    private Relauncher() {
    }

    /**
     * @return the operation that only starts the app
     */
    static List<String> start() {
        return List.of("start");
    }

    /**
     * @param replacement the new file or folder
     * @param target      the file or folder it replaces
     * @return the operation that replaces {@code target} with {@code replacement}
     */
    static List<String> swap(Path replacement, Path target) {
        return List.of("swap", replacement.toString(), target.toString());
    }

    /**
     * @param file the file
     * @return the operation that deletes {@code file}
     */
    static List<String> remove(Path file) {
        return List.of("remove", file.toString());
    }

    /**
     * Writes the script and starts it in the background. The caller has to quit NEX App afterwards. On Linux and macOS
     * the script runs in its own session ({@code setsid}), so it outlives the terminal or WSL session NEX App was
     * started from, and logs its steps to {@code restart.log}. The variables in {@link #REMOVED_VARIABLES} are removed.
     *
     * @param directory the folder for the script and its log
     * @param pid       the process to wait for, usually the running NEX App
     * @param operation the operation, see {@link #start()}, {@link #swap(Path, Path)} and {@link #remove(Path)}
     * @param command   the program and arguments that start the new version
     * @throws IOException if the script can't be written or started
     */
    static void launch(Path directory, long pid, List<String> operation, List<String> command) throws IOException {
        Files.createDirectories(directory);
        boolean windows = OperatingSystem.isWindows();
        Path script = directory.resolve(windows ? "restart.ps1" : "restart.sh");
        Files.writeString(script, windows ? WINDOWS_SCRIPT : UNIX_SCRIPT, StandardCharsets.UTF_8);
        if (!windows) {
            Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwx------"));
        }
        List<String> process = processCommand(windows, script, pid, operation, command);
        if (!windows) {
            Path setsid = UpdateInstaller.findCommand("setsid");
            if (setsid != null) process.addFirst(setsid.toString());
        }
        ProcessBuilder builder = new ProcessBuilder(process)
                .redirectErrorStream(true)
                .redirectOutput(directory.resolve(LOG_FILE).toFile());
        if (!windows) builder.redirectInput(ProcessBuilder.Redirect.from(new File("/dev/null")));
        REMOVED_VARIABLES.forEach(builder.environment().keySet()::remove);
        builder.start();
    }

    /**
     * @param windows   {@code true} for the PowerShell script
     * @param script    the script file
     * @param pid       the process to wait for
     * @param operation the operation
     * @param command   the program and arguments that start the new version
     * @return the command line that runs the script
     */
    static List<String> processCommand(boolean windows, Path script, long pid, List<String> operation, List<String> command) {
        List<String> process = new ArrayList<>();
        if (windows) {
            process.addAll(List.of("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
                    "-WindowStyle", "Hidden", "-File", script.toString()));
        } else {
            process.addAll(List.of("/bin/sh", script.toString()));
        }
        process.add(Long.toString(pid));
        process.addAll(operation);
        process.addAll(command);
        return process;
    }
}

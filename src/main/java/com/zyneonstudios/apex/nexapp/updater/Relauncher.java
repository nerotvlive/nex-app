package com.zyneonstudios.apex.nexapp.updater;

import com.zyneonstudios.apex.nexapp.utils.OperatingSystem;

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
 * that fails), {@code remove <file>} deletes a file first.
 */
final class Relauncher {

    /** The script for Linux and macOS, run with {@code /bin/sh}. */
    static final String UNIX_SCRIPT = """
            #!/bin/sh
            pid="$1"
            shift
            while kill -0 "$pid" 2>/dev/null; do
                sleep 0.2
            done
            case "$1" in
                swap)
                    old="$3.nex-old"
                    rm -rf "$old"
                    if mv "$3" "$old"; then
                        if mv "$2" "$3"; then
                            rm -rf "$old"
                        else
                            mv "$old" "$3"
                        fi
                    fi
                    rmdir "$(dirname "$2")" 2>/dev/null
                    shift 3
                    ;;
                remove)
                    rm -f "$2"
                    shift 2
                    ;;
                start)
                    shift
                    ;;
            esac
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
     * Writes the script and starts it in the background. The caller has to quit NEX App afterwards.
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
        new ProcessBuilder(processCommand(windows, script, pid, operation, command))
                .redirectErrorStream(true)
                .redirectOutput(directory.resolve("restart.log").toFile())
                .start();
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

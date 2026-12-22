package com.zyneonstudios.apex.nexapp.integrations.zyndex.instance;

/**
 * Why the last start or game of an instance failed, shown by the library until the user dismisses it or starts again.
 *
 * @param kind        {@code prepare} (installing the game failed), {@code launch} (the game didn't start),
 *                    {@code crash} (the game ended with an error) or {@code install} (installing it again failed)
 * @param message     the technical reason, {@code null} if unknown
 * @param exitCode    the exit code of a crashed game, {@code null} otherwise
 * @param crashReport the file name of the crash report in {@code crash-reports}, or of a JVM error file in the game
 *                    directory, {@code null} if the game wrote none
 * @param session     the log session of the game, see {@link GameLogs}, {@code null} without one
 * @param time        when it happened in milliseconds
 */
public record GameProblem(String kind, String message, Integer exitCode, String crashReport, String session, long time) {
}

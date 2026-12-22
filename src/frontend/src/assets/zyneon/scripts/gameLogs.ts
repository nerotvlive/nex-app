import {ipcInvoke} from "./api";

/** Why the last start or game of an instance failed. */
export interface GameProblem {
    /** `prepare` (installing failed), `launch` (the game didn't start), `crash` (the game ended with an error) or `install` (installing again failed). */
    kind: "prepare" | "launch" | "crash" | "install";
    /** The technical reason, `null` if unknown. */
    message: string | null;
    /** The exit code of a crashed game, `null` otherwise. */
    exitCode: number | null;
    /** The path of the crash report in the game directory, `null` if the game wrote none. */
    crashReport: string | null;
    /** The log session of the game, `null` without one. */
    session: string | null;
    /** When it happened in milliseconds. */
    time: number;
}

/** The console output of one started game. */
export interface GameLogSession {
    /** The session id. */
    id: string;
    /** The number of the game, `0` until it runs. */
    game: number;
    /** When it started in milliseconds. */
    started: number;
    /** When it ended in milliseconds, `null` while it runs. */
    ended: number | null;
    /** The exit code, `null` while it runs. */
    exitCode: number | null;
    /** How many lines it has had. */
    lines: number;
}

/** Lines of a session. */
export interface GameLogChunk {
    /** The lines. */
    lines: string[];
    /** The number of the first line; greater than asked for if older lines were dropped. */
    first: number;
    /** The number to ask for next time. */
    next: number;
    /** `true` while the game runs. */
    running: boolean;
}

/** A log file of an instance. */
export interface GameLogFile {
    /** The path in the game directory. */
    path: string;
    /** `logs`, `crash-reports` or empty for the game directory. */
    folder: string;
    /** The file name. */
    name: string;
    /** The size on disk in bytes. */
    size: number;
    /** When it was changed in milliseconds. */
    modified: number;
}

/** The text of a log file. */
export interface GameLogText {
    /** The text. */
    text: string;
    /** `true` if only the end of a very large file is included. */
    truncated: boolean;
}

/**
 * @param id the instance
 * @returns why its last start or game failed, `null` if nothing failed
 */
export const instanceProblem = (id: string): Promise<GameProblem | null> => ipcInvoke<GameProblem | null>("instances.problem", {id});

/**
 * Forgets the failure of an instance.
 *
 * @param id the instance
 */
export const dismissInstanceProblem = (id: string): Promise<void> => ipcInvoke<void>("instances.dismissProblem", {id});

/**
 * @param id the instance
 * @returns the output sessions of its games, oldest first
 */
export const gameLogSessions = (id: string): Promise<GameLogSession[]> => ipcInvoke<GameLogSession[]>("gameLogs.sessions", {id});

/**
 * @param id      the instance
 * @param session the session
 * @param after   the number of the first wanted line
 * @returns up to 2000 lines from there
 */
export const readGameLog = (id: string, session: string, after: number): Promise<GameLogChunk> => ipcInvoke<GameLogChunk>("gameLogs.read", {id, session, after});

/**
 * Forgets the output of an ended game.
 *
 * @param id      the instance
 * @param session the session
 */
export const forgetGameLog = (id: string, session: string): Promise<void> => ipcInvoke<void>("gameLogs.forget", {id, session});

/**
 * @param id the instance
 * @returns its log files, crash reports and JVM error files, newest first
 */
export const gameLogFiles = (id: string): Promise<GameLogFile[]> => ipcInvoke<GameLogFile[]>("gameLogs.files", {id});

/**
 * @param id   the instance
 * @param path a path as `gameLogFiles` lists it
 * @returns the text, compressed logs unpacked
 */
export const readGameLogFile = (id: string, path: string): Promise<GameLogText> => ipcInvoke<GameLogText>("gameLogs.file", {id, path});

/** The level of a log line, for its colour. */
export type LogLevel = "error" | "warn" | "info" | "debug" | "plain";

/** Finds the level in the usual log formats: `[main/WARN]`, `[12:00:00] [Render thread/ERROR]`, `WARN:`. */
const LEVEL = /(?:^|\/|\[|\s)(FATAL|ERROR|SEVERE|WARN(?:ING)?|INFO|DEBUG|TRACE)(?:\]|:|\s)/;

/**
 * @param line a log line
 * @returns its level, `plain` if it names none (for example lines of a stack trace)
 */
export const logLevel = (line: string): LogLevel => {
    const match = LEVEL.exec(line.slice(0, 120));
    if (!match) return /^\s+at |^Caused by|Exception|^\s*\.\.\. \d+ more/.test(line) ? "error" : "plain";
    switch (match[1]) {
        case "FATAL":
        case "ERROR":
        case "SEVERE":
            return "error";
        case "WARN":
        case "WARNING":
            return "warn";
        case "DEBUG":
        case "TRACE":
            return "debug";
        default:
            return "info";
    }
};

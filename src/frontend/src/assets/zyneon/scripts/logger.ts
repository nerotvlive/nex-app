import {ZyneonSettings} from "./settings.ts";
import {apiUrl} from "./api.ts";

/** Severity of a log entry, the same levels as the backend logger. */
export type LogLevel = 'DEBUG' | 'INFO' | 'WARN' | 'ERROR';

/** A log entry of the frontend or the backend. */
export interface LogEntry {
    timestamp: number
    level: LogLevel
    source: string
    message: string
    stackTrace: string | null
}

/** Receives every log entry of the frontend and every warning or error the backend pushes. */
export type LogListener = (entry: LogEntry) => void;

declare global {
    interface Window {
        nexLog?: (level: LogLevel, source: string, message: string, stackTrace: string | null) => unknown;
        nexLogReceived?: (entry: LogEntry) => void;
    }
}

const HISTORY_SIZE = 200;
const listeners = new Set<LogListener>();
const history: LogEntry[] = [];
const loggers = new Map<string, Logger>();
const consoleMethods: Record<LogLevel, (...data: unknown[]) => void> = {
    DEBUG: console.debug,
    INFO: console.info,
    WARN: console.warn,
    ERROR: console.error
};

function describe(value: unknown): string {
    if (typeof value === 'string') return value;
    if (value instanceof Error) return value.message;
    try {
        return JSON.stringify(value) ?? String(value);
    } catch {
        return String(value);
    }
}

function emit(entry: LogEntry): void {
    history.push(entry);
    if (history.length > HISTORY_SIZE) history.splice(0, history.length - HISTORY_SIZE);
    for (const listener of listeners) {
        try {
            listener(entry);
        } catch (error) {
            console.error('Log listener failed:', error);
        }
    }
}

/**
 * Logger of the frontend. Entries go to the browser console and through the bridge to the backend logger, which
 * writes the log file and turns errors into notifications. `debug` is only logged in development mode.
 *
 * ```ts
 * const logger = getLogger('SkinEditor');
 * logger.error('Failed to save', error);
 * ```
 */
export class Logger {

    readonly source: string;

    constructor(source: string) {
        this.source = source;
    }

    debug(...args: unknown[]): void {
        this.log('DEBUG', args);
    }

    info(...args: unknown[]): void {
        this.log('INFO', args);
    }

    warn(...args: unknown[]): void {
        this.log('WARN', args);
    }

    error(...args: unknown[]): void {
        this.log('ERROR', args);
    }

    log(level: LogLevel, args: unknown[]): void {
        if (level === 'DEBUG' && !ZyneonSettings.isDev) return;
        const error = args.find((arg): arg is Error => arg instanceof Error);
        const entry: LogEntry = {
            timestamp: Date.now(),
            level,
            source: this.source,
            message: args.map(describe).join(' '),
            stackTrace: error?.stack ?? null
        };
        consoleMethods[level](`[${this.source}]`, ...args);
        try {
            void window.nexLog?.(level, entry.source, entry.message, entry.stackTrace);
        } catch {
        }
        emit(entry);
    }
}

/**
 * @param source the name shown with every message, for example `SkinEditor`
 * @returns the logger of the source
 */
export function getLogger(source: string): Logger {
    let logger = loggers.get(source);
    if (!logger) {
        logger = new Logger(source);
        loggers.set(source, logger);
    }
    return logger;
}

/**
 * Listens to the entries of the frontend and to the warnings and errors the backend pushes.
 *
 * @returns a function that removes the listener
 */
export function onLog(listener: LogListener): () => void {
    listeners.add(listener);
    return () => listeners.delete(listener);
}

/** @returns the last entries of this page, oldest first */
export function getLogHistory(): LogEntry[] {
    return [...history];
}

/**
 * Loads the recent entries of the backend logger.
 *
 * @param level the lowest level to load
 * @param limit how many of the newest entries to load at most
 */
export async function fetchBackendLogs(level: LogLevel = 'INFO', limit = 200): Promise<LogEntry[]> {
    try {
        const response = await fetch(apiUrl(`/api/logs?level=${level.toLowerCase()}&limit=${limit}`));
        if (!response.ok) return [];
        return await response.json();
    } catch {
        return [];
    }
}

let installed = false;

/** Logs uncaught errors and unhandled promise rejections and receives the entries the backend pushes. */
export function installLogging(): void {
    if (installed) return;
    installed = true;
    const logger = getLogger('Uncaught');
    window.addEventListener('error', (event) => {
        if (typeof event.message === 'string' && event.message.includes('ResizeObserver loop')) return;
        logger.error(event.error ?? event.message);
    });
    window.addEventListener('unhandledrejection', (event) => logger.error(event.reason ?? 'Unhandled promise rejection'));
    window.nexLogReceived = (entry) => emit(entry);
}

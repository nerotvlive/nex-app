import {debugLog} from './debug';

declare global {
    interface Window {
        /** The IPC binding of native windows, see `IpcRouter` in the backend. */
        nexIpc?: (command: string, payload: unknown) => Promise<unknown>;
    }
}

/** A command that failed in the backend, with the HTTP-like status of the failure. */
export class IpcError extends Error {
    /** The HTTP-like status, for example `404` for an unknown target or `503` while the backend starts. */
    readonly status: number;

    /**
     * @param status the HTTP-like status
     * @param message the message of the backend
     */
    constructor(status: number, message: string) {
        super(message);
        this.name = 'IpcError';
        this.status = status;
    }
}

function toIpcError(reason: unknown): IpcError {
    if (reason instanceof IpcError) return reason;
    const error = reason as { status?: unknown, message?: unknown } | null;
    if (error && typeof error === 'object' && typeof error.status === 'number') {
        const message = typeof error.message === 'string' ? error.message : 'IPC command failed';
        return new IpcError(error.status, message);
    }
    return new IpcError(500, reason instanceof Error ? reason.message : 'IPC command failed');
}

/**
 * @returns `true` if the page runs in a native window of the app, the only place with a backend. The web version
 * (download page) has none and never talks to a local app.
 */
export function hasBackend(): boolean {
    return typeof window.nexIpc === 'function';
}

/**
 * Calls a command of the backend through the IPC bridge of the native window. The backend runs the command outside
 * the UI thread and answers asynchronously.
 *
 * @param command the command name, for example `downloads.snapshot`
 * @param payload the JSON payload of the command
 * @returns the result of the command
 * @throws IpcError if the backend is missing or the command failed
 */
export async function ipcInvoke<T = unknown>(command: string, payload?: unknown): Promise<T> {
    if (!hasBackend()) throw new IpcError(503, 'No backend available');
    const started = performance.now();
    try {
        const result = await window.nexIpc!(command, payload ?? null) as T;
        debugLog('ipc', `${command} ${Math.round(performance.now() - started)} ms`);
        return result;
    } catch (reason) {
        const error = toIpcError(reason);
        debugLog('ipc', `${command} failed ${error.status} after ${Math.round(performance.now() - started)} ms`, 'warn');
        throw error;
    }
}

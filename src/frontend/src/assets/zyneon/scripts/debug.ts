import {reactive} from 'vue';
import type {Router} from 'vue-router';

/** How bad a debug entry is. */
export type DebugLevel = 'info' | 'warn' | 'error';

/** One line of the debug overlay. */
export interface DebugEntry {
    /** Counts up, unique while the page runs. */
    id: number;
    /** Milliseconds since the page was loaded (`performance.now()`). */
    time: number;
    /** Where the entry comes from, for example `route`, `ipc` or `net`; the overlay filters by it. */
    source: string;
    /** What happened. */
    message: string;
    /** How bad it is. */
    level: DebugLevel;
}

/** The state of the debug overlay, reactive so the overlay follows it. */
export interface DebugState {
    /** `true` while the overlay is shown. */
    enabled: boolean;
    /** `true` while new entries are dropped. */
    paused: boolean;
    /** The newest entries, the oldest first. */
    entries: DebugEntry[];
}

/** Where the overlay remembers whether it is shown. */
const ENABLED_KEY = 'nexapp.neo.dev.debugOverlay';

/** How many entries are kept. */
const MAX_ENTRIES = 400;

/** Tasks shorter than this are not logged, in milliseconds. */
const LONG_TASK_MS = 50;

/** The state of the overlay. */
export const debugState: DebugState = reactive({enabled: false, paused: false, entries: []});

/** `true` once {@link installDebug} ran, only then entries are kept. */
let installed = false;

/** The id of the next entry. */
let nextId = 1;

/** Undoes what {@link installDebug} set up, see {@link stopDebug}. */
const cleanups: (() => void)[] = [];

/**
 * Adds a line to the debug overlay. Does nothing outside development mode, so calls can stay in the code.
 *
 * ```ts
 * debugLog('resource', `loaded ${id} in ${ms} ms`);
 * ```
 *
 * @param source where the entry comes from, the overlay filters by it
 * @param message what happened
 * @param level how bad it is
 */
export function debugLog(source: string, message: string, level: DebugLevel = 'info'): void {
    if (!installed || debugState.paused) {
        return;
    }
    debugState.entries.push({id: nextId++, time: performance.now(), source, message, level});
    if (debugState.entries.length > MAX_ENTRIES) {
        debugState.entries.splice(0, debugState.entries.length - MAX_ENTRIES);
    }
}

/**
 * Shows or hides the overlay and remembers the choice.
 *
 * @param enabled `true` to show it
 */
export function setDebugOverlay(enabled: boolean): void {
    debugState.enabled = enabled;
    try {
        localStorage.setItem(ENABLED_KEY, String(enabled));
    } catch {
        return;
    }
}

/** Removes every entry. */
export function clearDebugLog(): void {
    debugState.entries.splice(0);
}

/**
 * @param entries entries of the overlay
 * @returns the entries as plain text, one per line
 */
export function formatDebugEntries(entries: DebugEntry[]): string {
    return entries.map((entry: DebugEntry) => `${formatDebugTime(entry.time)} [${entry.source}] ${entry.level === 'info' ? '' : entry.level.toUpperCase() + ' '}${entry.message}`).join('\n');
}

/**
 * @param time milliseconds since the page was loaded
 * @returns the time as seconds with milliseconds, for example `12.345`
 */
export function formatDebugTime(time: number): string {
    return (time / 1000).toFixed(3);
}

/**
 * @param url an address
 * @returns host and path, without query, shortened to 80 characters
 */
export function shortUrl(url: string): string {
    try {
        const base: URL = new URL(typeof location === 'undefined' ? 'http://localhost/' : location.href);
        const parsed: URL = new URL(url, base);
        const text: string = parsed.host === base.host ? parsed.pathname : parsed.host + parsed.pathname;
        return text.length > 80 ? text.slice(0, 77) + '...' : text;
    } catch {
        return url.slice(0, 80);
    }
}

/**
 * Starts collecting debug entries: how the page was loaded (a reload shows up at once), route changes, long tasks,
 * network requests and errors. Call once at startup, before it is known whether the app runs in development mode, so
 * the start is in the log; call {@link stopDebug} once it is known that it doesn't. Without it {@link debugLog} keeps
 * nothing.
 *
 * @param router the router of the window, its navigations are logged with their duration
 */
export function installDebug(router: Router | null): void {
    if (installed) {
        return;
    }
    installed = true;
    try {
        debugState.enabled = localStorage.getItem(ENABLED_KEY) === 'true';
    } catch {
        debugState.enabled = false;
    }
    const navigation = performance.getEntriesByType('navigation')[0] as PerformanceNavigationTiming | undefined;
    const address: string = typeof location === 'undefined' ? '' : `${shortUrl(location.href)}${location.search}`;
    debugLog('app', `page loaded (${navigation?.type ?? 'unknown'}) ${address}`.trim(), navigation?.type === 'reload' ? 'warn' : 'info');
    if (router) {
        let started = 0;
        cleanups.push(router.beforeEach(() => {
            started = performance.now();
        }));
        cleanups.push(router.afterEach((to, from, failure) => {
            const took: number = Math.round(performance.now() - started);
            if (failure) {
                debugLog('route', `${from.fullPath} -> ${to.fullPath} failed: ${failure.message}`, 'warn');
            } else if (to.fullPath !== from.fullPath) {
                debugLog('route', `${to.fullPath} (${took} ms)`);
            }
        }));
    }
    observe('longtask', (entry: PerformanceEntry) => {
        if (entry.duration >= LONG_TASK_MS) {
            debugLog('perf', `long task ${Math.round(entry.duration)} ms`, entry.duration >= 200 ? 'warn' : 'info');
        }
    });
    observe('resource', (entry: PerformanceEntry) => {
        const resource = entry as PerformanceResourceTiming;
        if (resource.initiatorType === 'fetch' || resource.initiatorType === 'xmlhttprequest') {
            const status: number = resource.responseStatus ?? 0;
            debugLog('net', `${status || ''} ${shortUrl(resource.name)} ${Math.round(resource.duration)} ms`.trim(), status >= 400 ? 'warn' : 'info');
        }
    });
    if (typeof window === 'undefined' || typeof document === 'undefined') {
        return;
    }
    listen(window, 'error', (event: Event) => debugLog('error', (event as ErrorEvent).message || 'error', 'error'));
    listen(window, 'unhandledrejection', (event: Event) => debugLog('error', `unhandled rejection: ${describe((event as PromiseRejectionEvent).reason)}`, 'error'));
    listen(document, 'visibilitychange', () => debugLog('app', `visibility ${document.visibilityState}`));
}

/**
 * Stops collecting and forgets every entry, for a window that turned out not to run in development mode.
 */
export function stopDebug(): void {
    if (!installed) {
        return;
    }
    installed = false;
    debugState.enabled = false;
    clearDebugLog();
    for (const cleanup of cleanups.splice(0)) {
        cleanup();
    }
}

/**
 * Listens to an event until {@link stopDebug}.
 *
 * @param target what sends the event
 * @param type the event
 * @param handle gets every event
 */
function listen(target: EventTarget, type: string, handle: (event: Event) => void): void {
    target.addEventListener(type, handle);
    cleanups.push(() => target.removeEventListener(type, handle));
}

/**
 * Observes performance entries of a type, if the browser knows it.
 *
 * @param type the type, for example `longtask`
 * @param handle gets every new entry
 */
function observe(type: string, handle: (entry: PerformanceEntry) => void): void {
    try {
        const observer: PerformanceObserver = new PerformanceObserver((list: PerformanceObserverEntryList) => list.getEntries().forEach(handle));
        observer.observe({type, buffered: false});
        cleanups.push(() => observer.disconnect());
    } catch {
        debugLog('app', `performance entries of type ${type} are not supported`);
    }
}

/**
 * @param value anything that was thrown
 * @returns a short text for it
 */
function describe(value: unknown): string {
    if (value instanceof Error) {
        return value.message;
    }
    if (typeof value === 'object' && value !== null && 'message' in value) {
        return String((value as { message: unknown }).message);
    }
    return String(value);
}

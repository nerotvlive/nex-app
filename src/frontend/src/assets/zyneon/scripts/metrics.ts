import {nextTick} from "vue";
import type {Router} from "vue-router";
import {hasBackend, ipcInvoke} from "./api";
import {getApplicationStatus} from "./types/status";

/**
 * Measurements of the frontend for the development mode: when the startup phases of the main window were reached,
 * how long page switches take until the page is drawn, and every {@link SAMPLE_INTERVAL} milliseconds the size of the
 * DOM, the JavaScript memory (where the engine tells it) and the long tasks since the last sample. The backend keeps
 * them with its own measurements and writes them into `<app>/metrics/`, the debug overlay shows them. Outside the
 * development mode nothing is sent.
 */

/** How often the frontend sends a sample, in milliseconds. */
export const SAMPLE_INTERVAL = 30_000;

/** A measurement that waits until it is known whether the development mode is on. */
type Pending = () => void;

/** `null` until the status says whether the development mode is on. */
let active: boolean | null = null;
/** The measurements before that. */
const pending: Pending[] = [];
/** The pages that were already shown once, a later switch to them only shows a kept page. */
const seen = new Set<string>();
/** The long tasks since the last sample. */
let longTasks = 0;
/** Their time together, in milliseconds. */
let longTaskMs = 0;
/** `true` once {@link startMetrics} ran. */
let started = false;

/**
 * Sends a measurement now, keeps it until the status is known, or drops it outside the development mode.
 *
 * @param send the measurement
 */
function record(send: Pending): void {
    if (active === true) {
        send();
    } else if (active === null) {
        pending.push(send);
    }
}

/**
 * Remembers a startup phase of the main window, for example `appMounted`.
 *
 * @param name the startup phase
 * @param at   when it was reached, epoch milliseconds, now if omitted
 */
export function markStartup(name: string, at: number = now()): void {
    if (!started) return;
    mark(name, at);
}

/**
 * @param name the startup phase
 * @param at   when it was reached, epoch milliseconds
 */
function mark(name: string, at: number): void {
    record(() => void ipcInvoke("metrics.mark", {name, at: Math.round(at)}).catch(() => undefined));
}

/**
 * @returns the current time in epoch milliseconds, more exact than `Date.now()`
 */
function now(): number {
    return performance.timeOrigin + performance.now();
}

/**
 * @returns a promise that resolves once the browser drew the next frame after the current changes
 */
function drawn(): Promise<void> {
    return new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(() => resolve())));
}

/** Sends a sample of the DOM size, the JavaScript memory and the long tasks. */
function sample(): void {
    const memory = (performance as Performance & { memory?: { usedJSHeapSize: number, totalJSHeapSize: number } }).memory;
    const values: Record<string, number> = {
        domNodes: document.getElementsByTagName("*").length,
        longTasks,
        longTaskMs: Math.round(longTaskMs)
    };
    if (memory) {
        values.jsHeapMb = Math.round(memory.usedJSHeapSize / 1024 / 1024 * 10) / 10;
        values.jsHeapTotalMb = Math.round(memory.totalJSHeapSize / 1024 / 1024 * 10) / 10;
    }
    longTasks = 0;
    longTaskMs = 0;
    record(() => void ipcInvoke("metrics.frontend", {values}).catch(() => undefined));
}

/**
 * Starts the measurements of the main window. Call it once, before the app is mounted, so the first page is measured.
 *
 * @param router        the router of the window, its page switches are measured
 * @param scriptsLoaded when the scripts of the page were loaded, epoch milliseconds
 */
export function startMetrics(router: Router, scriptsLoaded: number): void {
    if (started || !hasBackend()) return;
    started = true;
    mark("pageLoadStart", performance.timeOrigin);
    mark("scriptsLoaded", scriptsLoaded);
    let switchStart = now();
    let firstPending = true;
    router.beforeEach(() => {
        switchStart = now();
    });
    router.afterEach((to, _from, failure) => {
        if (failure) return;
        const start = switchStart;
        const path = to.path;
        const first = !seen.has(path);
        const firstPage = firstPending;
        firstPending = false;
        seen.add(path);
        void nextTick().then(drawn).then(() => {
            const end = now();
            if (firstPage) mark("firstPage", end);
            record(() => void ipcInvoke("metrics.page", {path, ms: end - start, first}).catch(() => undefined));
        });
    });
    try {
        new PerformanceObserver(list => {
            for (const entry of list.getEntries()) {
                longTasks++;
                longTaskMs += entry.duration;
            }
        }).observe({type: "longtask", buffered: true});
    } catch {
        longTasks = 0;
    }
    void getApplicationStatus().then(status => {
        active = status.dev === true;
        const waiting = pending.splice(0);
        if (!active) return;
        waiting.forEach(send => send());
        window.setInterval(sample, SAMPLE_INTERVAL);
        window.setTimeout(sample, 5_000);
    });
}

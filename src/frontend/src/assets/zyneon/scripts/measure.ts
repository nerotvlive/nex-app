import type {Router} from "vue-router";
import {ipcInvoke} from "./api";
import {getApiStatus} from "./shared";
import {measurementProgress, nextPage, type PageTiming} from "./metrics";
import {finishSetup, isSetupFinished} from "./setup";
import {activateTab, appTabs, closeOtherTabs, openTab} from "./tabs";

/**
 * The part of the measurement the frontend drives (`--measure`, only through the Gradle task `measure`): it clicks
 * through the app the same way in every run and reports what it measured to the backend, which writes it next to its
 * own numbers. This module is only loaded while the app measures itself, a normal start never imports it.
 *
 * `prepare` runs once in a fresh data folder: it finishes the setup and creates the test instance. `run` is measured
 * several times: the pages, the same pages again, many tabs, then export and import of the test instance, and the
 * memory after every phase.
 *
 * On macOS the local storage belongs to the normal app too ({@link sharesBrowserData}): every step saves it first and
 * puts it back before it quits, so the tabs, the last page and the setup of the person who measures stay as they were.
 * A real first start can't be measured there, the setup counts as finished as soon as the person finished it once.
 */

/** The pages that are opened in every run, in this order. */
export const MEASURED_PAGES = ["/dashboard", "/discover", "/library", "/skins", "/settings", "/downloads", "/tools"] as const;

/** How many tabs the tab phase opens. */
export const MEASURED_TABS = 20;

/** How long to wait after the first page before the first phase, so the startup work is done, in milliseconds. */
const SETTLE = 2_000;

/** How long to wait between two steps, so one step doesn't measure the work of the one before, in milliseconds. */
const PAUSE = 400;

/** How long a page may take until it counts as not shown, in milliseconds. */
const PAGE_LIMIT = 15_000;

/**
 * How long to wait before the app quits after the setup was finished, so the engine writes the local storage, in
 * milliseconds.
 */
const FLUSH = 3_000;

/** The phases of the two steps, in their order, as keys of `measurement.phases`. */
export const MEASUREMENT_PHASES: Readonly<Record<string, readonly string[]>> = {
    prepare: ["settle", "prepare", "finish"],
    run: ["settle", "pages", "pagesKept", "tabs", "pack", "finish"]
};

/**
 * Shows which phase runs now.
 *
 * @param step  `prepare` or `run`
 * @param phase the phase, a key of `measurement.phases`
 */
function progress(step: string, phase: string): void {
    const phases = MEASUREMENT_PHASES[step] ?? [];
    measurementProgress.phase = phase;
    measurementProgress.step = phases.indexOf(phase) + 1;
    measurementProgress.steps = phases.length;
}

/**
 * @returns `true` where the browser data is not in the data folder of the app: macOS keeps it in the WebKit container
 * of the app (see `WebviewData`), so a measurement there shares the local storage with the normal app of the person
 * who measures
 */
export function sharesBrowserData(): boolean {
    return getApiStatus().system.os.name.toLowerCase().includes("mac");
}

/**
 * @returns a copy of the whole local storage
 */
export function saveStorage(): Record<string, string> {
    const copy: Record<string, string> = {};
    for (let index = 0; index < localStorage.length; index++) {
        const key = localStorage.key(index);
        if (key !== null) copy[key] = localStorage.getItem(key) ?? "";
    }
    return copy;
}

/**
 * Puts the local storage back the way {@link saveStorage} copied it.
 *
 * @param copy the copy
 */
export function restoreStorage(copy: Record<string, string>): void {
    localStorage.clear();
    for (const [key, value] of Object.entries(copy)) localStorage.setItem(key, value);
}

/**
 * @param ms how long
 * @returns a promise that resolves after that time
 */
function delay(ms: number): Promise<void> {
    return new Promise(resolve => window.setTimeout(resolve, ms));
}

/**
 * @param phase  the part of the measurement
 * @param name   what was measured
 * @param values the numbers
 */
async function result(phase: string, name: string, values: Record<string, number>): Promise<void> {
    await ipcInvoke("measure.result", {phase, name, values});
}

/**
 * Writes the memory of the backend (after a garbage collection) and of the frontend after a phase.
 *
 * @param phase the phase that just ended
 */
async function memory(phase: string): Promise<void> {
    await ipcInvoke("measure.memory", {phase});
    const heap = (performance as Performance & { memory?: { usedJSHeapSize: number } }).memory;
    const values: Record<string, number> = {domNodes: document.getElementsByTagName("*").length};
    if (heap) values.jsHeapMb = Math.round(heap.usedJSHeapSize / 1024 / 1024 * 10) / 10;
    await result("frontend", phase, values);
}

/**
 * Does something that shows a page and waits until it is drawn.
 *
 * @param action what shows the page
 * @returns how long it took, `null` if no page was shown in time
 */
async function timed(action: () => unknown): Promise<PageTiming | null> {
    const shown = nextPage(PAGE_LIMIT);
    await action();
    return shown;
}

/**
 * Opens every measured page once.
 *
 * @param router the router of the main window
 * @param phase  the name of the phase, the first pass creates the pages, a second one shows kept pages
 */
async function pages(router: Router, phase: string): Promise<void> {
    for (const page of MEASURED_PAGES) {
        if (router.currentRoute.value.path === page) continue;
        const timing = await timed(() => router.push(page));
        if (timing) await result(phase, page, {ms: timing.ms, domNodes: document.getElementsByTagName("*").length});
        await delay(PAUSE);
    }
    await memory(phase);
}

/**
 * Opens {@link MEASURED_TABS} tabs, shows every one once and closes them again, the way the title bar does it.
 *
 * @param router the router of the main window
 */
async function tabs(router: Router): Promise<void> {
    const first = appTabs.value[0]?.id;
    const opened: number[] = [];
    for (let index = 0; index < MEASURED_TABS; index++) {
        const timing = await timed(() => {
            const tab = openTab(MEASURED_PAGES[(index + 1) % MEASURED_PAGES.length]);
            opened.push(tab.id);
            return router.push(tab.path);
        });
        if (timing) await result("tabs", "open", {ms: timing.ms});
    }
    await delay(PAUSE);
    for (const id of opened.slice(0, -1)) {
        const timing = await timed(() => {
            const tab = activateTab(id);
            return tab ? router.push(tab.path) : undefined;
        });
        if (timing) await result("tabs", "switch", {ms: timing.ms});
    }
    await memory("tabs");
    if (first !== undefined) {
        closeOtherTabs(first);
        const tab = appTabs.value[0];
        if (tab) await router.push(tab.path);
        await delay(PAUSE);
    }
}

/**
 * Leaves the app on the dashboard in one tab, so the next run starts the same way.
 *
 * @param router the router of the main window
 */
async function reset(router: Router): Promise<void> {
    const first = appTabs.value[0]?.id;
    if (first !== undefined) closeOtherTabs(first);
    const tab = appTabs.value[0];
    if (tab && router.currentRoute.value.path !== tab.path) await router.push(tab.path);
    if (router.currentRoute.value.path !== "/dashboard") await router.replace("/dashboard");
    await delay(PAUSE);
}

/**
 * Runs a step of the measurement and quits the app at the end, also after an error (then the run counts as failed
 * in the report, the Gradle task sees the missing results).
 *
 * @param router the router of the main window
 * @param step   `prepare` or `run`
 */
export async function runMeasurement(router: Router, step: string): Promise<void> {
    const saved = sharesBrowserData() ? saveStorage() : null;
    try {
        progress(step, "settle");
        await router.isReady();
        await delay(SETTLE);
        await memory("startup");
        if (step === "prepare") {
            progress(step, "prepare");
            finishSetup();
            await reset(router);
            await ipcInvoke("measure.prepare");
            await delay(FLUSH);
        } else {
            if (!isSetupFinished()) {
                finishSetup();
                await reset(router);
            }
            progress(step, "pages");
            await pages(router, "pages");
            progress(step, "pagesKept");
            await pages(router, "pagesKept");
            progress(step, "tabs");
            await tabs(router);
            await reset(router);
            progress(step, "pack");
            await ipcInvoke("measure.pack");
            await memory("pack");
        }
    } catch (error) {
        console.error("The measurement failed", error);
        await result("failed", step, {at: Date.now()}).catch(() => undefined);
    } finally {
        if (saved) restoreStorage(saved);
        progress(step, "finish");
        await ipcInvoke("measure.finish").catch(() => undefined);
    }
}

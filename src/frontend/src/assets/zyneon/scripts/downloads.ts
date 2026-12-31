import {onMounted, onUnmounted, reactive, ref, shallowRef, watch, type Ref} from "vue";
import {hasBackend, ipcInvoke} from "./api";

/** Decimal units supported by the transfer monitor and bandwidth limit. */
export type SpeedUnit = "MB" | "Mbit";

/** A queue card representing one user operation. */
export interface DownloadEntry {
    id: string;
    kind: "minecraft" | "update" | "java" | "modpack" | "content";
    version: string;
    paused: boolean;
    httpStatus?: number | null;
    retryInSeconds?: number;
    received: number;
    downloaded: number;
    size: number;
    done: number;
    total: number;
    /** How long the group has been working in this session (first in the queue, not paused), in milliseconds. */
    elapsedMillis?: number;
}

/** Which times and hints the download page shows. */
export interface DownloadDisplay {
    /** Shows how long a download has been running and how long a finished one took. */
    showElapsed: boolean;
    /** Shows about how long the running download still takes. */
    showRemaining: boolean;
    /** Shows the bandwidth limit in the header of the download page while one is set. */
    limitWarning: boolean;
}

/** The choices of a fresh installation. */
const DEFAULT_DISPLAY: Readonly<DownloadDisplay> = Object.freeze({showElapsed: false, showRemaining: true, limitWarning: true});

/** Where the choices of the download page are kept. */
const DISPLAY_KEY = "nexapp.neo.downloads.display";

/**
 * @returns the stored choices of the download page, the defaults for missing or broken values
 */
function loadDisplay(): DownloadDisplay {
    const display: DownloadDisplay = {...DEFAULT_DISPLAY};
    try {
        const stored = JSON.parse(localStorage.getItem(DISPLAY_KEY) ?? "{}") as Record<string, unknown>;
        for (const key of Object.keys(DEFAULT_DISPLAY) as (keyof DownloadDisplay)[]) {
            if (typeof stored[key] === "boolean") display[key] = stored[key];
        }
    } catch {
        return display;
    }
    return display;
}

/** The choices of the download page, saved on every change. */
export const downloadDisplay = reactive<DownloadDisplay>(loadDisplay());

watch(downloadDisplay, value => {
    try {
        localStorage.setItem(DISPLAY_KEY, JSON.stringify(value));
    } catch {
        // the choices just aren't kept
    }
}, {deep: true});

/** Seconds of work before an estimate is shown, the first seconds are too uneven. */
const ESTIMATE_AFTER = 3;

/**
 * Estimates how long a download still takes: from the bytes still missing and the average speed so far, or for
 * Minecraft, which counts work units, from its progress.
 *
 * @param job the download group
 * @returns the remaining seconds, `undefined` while no sensible estimate exists (paused, just started, unknown size)
 */
export function remainingSeconds(job: DownloadEntry): number | undefined {
    const elapsed = (job.elapsedMillis ?? 0) / 1000;
    if (job.paused || elapsed < ESTIMATE_AFTER) return undefined;
    if (job.kind !== "minecraft" && job.size > 0) {
        const missing = job.size - job.downloaded;
        if (missing <= 0) return 0;
        const speed = job.downloaded / elapsed;
        return speed > 0 ? missing / speed : undefined;
    }
    const progress = downloadProgress(job);
    if (progress === undefined || progress < 0.02) return undefined;
    return elapsed * (1 - progress) / progress;
}

/**
 * @param seconds a duration
 * @returns it as `m:ss` or `h:mm:ss`
 */
export function formatDuration(seconds: number): string {
    const total = Math.max(0, Math.round(seconds));
    const hours = Math.floor(total / 3600);
    const minutes = Math.floor(total % 3600 / 60);
    const rest = String(total % 60).padStart(2, "0");
    return hours > 0 ? `${hours}:${String(minutes).padStart(2, "0")}:${rest}` : `${minutes}:${rest}`;
}

/**
 * Returns the fraction completed in the current download stage, or undefined until its total is known.
 * Minecraft reports completed work units. Java runtimes and app updates report received bytes.
 */
export function downloadProgress(job: DownloadEntry): number | undefined {
    const total = job.kind === "minecraft" ? job.total : job.size;
    if (total <= 0) return undefined;
    const completed = job.kind === "minecraft" ? job.done : job.downloaded;
    return Math.max(0, Math.min(1, completed / total));
}

/** Network reads and destination-file writes in bytes for up to one second of transfer time. */
export interface RateSample {
    network: number;
    disk: number;
}

/** Backend queue, telemetry and preferences from the same poll. */
interface Snapshot {
    jobs: DownloadEntry[];
    completed: DownloadEntry[];
    failed: DownloadEntry[];
    samples: RateSample[];
    current: RateSample;
    peak: number;
    diskPeak: number;
    preferences: {unit: SpeedUnit; limitBytesPerSecond: number};
}

const state = shallowRef<Snapshot>();
const unavailable = ref(false);
let users = 0;
let timer: ReturnType<typeof setTimeout> | undefined;

// poll fast while something transfers, slowly while the queue is idle or the window is hidden
const ACTIVE_POLL = 1000;
const IDLE_POLL = 5000;

function schedule() {
    clearTimeout(timer);
    if (users === 0) return;
    const busy = (state.value?.jobs.length ?? 0) > 0 && document.visibilityState === "visible";
    timer = setTimeout(async () => {
        await refresh();
        schedule();
    }, busy ? ACTIVE_POLL : IDLE_POLL);
}
let revision = 0;
let pending = false;

async function refresh(force = false) {
    if ((!force && pending) || !hasBackend()) return;
    const generation = ++revision;
    pending = true;
    try {
        const snapshot = await ipcInvoke<Snapshot>("downloads.snapshot");
        if (generation === revision) {
            state.value = snapshot;
            unavailable.value = false;
        }
    } catch {
        if (generation === revision) unavailable.value = true;
    } finally {
        if (generation === revision) pending = false;
    }
}

declare global {
    interface Window {
        /** Called by the backend shortly after download groups were added, started, finished or removed. */
        nexDownloadsChanged?: () => void;
    }
}

window.nexDownloadsChanged = (): void => {
    if (users === 0) return;
    void refresh(true).then(schedule);
};

/** Shares one polling loop between the navigation indicator, download page and settings in a native window. */
export function useDownloads(enabled = true) {
    onMounted(() => {
        if (!enabled || ++users !== 1) return;
        void refresh().then(schedule);
    });
    onUnmounted(() => {
        if (enabled && --users === 0) clearTimeout(timer);
    });
    return {state, unavailable};
}

/** Converts bytes per second to the selected decimal speed unit. */
export function unitFactor(unit: SpeedUnit): number {
    return unit === "MB" ? 1_000_000 : 125_000;
}

async function post(command: string, payload: unknown) {
    try {
        await ipcInvoke(command, payload);
    } finally {
        await refresh(true);
        schedule();
    }
}

/** Applies a queue operation to a stable card ID. MOVE uses a destination card or the end of the queue. */
export function controlDownload(id: string, action: "PAUSE" | "RESUME" | "CANCEL" | "PROMOTE" | "MOVE" | "DISMISS" | "RETRY", before?: string) {
    return post("downloads.control", {id, action, before});
}

/** Saves the unit and canonical limit together so switching display units preserves the physical speed. */
export function saveDownloadSettings(unit: SpeedUnit, limitBytesPerSecond: number) {
    return post("downloads.settings", {unit, limitBytesPerSecond});
}

/**
 * Follows a progress value smoothly: a new value is reached over about one poll interval instead of jumping, so bars
 * move evenly while something transfers. Animations that are switched off in the preferences make it jump.
 *
 * @param source gives the progress between 0 and 1, `undefined` while unknown
 * @returns the shown progress, `undefined` while the source is unknown
 */
export function useSmoothProgress(source: () => number | undefined): Ref<number | undefined> {
    const shown = ref<number | undefined>(source());
    let from = shown.value ?? 0;
    let to = from;
    let started = 0;
    let frame = 0;

    const step = (time: number): void => {
        const done = Math.min(1, (time - started) / ACTIVE_POLL);
        shown.value = from + (to - from) * done;
        frame = done < 1 ? requestAnimationFrame(step) : 0;
    };

    watch(source, (value) => {
        cancelAnimationFrame(frame);
        frame = 0;
        const root = document.documentElement.classList;
        const reduced = root.contains("zyn-animations-none") || root.contains("zyn-animations-reduced");
        if (value === undefined || shown.value === undefined || value < shown.value || reduced) {
            shown.value = value;
            return;
        }
        from = shown.value;
        to = value;
        started = performance.now();
        frame = requestAnimationFrame(step);
    });

    onUnmounted(() => cancelAnimationFrame(frame));
    return shown;
}

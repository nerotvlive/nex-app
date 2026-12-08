import {onMounted, onUnmounted, ref, shallowRef} from "vue";
import {apiFetch, hasBackend} from "./api";

/** Decimal units supported by the transfer monitor and bandwidth limit. */
export type SpeedUnit = "MB" | "Mbit";

/** A queue card representing one user operation. */
export interface DownloadEntry {
    id: string;
    kind: "minecraft" | "update" | "java";
    version: string;
    paused: boolean;
    httpStatus?: number | null;
    retryInSeconds?: number;
    received: number;
    downloaded: number;
    size: number;
    done: number;
    total: number;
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
        const response = await apiFetch("/api/downloads");
        if (!response.ok) throw new Error(String(response.status));
        const snapshot: Snapshot = await response.json();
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

async function post(path: string, body: unknown) {
    const response = await apiFetch("/api/downloads/" + path, {
        method: "POST",
        headers: {"Content-Type": "application/json"},
        body: JSON.stringify(body)
    });
    await refresh(true);
    schedule();
    if (!response.ok) throw new Error(String(response.status));
}

/** Applies a queue operation to a stable card ID. MOVE uses a destination card or the end of the queue. */
export function controlDownload(id: string, action: "PAUSE" | "RESUME" | "CANCEL" | "PROMOTE" | "MOVE" | "DISMISS" | "RETRY", before?: string) {
    return post(id + "/control", {action, before});
}

/** Saves the unit and canonical limit together so switching display units preserves the physical speed. */
export function saveDownloadSettings(unit: SpeedUnit, limitBytesPerSecond: number) {
    return post("settings", {unit, limitBytesPerSecond});
}

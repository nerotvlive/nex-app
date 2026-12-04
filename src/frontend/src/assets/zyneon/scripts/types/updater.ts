import { ref } from "vue";

/** A release in `updater.json`: version number, type and the download URL of each package, keyed `type-arch`. */
export interface VersionRelease {
    number: string;
    type: string;
    "appimage-amd64"?: string;
    "appimage-arm64"?: string;
    "deb-amd64"?: string;
    "deb-arm64"?: string;
    "dmg-amd64"?: string;
    "dmg-arm64"?: string;
    "exe-amd64"?: string;
    "exe-arm64"?: string;
    "flatpak-amd64"?: string;
    "flatpak-arm64"?: string;
    jar?: string;
    "pkg-amd64"?: string;
    "pkg-arm64"?: string;
    "rpm-amd64"?: string;
    "rpm-arm64"?: string;
    "tar-amd64"?: string;
    "tar-arm64"?: string;
    "zip-amd64"?: string;
    "zip-arm64"?: string;
    [key: string]: unknown;
}

/** The `updater.json` of the NEX repository: the latest version of each channel and all versions. */
export interface UpdaterData {
    channels?: string[];
    stable?: {
        latest?: string;
    };
    unstable?: {
        latest?: string;
    };
    versions?: Record<string, VersionRelease>;
    [key: string]: unknown;
}

function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * @returns the latest release of a channel from `updater.json`, `null` if the data doesn't fit
 */
export function extractLatestVersion(
    raw: unknown,
    channel: "stable" | "unstable" = "stable"
): VersionRelease | null {
    if (!isRecord(raw)) {
        return null;
    }

    const channelNode = raw[channel];
    if (!isRecord(channelNode) || typeof channelNode.latest !== "string" || channelNode.latest.length === 0) {
        return null;
    }

    const latestKey = channelNode.latest;
    const versionsNode = raw.versions;
    if (!isRecord(versionsNode)) {
        return null;
    }

    const targetEntry = versionsNode[latestKey];
    if (!isRecord(targetEntry)) {
        return null;
    }

    if (typeof targetEntry.number !== "string" || typeof targetEntry.type !== "string") {
        return null;
    }

    return targetEntry as VersionRelease;
}

const UPDATER_URL =
    "https://zyneonapex.github.io/nex-repository/data/application/updater.json";

/**
 * Loads the latest release of a channel from the NEX repository.
 *
 * @returns reactive refs for the data, the latest release, loading and error, and `fetchUpdater` to (re)load
 */
export function useUpdater(channel: "stable" | "unstable" = "stable") {
    const rawData = ref<UpdaterData | null>(null);
    const latestVersion = ref<VersionRelease | null>(null);
    const loading = ref(false);
    const error = ref<string | null>(null);

    async function fetchUpdater() {
        loading.value = true;
        error.value = null;

        try {
            const response = await fetch(UPDATER_URL, { cache: "no-store" });
            if (!response.ok) {
                throw new Error(`HTTP ${response.status}: ${response.statusText}`);
            }

            const json: unknown = await response.json();
            rawData.value = isRecord(json) ? (json as UpdaterData) : null;
            latestVersion.value = extractLatestVersion(json, channel);

            if (!latestVersion.value) {
                throw new Error(`Invalid data for '${channel}'`);
            }
        } catch (err) {
            latestVersion.value = null;
            error.value = err instanceof Error ? err.message : "Unknown error";
        } finally {
            loading.value = false;
        }
    }

    return { rawData, latestVersion, loading, error, fetchUpdater };
}
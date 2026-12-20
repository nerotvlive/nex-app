import {onMounted, onUnmounted, ref, watch} from "vue";
import {hasBackend, ipcInvoke} from "./api";

/** The mod loaders an instance can use, as the backend names them. */
export type ModLoader = "VANILLA" | "FABRIC" | "QUILT" | "FORGE" | "NEOFORGE";

/** The release channel of a Zyndex resource version. */
export type ZyndexVersionType = "RELEASE" | "BETA" | "ALPHA";

/** A dependency or incompatibility of a Zyndex resource version. */
export interface ZyndexDependency {
    resourceId: string;
    /** A specific version, null for any version. */
    versionId: string | null;
    type: "REQUIRED" | "OPTIONAL" | "INCOMPATIBLE" | "EMBEDDED";
}

/** The values of a Zyndex modpack version (`ZyndexModpack` and the interfaces it extends in the backend). */
export interface ZyndexModpack {
    id: string;
    version: string;
    versionType: ZyndexVersionType;
    /** Always "MOD_PACK". */
    type: string;
    /** Null for instances created in the app. */
    downloadUrl: string | null;
    publisher: string | null;
    /** The Minecraft versions, the first one is played. */
    gameVersions: string[];
    dependencies: ZyndexDependency[];
    fileName: string;
    filePath: string;
    fileHash: string | null;
    fileHashAlgorithm: string | null;
    /** In bytes, -1 if unknown. */
    fileSize: number;
    /** Lower case mod loader ids, the first one is used. */
    modLoaders: string[];
    /** Version requirements by mod loader id. */
    modLoaderVersions: Record<string, string>;
    archiveFormat: string | null;
    minimumJavaVersion: number | null;
    autoUpdate: boolean;
    editable: boolean;
}

/** A category of a Zyndex resource. */
export interface ZyndexCategory {
    title: string;
    id: string;
    slug: string;
    type: string | null;
}

/** The images of a Zyndex resource, each null if not set. */
export interface ZyndexStyle {
    backgroundUrl: string | null;
    iconUrl: string | null;
    logoUrl: string | null;
    thumbnailUrl: string | null;
}

/** The supported environment of a Zyndex resource. */
export type ZyndexEnvironment = "CLIENT_AND_SERVER" | "CLIENT_AND_SERVER_OPTIONAL" | "CLIENT_OPTIONAL_AND_SERVER"
    | "CLIENT_ONLY" | "SERVER_ONLY" | "UNKNOWN";

/**
 * The values of a Zyndex resource (`ZyndexResource` in the backend). `id` and `type` are shared with the version.
 * The version lists are the stored JSON of each version.
 */
export interface ZyndexResource {
    id: string;
    type: string;
    title: string;
    slug: string;
    origin: string;
    owner: string | null;
    contributors: string[];
    hidden: boolean;
    summary: string | null;
    description: string | null;
    categories: ZyndexCategory[];
    additionalTags: string[];
    environment: ZyndexEnvironment | null;
    style: ZyndexStyle | null;
    latestVersion: Record<string, unknown> | null;
    versions: Record<string, unknown>[];
    betaVersions: Record<string, unknown>[];
    alphaVersions: Record<string, unknown>[];
}

/**
 * A game instance on this computer: every value of `LocalInstance` in the backend, of the `ZyndexModpack` version it
 * is and of its `ZyndexResource`.
 */
export interface LocalInstance extends ZyndexModpack, ZyndexResource {
    name: string;
    minecraftVersion: string;
    loader: ModLoader;
    loaderVersion: string | null;
    /** The game directory, the same as `filePath`. */
    directory: string;
    /** Milliseconds since the epoch. */
    created: number;
    /** Milliseconds since the epoch, null if the instance was never started. */
    lastPlayed: number | null;
    /** The game version id it started with last time, null if it never started. */
    installedVersion: string | null;
    /** The settings that differ from the defaults, see `instances.settings`. */
    settings: Record<string, unknown>;
}

/** A Minecraft version from the version manifest. */
export interface GameVersion {
    id: string;
    /** For example "release", "snapshot", "old_beta" or "old_alpha". */
    type: string;
}

/** The values needed to create an instance. */
export interface NewInstance {
    name: string;
    version: string;
    minecraftVersion: string;
    loader: ModLoader;
    loaderVersion?: string;
}

/** Shown names of the mod loaders, they are not translated. */
export const loaderNames: Record<ModLoader, string> = {
    VANILLA: "Vanilla",
    FABRIC: "Fabric",
    QUILT: "Quilt",
    FORGE: "Forge",
    NEOFORGE: "NeoForge"
};

/** All instances, shared by every component of the library. */
const instances = ref<LocalInstance[]>([]);
const loaded = ref(false);
const failed = ref(false);

/** Loads the instances again from the backend. */
export async function refreshInstances() {
    if (!hasBackend()) {
        loaded.value = true;
        return;
    }
    try {
        instances.value = await ipcInvoke<LocalInstance[]>("instances.list");
        failed.value = false;
    } catch {
        failed.value = true;
    } finally {
        loaded.value = true;
    }
}

/** Returns the shared instance list and loads it on first use. */
export function useInstances() {
    if (!loaded.value) {
        void refreshInstances();
    }
    return {instances, loaded, failed};
}

/** How often the library looks for instances that were added or removed outside of the app, in milliseconds. */
const SYNC_INTERVAL = 5000;

/**
 * Keeps the shared instance list in line with the instance folders while the component is mounted: it reloads
 * when the component appears, when the window gets the focus again and regularly while the page is visible.
 */
export function useInstanceSync() {
    let timer: number | undefined;

    function refreshIfVisible(): void {
        if (document.visibilityState === "visible") {
            void refreshInstances();
        }
    }

    onMounted(() => {
        void refreshInstances();
        window.addEventListener("focus", refreshIfVisible);
        timer = window.setInterval(refreshIfVisible, SYNC_INTERVAL);
    });

    onUnmounted(() => {
        window.removeEventListener("focus", refreshIfVisible);
        if (timer !== undefined) {
            window.clearInterval(timer);
        }
    });
}

/** Creates an instance and adds it to the shared list. */
export async function createInstance(values: NewInstance) {
    const instance = await ipcInvoke<LocalInstance>("instances.create", values);
    await refreshInstances();
    return instance;
}

/** Deletes an instance with all its files and removes it from the shared list. */
export async function deleteInstance(id: string) {
    await ipcInvoke("instances.delete", {id});
    await refreshInstances();
}

/** Returns the Minecraft versions the loader supports, newest first. */
export function gameVersions(loader: ModLoader) {
    return ipcInvoke<GameVersion[]>("instances.versions", {loader});
}

/** The settings every instance has. An instance can override each of them, the others use the defaults. */
export interface InstanceValues {
    fullscreen: boolean;
    /** The window width in pixels, 0 for the game default. */
    width: number;
    /** The window height in pixels, 0 for the game default. */
    height: number;
    /** The maximum memory in MB. */
    memory: number;
    jvmArguments: string;
    environmentArguments: string;
    minimizeOnStart: boolean;
    restoreOnExit: boolean;
}

/** The name of one instance setting. */
export type InstanceField = keyof InstanceValues;

/** What the backend knows about the settings of all instances or of one instance. */
export interface InstanceSettingsData {
    defaults: InstanceValues;
    /** The values the instance changes, null when the default settings were asked for. */
    overrides: Partial<InstanceValues> | null;
    /** The folder the user chose for new instances, null if none. */
    path: string | null;
    /** The folder used when the user chose none. */
    defaultPath: string;
}

/** Lets the user choose the folder for new instances. Returns the folder, or null if the dialog was cancelled. */
export function chooseInstancePath() {
    return ipcInvoke<string | null>("instances.choosePath");
}

/** Uses the folder of the app for new instances again. */
export function resetInstancePath() {
    return ipcInvoke("instances.resetPath");
}

/**
 * Loads and changes the settings of one instance, or the default settings of all instances when no id is given.
 * An instance shows its own value if it has one and the default otherwise.
 */
export function useInstanceSettings(instance: () => string | undefined) {
    const data = ref<InstanceSettingsData>();
    const failed = ref(false);

    async function load() {
        if (!hasBackend()) return;
        try {
            data.value = await ipcInvoke<InstanceSettingsData>("instances.settings", {id: instance()});
            failed.value = false;
        } catch {
            failed.value = true;
        }
    }

    /** Returns the value in use, undefined until the settings are loaded. */
    function value<K extends InstanceField>(field: K): InstanceValues[K] | undefined {
        if (!data.value) return undefined;
        const own = data.value.overrides?.[field];
        if (own !== undefined) {
            return own as InstanceValues[K];
        }
        return data.value.defaults[field];
    }

    /** Returns whether the instance changes this setting. Always false for the default settings. */
    function overridden(field: InstanceField) {
        return data.value?.overrides?.[field] !== undefined;
    }

    /** Saves a value. Null uses the default again (for the defaults: the built-in value). */
    async function save(field: InstanceField, newValue: unknown) {
        try {
            data.value = await ipcInvoke<InstanceSettingsData>("instances.setting", {
                id: instance(),
                field: field,
                value: newValue
            });
            failed.value = false;
        } catch {
            failed.value = true;
            await load();
        }
    }

    function reset(field: InstanceField) {
        return save(field, null);
    }

    watch(instance, load, {immediate: true});
    return {data, failed, load, value, overridden, save, reset};
}

/** What an instance is doing: its game is being installed, it is running, or it could not start or ended with an error. */
export type InstanceState = "PREPARING" | "RUNNING" | "FAILED";

const states = ref<Record<string, InstanceState>>({});

/** How an instance is started. */
export interface LaunchOptions {
    /** `true` to start with the default settings instead of the ones of the instance. */
    defaults?: boolean;
    /** `true` to start one more game of a running instance, the running ones keep running. */
    again?: boolean;
}

/** Starts an instance. Checks the account first and rejects with status 401 if no account is signed in. */
export function launchInstance(id: string, options: LaunchOptions = {}) {
    return ipcInvoke("instances.launch", {id, ...options});
}

/**
 * Stops all games of an instance and starts it again, or starts it if it doesn't run. Rejects with status 401 if no
 * account is signed in.
 */
export function restartInstance(id: string, defaults = false) {
    return ipcInvoke("instances.restart", {id, defaults});
}

/** Stops all running games of an instance. They get some seconds to quit, then they are killed. */
export function stopInstance(id: string) {
    return ipcInvoke("instances.stop", {id});
}

/** Opens the game directory of an instance in the file manager, or the folder for new instances without an id. */
export function openInstanceFolder(id?: string) {
    return ipcInvoke("instances.folder", {id});
}

async function refreshStates() {
    if (!hasBackend()) return;
    try {
        states.value = await ipcInvoke<Record<string, InstanceState>>("instances.status");
    } catch {
        // The next poll tries again
    }
}

/**
 * Follows what the instances are doing. Polls every second while a game is being installed or running and
 * slowly otherwise, as long as the component that uses it exists.
 */
export function useInstanceStates() {
    let timer: ReturnType<typeof setTimeout> | undefined;
    let active = false;

    function schedule() {
        if (!active) return;
        clearTimeout(timer);
        const busy = Object.values(states.value).some(state => state !== "FAILED");
        let delay = 5000;
        if (busy && !document.hidden) {
            delay = 1000;
        }
        timer = setTimeout(poll, delay);
    }

    async function poll() {
        await refreshStates();
        schedule();
    }

    /** Asks the backend right now, for example after starting a game. */
    async function refresh() {
        await refreshStates();
        schedule();
    }

    onMounted(() => {
        active = true;
        void poll();
    });
    onUnmounted(() => {
        active = false;
        clearTimeout(timer);
    });
    return {states, refresh};
}

import {onMounted, onUnmounted, ref, watch, type InjectionKey, type Ref, onActivated, onDeactivated} from "vue";
import {hasBackend, ipcInvoke} from "./api";
import {localFileUrl} from "./localFiles";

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
    /**
     * The pictures chosen in the app by kind, each with the time it was changed. They win over the addresses in
     * `style`, see {@link useInstanceImages}.
     */
    localStyle: Partial<Record<InstanceImageKind, number>>;
}

/** The pictures of an instance. */
export type InstanceImageKind = "icon" | "logo" | "thumbnail" | "background";

/** The kinds of pictures, in the order they are shown. */
export const INSTANCE_IMAGE_KINDS: readonly InstanceImageKind[] = ["icon", "logo", "thumbnail", "background"];

/**
 * The metadata that can be changed, see `InstanceChanges` in the backend: a field that is there is changed, `null`
 * removes an optional value. A new `id` renames the game directory.
 */
export interface InstanceChanges {
    id?: string;
    name?: string;
    owner?: string | null;
    contributors?: string[];
    summary?: string | null;
    description?: string | null;
    additionalTags?: string[];
    environment?: ZyndexEnvironment | null;
    hidden?: boolean;
    style?: Partial<Record<"iconUrl" | "logoUrl" | "thumbnailUrl" | "backgroundUrl", string | null>> | null;
    version?: string;
    versionType?: ZyndexVersionType;
    publisher?: string | null;
    downloadUrl?: string | null;
    minimumJavaVersion?: number | null;
    archiveFormat?: string | null;
    autoUpdate?: boolean;
    editable?: boolean;
    minecraftVersion?: string;
    loader?: ModLoader;
    loaderVersion?: string | null;
}

/** The versions of a mod loader for one Minecraft version. */
export interface LoaderVersions {
    /** Newest first. */
    versions: string[];
    /** The version installed when none is chosen, null for Vanilla or if unknown. */
    recommended: string | null;
}

/**
 * Changes the metadata of an instance. The shared list shows the changed instance at once and is loaded again in the
 * background. Rejects with status 400 for an invalid value.
 *
 * @param id        the id of the instance
 * @param changes   the changes
 * @param onUpdated called right when the list shows the changed instance, before the page is drawn again; a component
 *                  that follows a new id has to switch to it here, otherwise it shows no instance for a moment
 */
export async function updateInstance(id: string, changes: InstanceChanges, onUpdated?: (instance: LocalInstance) => void) {
    listGeneration++;
    const instance = await ipcInvoke<LocalInstance>("instances.update", {id, values: changes});
    listGeneration++;
    instances.value = instances.value.map(entry => entry.id === id ? instance : entry);
    onUpdated?.(instance);
    void refreshInstances();
    return instance;
}

/** Returns the versions of a mod loader for a Minecraft version, newest first, and the recommended one. */
export function loaderVersions(loader: ModLoader, minecraftVersion: string) {
    return ipcInvoke<LoaderVersions>("instances.loaderVersions", {loader, minecraftVersion});
}

/** Lets the user choose a picture of an instance with the file dialog. Resolves with null if it was cancelled. */
export async function chooseInstanceImage(id: string, kind: InstanceImageKind) {
    const instance = await ipcInvoke<LocalInstance | null>("instances.chooseImage", {id, kind});
    await refreshInstances();
    return instance;
}

/** A picture chosen before the instance exists, see {@link pickInstanceImage}. */
export interface PickedImage {
    /** Identifies the choice for {@link applyPickedImage}. */
    token: string;
    /** The picture as a `data:` address. */
    preview: string;
}

/**
 * Lets the user choose a picture with the file dialog before the instance exists, for example in the creator.
 * Resolves with null if the dialog was cancelled.
 */
export function pickInstanceImage() {
    return ipcInvoke<PickedImage | null>("instances.pickImage");
}

/** Copies a picture chosen with {@link pickInstanceImage} into an instance. */
export function applyPickedImage(id: string, kind: InstanceImageKind, token: string) {
    return ipcInvoke<LocalInstance>("instances.useImage", {id, kind, token});
}

/** Changes one game setting of an instance, null uses the default again. */
export function saveInstanceSetting(id: string, field: InstanceField, value: unknown) {
    return ipcInvoke<InstanceSettingsData>("instances.setting", {id, field, value});
}

/** Removes a picture chosen in the app, the address in the metadata is used again. */
export async function removeInstanceImage(id: string, kind: InstanceImageKind) {
    const instance = await ipcInvoke<LocalInstance>("instances.removeImage", {id, kind});
    await refreshInstances();
    return instance;
}

/** The pictures chosen in the app as `data:` addresses, by `id|kind|changed`. */
const imageCache = new Map<string, Promise<string | null>>();

/**
 * @param id      the id of the instance
 * @param kind    the kind of picture
 * @param changed when the picture was changed, a new time loads it again
 * @returns the address of the picture: in the native windows the file through the app scheme (with the time as its
 * version), otherwise an object URL of what IPC sends; null if there is none
 */
function localImage(id: string, kind: InstanceImageKind, changed: number): Promise<string | null> {
    const file = localFileUrl("style", id, kind, changed);
    if (file) return Promise.resolve(file);
    const key = id + "|" + kind + "|" + changed;
    let image = imageCache.get(key);
    if (!image) {
        image = ipcInvoke<string | null>("instances.image", {id, kind}).then(data => data ? objectUrl(data) : null).catch(() => null);
        imageCache.set(key, image);
    }
    return image;
}

/** How long a picture address isn't asked from its server again, in milliseconds. An unreachable server is retried then. */
const IMAGE_REFRESH_INTERVAL = 10 * 60 * 1000;

/** When the picture of an address was last asked from its server. */
const refreshedImages = new Map<string, number>();

/** Counts the pictures that came new from a server; the instances reload their pictures then. */
const imageRevision = ref(0);

/**
 * @param url a picture address of the metadata
 * @returns the picture from the cache as a `data:` address, null if it isn't cached or the address can't be cached
 */
async function cachedImage(url: string): Promise<string | null> {
    const data = await ipcInvoke<string | null>("instances.cachedImage", {url}).catch(() => null);
    if (!data) return null;
    const known = cachedObjectUrls.get(url);
    if (known && known.size === data.length) return known.url;
    if (known) URL.revokeObjectURL(known.url);
    const created = objectUrl(data);
    cachedObjectUrls.set(url, {size: data.length, url: created});
    return created;
}

/** The object URLs of cached metadata pictures by address, with the length of the data they were made from. */
const cachedObjectUrls = new Map<string, { size: number; url: string }>();

/**
 * Turns a `data:` picture into an object URL. Large pictures as `data:` text in CSS (backgrounds) are slow and are
 * sometimes not drawn at all; an object URL is short and the browser keeps the bytes once.
 *
 * @param data a `data:` address
 * @returns an object URL, or the address itself if it isn't base64 `data:`
 */
function objectUrl(data: string): string {
    const comma = data.indexOf(",");
    const head = data.slice(0, comma);
    if (!data.startsWith("data:") || comma < 0 || !head.endsWith(";base64")) return data;
    try {
        const binary = atob(data.slice(comma + 1));
        const bytes = new Uint8Array(binary.length);
        for (let index = 0; index < binary.length; index++) {
            bytes[index] = binary.charCodeAt(index);
        }
        return URL.createObjectURL(new Blob([bytes], {type: head.slice(5, -7)}));
    } catch {
        return data;
    }
}

/**
 * Loads a picture address into the cache in the background, at most every ten minutes. If the server has a different
 * picture than the cache, the instances show it afterwards. An unreachable server changes nothing.
 *
 * @param url a picture address of the metadata
 */
function refreshImage(url: string) {
    const last = refreshedImages.get(url);
    if (!hasBackend() || (last !== undefined && Date.now() - last < IMAGE_REFRESH_INTERVAL)) {
        return;
    }
    refreshedImages.set(url, Date.now());
    ipcInvoke<{ changed: boolean }>("instances.refreshImage", {url})
        .then(result => {
            if (result.changed) {
                imageRevision.value++;
            }
        })
        .catch(() => refreshedImages.delete(url));
}

/** The address field of the style for each kind of picture. */
const STYLE_FIELDS: Record<InstanceImageKind, keyof ZyndexStyle> = {
    icon: "iconUrl",
    logo: "logoUrl",
    thumbnail: "thumbnailUrl",
    background: "backgroundUrl"
};

/**
 * The pictures of an instance to show: a picture chosen in the app wins over the address in its metadata.
 *
 * @param instance gives the instance, undefined while there is none
 * @param kinds the kinds of pictures to load, all of them by default; the others stay null
 * @returns a reactive address per kind of picture, null where there is none
 */
export function useInstanceImages(instance: () => LocalInstance | undefined, kinds: readonly InstanceImageKind[] = INSTANCE_IMAGE_KINDS) {
    const images = ref<Record<InstanceImageKind, string | null>>({icon: null, logo: null, thumbnail: null, background: null});
    let request = 0;
    let shownId: string | undefined;

    async function load() {
        const current = instance();
        const mine = ++request;
        if (current?.id !== shownId) {
            shownId = current?.id;
            images.value = {icon: null, logo: null, thumbnail: null, background: null};
        }
        const result: Record<InstanceImageKind, string | null> = {icon: null, logo: null, thumbnail: null, background: null};
        if (current) {
            await Promise.all(kinds.map(async kind => {
                const changed = current.localStyle?.[kind];
                const local = changed !== undefined ? await localImage(current.id, kind, changed) : null;
                const url = current.style?.[STYLE_FIELDS[kind]] ?? null;
                if (local !== null || !url) {
                    result[kind] = local;
                    return;
                }
                const cached = await cachedImage(url);
                result[kind] = cached ?? url;
                refreshImage(url);
            }));
        }
        if (mine === request) {
            images.value = result;
        }
    }

    watch(() => {
        const current = instance();
        return current ? JSON.stringify([current.id, current.localStyle, current.style, imageRevision.value]) : "";
    }, () => void load(), {immediate: true});
    return images;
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

/**
 * Counts the loads of the list and the changes made in the app. A load only shows its result if nothing happened since
 * it started, so a slow load from before a change can't bring back the old values.
 */
let listGeneration = 0;

/** Loads the instances again from the backend. */
export async function refreshInstances() {
    if (!hasBackend()) {
        loaded.value = true;
        return;
    }
    const generation = ++listGeneration;
    try {
        const list = await ipcInvoke<LocalInstance[]>("instances.list");
        if (generation !== listGeneration) {
            return;
        }
        const merged = keepUnchanged(instances.value, list);
        if (merged !== instances.value) {
            instances.value = merged;
        }
        failed.value = false;
    } catch {
        failed.value = true;
    } finally {
        loaded.value = true;
    }
}

/** The last JSON of each shown instance by id, to see which ones changed. */
const instanceJson = new Map<string, string>();

/**
 * Keeps the objects of instances that didn't change, so pages that poll the list don't draw everything again.
 *
 * @param previous the shown list
 * @param next     the list the backend sent
 * @returns the previous list if nothing changed, otherwise a list with the unchanged objects of the previous one
 */
function keepUnchanged(previous: LocalInstance[], next: LocalInstance[]): LocalInstance[] {
    const byId = new Map(previous.map(entry => [entry.id, entry]));
    let changed = previous.length !== next.length;
    const merged = next.map((entry, index) => {
        const json = JSON.stringify(entry);
        const old = byId.get(entry.id);
        if (old && instanceJson.get(entry.id) === json) {
            if (previous[index] !== old) changed = true;
            return old;
        }
        instanceJson.set(entry.id, json);
        changed = true;
        return entry;
    });
    for (const id of [...instanceJson.keys()]) {
        if (!next.some(entry => entry.id === id)) instanceJson.delete(id);
    }
    return changed ? merged : previous;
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

    function start(): void {
        stop();
        void refreshInstances();
        window.addEventListener("focus", refreshIfVisible);
        timer = window.setInterval(refreshIfVisible, SYNC_INTERVAL);
    }

    function stop(): void {
        window.removeEventListener("focus", refreshIfVisible);
        if (timer !== undefined) {
            window.clearInterval(timer);
            timer = undefined;
        }
    }

    onMounted(start);
    onActivated(start);
    onDeactivated(stop);
    onUnmounted(stop);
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
    /** Copies the files a pack update changes first and puts them back if the update fails. */
    backupBeforeUpdate: boolean;
    /** Pack files the user deleted come back with the next update. */
    restoreRemovedPackFiles: boolean;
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
export type InstanceState = "PREPARING" | "RUNNING" | "FAILED" | "UPDATING";

const states = ref<Record<string, InstanceState>>({});

/** The numbers of the running games by instance id, ascending. An instance can run more than once. */
const games = ref<Record<string, number[]>>({});

/** How an instance is started. */
export interface LaunchOptions {
    /** `true` to start with the default settings instead of the ones of the instance. */
    defaults?: boolean;
    /** `true` to start one more game of a running instance, the running ones keep running. */
    again?: boolean;
    /** The folder of a world in `saves` to open right after the start, see {@link joinsWorlds}. */
    world?: string;
    /** The address of a server to join right after the start. */
    server?: string;
    /** `true` once the user was asked about a newer Minecraft version of the pack for this start; not sent. */
    upgradeAsked?: boolean;
}

/**
 * Tells whether a Minecraft version can open a world right after the start (Quick Play, 1.20 and newer).
 *
 * @param minecraftVersion the Minecraft version, for example `1.21.4` or `26.4`
 * @returns `true` if worlds can be opened directly
 */
export function joinsWorlds(minecraftVersion: string): boolean {
    const match: RegExpExecArray | null = /^(\d+)\.(\d+)/.exec(minecraftVersion);
    if (!match) {
        return false;
    }
    const major: number = Number(match[1]);
    return major > 1 || Number(match[2]) >= 20;
}

/** Starts the shown instance the way the play button does, so the login and the state work the same. */
export type InstanceLauncher = (options: LaunchOptions) => void;

/**
 * Opens the search inside the instance view: the kind of project, the option keys to select (version, loader) and the
 * instance to install into. Provided by `LibraryInstanceView`; without it the content lists open a search tab.
 */
export const INSTANCE_SEARCH: InjectionKey<(kind: string, tags: string[]) => void> = Symbol("instanceSearch");

/** The key under which the instance view provides its {@link InstanceLauncher}. */
export const INSTANCE_LAUNCHER: InjectionKey<{ launch: InstanceLauncher; busy: Ref<boolean> }> = Symbol("instanceLauncher");

/** Starts an instance. Checks the account first and rejects with status 401 if no account is signed in. */
export function launchInstance(id: string, options: LaunchOptions = {}) {
    return ipcInvoke("instances.launch", {id, defaults: options.defaults, again: options.again, world: options.world, server: options.server});
}

/**
 * Stops all games of an instance and starts it again, or starts it if it doesn't run. Rejects with status 401 if no
 * account is signed in.
 */
export function restartInstance(id: string, defaults = false) {
    return ipcInvoke("instances.restart", {id, defaults});
}

/**
 * Stops one or all running games of an instance. They get some seconds to quit, then they are killed.
 *
 * @param id   the id of the instance
 * @param game the number of one game, see {@link useInstanceStates}; all games without it
 */
export function stopInstance(id: string, game?: number) {
    return ipcInvoke("instances.stop", {id, game});
}

/**
 * The description of an instance as Markdown: `file` is the `nexAbout.md` in its game directory, `description` and
 * `summary` come from its metadata, `none` means there is no text.
 */
export interface InstanceAbout {
    source: "file" | "description" | "summary" | "none";
    markdown: string;
}

/** Loads the description of an instance: its `nexAbout.md`, otherwise the description, otherwise the summary. */
export function instanceAbout(id: string) {
    return ipcInvoke<InstanceAbout>("instances.about", {id});
}

/** Writes the `nexAbout.md` of an instance, it is shown instead of the description of the metadata. */
export function saveInstanceAbout(id: string, markdown: string) {
    return ipcInvoke<InstanceAbout>("instances.saveAbout", {id, markdown});
}

/** Opens the game directory of an instance in the file manager, or the folder for new instances without an id. */
export function openInstanceFolder(id?: string) {
    return ipcInvoke("instances.folder", {id});
}

async function refreshStates() {
    if (!hasBackend()) return;
    try {
        const [status, running] = await Promise.all([
            ipcInvoke<Record<string, InstanceState>>("instances.status"),
            ipcInvoke<Record<string, number[]>>("instances.games")
        ]);
        if (JSON.stringify(status) !== JSON.stringify(states.value)) states.value = status;
        if (JSON.stringify(running) !== JSON.stringify(games.value)) games.value = running;
    } catch {
        // The next poll tries again
    }
}

/** The timer of the shared state polling. */
let stateTimer: ReturnType<typeof setTimeout> | undefined;

/** How many shown components follow the states. */
let stateUsers = 0;

/** Plans the next state poll: every second while something runs and the window is visible, else every 5 seconds. */
function scheduleStates(): void {
    clearTimeout(stateTimer);
    if (stateUsers === 0) return;
    const busy = Object.values(states.value).some(state => state !== "FAILED");
    stateTimer = setTimeout(pollStates, busy && !document.hidden ? 1000 : 5000);
}

/** Asks the backend and plans the next poll. */
async function pollStates(): Promise<void> {
    await refreshStates();
    scheduleStates();
}

/**
 * What an instance does as last asked, for places that aren't components, like a right-click menu. The values are
 * only fresh while a component uses {@link useInstanceStates}.
 *
 * @param id the id of the instance
 * @returns its state (`undefined` while it doesn't do anything) and the numbers of its running games
 */
export function instanceRunState(id: string): { state: InstanceState | undefined; games: number[] } {
    return {state: states.value[id], games: games.value[id] ?? []};
}

/** Asks the backend what the instances do right now, for example after a game was started from a menu. */
export function refreshInstanceStates(): Promise<void> {
    return refreshStates();
}

/**
 * Follows what the instances are doing. Polls every second while a game is being installed or running and
 * slowly otherwise, as long as a component that uses it is shown; all components share one poll.
 */
export function useInstanceStates() {
    let active = false;

    /** Asks the backend right now, for example after starting a game. */
    async function refresh() {
        await pollStates();
    }

    function start(): void {
        if (active) return;
        active = true;
        if (++stateUsers === 1) void pollStates();
    }

    function stop(): void {
        if (!active) return;
        active = false;
        if (--stateUsers === 0) clearTimeout(stateTimer);
    }

    onMounted(start);
    onActivated(start);
    onDeactivated(stop);
    onUnmounted(stop);
    return {states, games, refresh};
}

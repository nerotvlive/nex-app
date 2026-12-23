import {ref} from 'vue';
import {ipcInvoke} from './api';
import type {ContentSource} from './content';
import {refreshInstances, type ModLoader} from './instances';
import {contentChanged, markInstall} from './content';

/** A file of a pack the user has to download by hand, because the platform doesn't let apps download it. */
export interface BlockedFile {
    /** The file name. */
    fileName: string;
    /** The name of its project. */
    projectName: string;
    /** The page to download it from, `null` if unknown. */
    url: string | null;
    /** Where it goes in the game directory. */
    target: string;
    /** The expected SHA-1, `null` if unknown. */
    sha1: string | null;
}

/** The platforms packs are installed from. */
export type PackSource = ContentSource | 'nex' | `zyndex-${string}`;

/** What an instance was installed from, see `PackLink`. */
export interface PackLink {
    /** The platform. */
    source: PackSource;
    /** The project. */
    projectId: string;
    /** The installed version (Modrinth, NEX) or file (CurseForge). */
    versionId: string;
    /** The installed version as people read it. */
    versionNumber: string;
    /** The name of the pack. */
    title: string;
    /** The page of the pack, `null` if unknown. */
    url: string | null;
    /** The icon of the pack, `null` without one. */
    iconUrl: string | null;
    /** When the version was installed, in milliseconds. */
    installed: number;
    /** The files the pack brought, relative to the game directory. */
    files: string[];
    /** Files the user still has to download by hand. */
    blocked: BlockedFile[];
    /** The newest version for the installed Minecraft version found by the last check, `null` before a check or if it is installed. */
    update: PackUpdate | null;
    /** The newest version for a newer Minecraft version, only installed when the user asks; `null` if there is none. */
    upgrade?: PackUpdate | null;
    /** How new versions are installed, `null` for the default `start`. */
    updateMode: PackUpdateMode | null;
}

/** A newer version of a pack. */
export interface PackUpdate {
    /** The version (Modrinth) or file (CurseForge). */
    versionId: string;
    /** The version as people read it. */
    versionNumber: string;
    /** When it was found, in milliseconds. */
    checked: number;
    /** The Minecraft version of the found version, `null` if it is the installed one. */
    minecraftVersion?: string | null;
}

/** How new versions of a pack are installed: before the next start, after asking, or right away in the background. */
export type PackUpdateMode = 'start' | 'ask' | 'background';

/** What the user chose for a new pack instance; empty values fall back to the values of the pack. */
export interface PackInstallRequest {
    /** The platform. */
    source: PackSource;
    /** The project. */
    projectId: string;
    /** The version (Modrinth, NEX) or file (CurseForge). */
    versionId: string;
    /** The name of the instance, empty for the name of the pack. */
    name?: string;
    /** `true` to allow editing the metadata, off by default. */
    editable?: boolean;
    /** `true` to follow new versions of the pack, on by default. */
    autoUpdate?: boolean;
}

/** The installed pack. */
export interface PackInstallResult {
    /** The id of the new instance. */
    instanceId: string;
    /** Files the user has to download by hand. */
    blocked: BlockedFile[];
}

/**
 * Installs a modpack as a new instance; resolves when it is ready (the download manager shows the progress).
 *
 * @param request what to install and how
 * @returns the new instance and the files the user has to download by hand
 */
export const installPack = async (request: PackInstallRequest): Promise<PackInstallResult> => {
    const key: string = `pack:${request.source}:${request.projectId}`;
    markInstall(key, true);
    try {
        const result = await ipcInvoke<PackInstallResult>('packs.install', {...request, name: request.name?.trim() || undefined});
        await refreshInstances();
        return result;
    } finally {
        markInstall(key, false);
    }
};

/**
 * @param id an instance
 * @returns what it was installed from, `null` if it isn't linked to a pack
 */
export const packInfo = (id: string): Promise<PackLink | null> => ipcInvoke<PackLink | null>('packs.info', {id});

/**
 * Looks for the files the user downloaded by hand in the downloads folder and takes them over.
 *
 * @param id an instance
 * @returns the files that are still missing and the folder that was searched
 */
export const resolveBlockedFiles = (id: string): Promise<{ remaining: BlockedFile[]; folder: string }> => ipcInvoke('packs.resolveBlocked', {id});

/** Opens the downloads folder of the user. */
export const openDownloadsFolder = (): Promise<void> => ipcInvoke<void>('packs.openDownloads', {});

/**
 * Looks for a newer version of the pack of an instance; a check younger than an hour is reused unless forced.
 *
 * @param id    the instance
 * @param force `true` to ask the platform in any case
 * @returns the link with the found update, `null` if the instance isn't linked
 */
export const checkPack = (id: string, force: boolean = false): Promise<PackLink | null> => ipcInvoke<PackLink | null>('packs.check', {id, force});

/**
 * Installs another version of the pack of an instance; resolves when it is done.
 *
 * @param id        the instance
 * @param versionId the version, the found update without it
 * @returns the files the user has to download by hand
 */
export const updatePack = async (id: string, versionId?: string): Promise<PackInstallResult> => {
    try {
        const result = await ipcInvoke<PackInstallResult>('packs.update', {id, versionId});
        contentChanged(id);
        return result;
    } finally {
        packRevision.value++;
    }
};

/** Counts the pack updates and mode changes made in the app, so views that show a pack link can load it again. */
export const packRevision = ref(0);

/**
 * Chooses how new versions of the pack of an instance are installed.
 *
 * @param id   the instance
 * @param mode the mode
 * @returns the changed link
 */
export const setPackUpdateMode = async (id: string, mode: PackUpdateMode): Promise<PackLink> => {
    const link: PackLink = await ipcInvoke<PackLink>('packs.mode', {id, mode});
    packRevision.value++;
    return link;
};

/**
 * Repairs an instance: the files of its pack are downloaded again where they are missing or broken, then the game is
 * installed again in the background.
 *
 * @param id the instance
 * @returns the files the user has to download by hand
 */
export const repairInstance = (id: string): Promise<BlockedFile[]> => ipcInvoke<BlockedFile[]>('packs.repair', {id});

/** The formats an instance can be exported as. */
export type PackExportFormat = 'nexpack' | 'mrpack' | 'curseforge';

/** What an export wrote. */
export interface PackExportResult {
    /** The written file. */
    file: string;
    /** How many files are only referenced. */
    referenced: number;
    /** How many files are inside the pack. */
    included: number;
}

/**
 * Lets the user choose a `.mrpack`, CurseForge `.zip` or `.nexpack` file and imports it as a new instance.
 *
 * @returns the new instance and the files to download by hand, `null` if the dialog was cancelled
 */
export const importPackFile = async (): Promise<PackInstallResult | null> => {
    const result = await ipcInvoke<PackInstallResult | null>('packs.import', {});
    if (result) await refreshInstances();
    return result;
};

/**
 * Lets the user choose where to save an instance as a modpack file and writes it.
 *
 * @param id      the instance
 * @param format  the format
 * @param include the top level files and folders to put into the pack, the default ones without it
 * @returns what was written, `null` if the dialog was cancelled
 */
export const exportPack = (id: string, format: PackExportFormat, include?: string[]): Promise<PackExportResult | null> => ipcInvoke<PackExportResult | null>('packs.export', {id, format, include});

/** A file or folder of the game directory that can be exported. */
export interface PackExportEntry {
    /** The name. */
    name: string;
    /** `true` for a folder. */
    folder: boolean;
    /** The size in bytes, of all files for a folder. */
    size: number;
    /** `true` if it is exported by default. */
    selected: boolean;
}

/**
 * @param id     the instance
 * @param format the format
 * @param path   a folder in the game directory with `/`, the game directory itself if omitted
 * @returns the files and folders of the folder that can be exported
 */
export const exportEntries = (id: string, format: PackExportFormat, path?: string): Promise<PackExportEntry[]> => ipcInvoke<PackExportEntry[]>('packs.exportEntries', {id, format, path: path ?? null});

/** The modpack an instance of another launcher was installed from. */
export interface ForeignPack {
    /** `modrinth` or `curseforge`. */
    source: ContentSource;
    /** The project. */
    projectId: string;
    /** The installed version (Modrinth) or file (CurseForge). */
    versionId: string;
    /** The version as people read it, `null` if unknown. */
    versionNumber: string | null;
    /** The name of the pack, `null` if unknown. */
    title: string | null;
}

/** An instance of another launcher. */
export interface ForeignInstance {
    /** The id of its launcher. */
    launcher: string;
    /** The name in that launcher. */
    name: string;
    /** The game directory. */
    folder: string;
    /** The folder of the instance in the launcher. */
    root: string;
    /** The Minecraft version, `null` if it couldn't be found out. */
    minecraft: string | null;
    /** The mod loader. */
    loader: ModLoader;
    /** The version of the mod loader, `null` for the recommended one. */
    loaderVersion: string | null;
    /** The icon as a `data:` or `https:` address, `null` without one. */
    icon: string | null;
    /** How many mods it has. */
    mods: number;
    /** When it was last played in milliseconds, `null` if unknown. */
    lastPlayed: number | null;
    /** The modpack it was installed from, `null` if none. */
    pack: ForeignPack | null;
    /** `true` if it can be moved out of its launcher. */
    movable: boolean;
    /** The NEX instance it was imported into, `null` if it wasn't. */
    imported: string | null;
}

/** Another launcher with its instances. */
export interface ForeignLauncher {
    /** For example `curseforge`, `modrinth`, `prism`, `multimc`, `technic`, `minecraft` or `custom`. */
    id: string;
    /** The name of the launcher, or of the folder the user added. */
    name: string;
    /** Where its instances are. */
    folder: string;
    /** `true` for a folder the user added. */
    added: boolean;
    /** Its instances. */
    instances: ForeignInstance[];
}

/** How a launcher looks in the lists: its color, the text color on it and its icon. */
export interface LauncherStyle {
    /** The background color. */
    color: string;
    /** The color of the icon on the background. */
    text: string;
    /** The Bootstrap icon class. */
    icon: string;
}

/** The colors and icons of the launchers, like the colors of the search sources. */
const LAUNCHER_STYLES: Record<string, LauncherStyle> = {
    curseforge: {color: "#f16436", text: "#ffffff", icon: "bi-fire"},
    modrinth: {color: "#1bd96a", text: "#0b2b17", icon: "bi-box-seam"},
    prism: {color: "#9d7ad8", text: "#ffffff", icon: "bi-gem"},
    multimc: {color: "#6a9c3a", text: "#ffffff", icon: "bi-grid-3x3"},
    technic: {color: "#e2382e", text: "#ffffff", icon: "bi-gear-wide-connected"},
    minecraft: {color: "#3c8527", text: "#ffffff", icon: "bi-box"},
    custom: {color: "var(--zyn-accent)", text: "#ffffff", icon: "bi-folder"}
};

/**
 * @param id the id of a launcher, see {@link ForeignLauncher.id}
 * @returns its color and icon, the ones of a folder for unknown launchers
 */
export const launcherStyle = (id: string): LauncherStyle => LAUNCHER_STYLES[id] ?? LAUNCHER_STYLES.custom!;

/** How an instance of another launcher is taken over. */
export type ImportMode = 'copy' | 'move' | 'link';

/** @returns the other launchers that have instances on this computer */
export const listLaunchers = (): Promise<ForeignLauncher[]> => ipcInvoke<ForeignLauncher[]>('imports.launchers', {});

/**
 * Lets the user choose a folder to search for instances, for example a portable launcher.
 *
 * @returns the launchers with the new folder, `null` if the dialog was cancelled
 */
export const addImportFolder = (): Promise<ForeignLauncher[] | null> => ipcInvoke<ForeignLauncher[] | null>('imports.addFolder', {});

/**
 * @param folder a folder the user added
 * @returns the launchers without it
 */
export const removeImportFolder = (folder: string): Promise<ForeignLauncher[]> => ipcInvoke<ForeignLauncher[]>('imports.removeFolder', {folder});

/**
 * Imports an instance of another launcher; all values come from the launcher.
 *
 * @param folder the game directory of the instance
 * @param mode   how it is taken over
 * @returns the id of the new instance
 */
export const importLauncherInstance = async (folder: string, mode: ImportMode): Promise<string> => {
    const result = await ipcInvoke<{ id: string }>('imports.launcher', {folder, mode});
    await refreshInstances();
    return result.id;
};

declare global {
    interface Window {
        /** Called by the backend when the app was opened with modpack files while it runs. */
        nexPackFilesPending?: () => void;
    }
}

/** A modpack file the app was opened with, for example by a double click in the file manager. */
export interface PendingPackFile {
    /** The path of the file. */
    path: string;
    /** The file name. */
    name: string;
}

/** @returns the modpack files the app was opened with since the last call */
export const pendingPackFiles = (): Promise<PendingPackFile[]> => ipcInvoke<PendingPackFile[]>('packs.pendingFiles', {});

/**
 * Imports a modpack file the app was opened with.
 *
 * @param path the path as `pendingPackFiles` gave it
 * @returns the new instance and the files to download by hand
 */
export const importPendingPack = async (path: string): Promise<PackInstallResult> => {
    const result = await ipcInvoke<PackInstallResult>('packs.importFile', {path});
    await refreshInstances();
    return result;
};

/** The key that remembers, per instance, the version for a newer Minecraft version the user didn't want. */
const DECLINED_UPGRADES_KEY = 'nexapp.neo.library.declinedUpgrades';

/**
 * @returns the declined upgrades: the version of the pack per instance
 */
const readDeclinedUpgrades = (): Record<string, string> => {
    try {
        const stored: unknown = JSON.parse(localStorage.getItem(DECLINED_UPGRADES_KEY) ?? '{}');
        return stored && typeof stored === 'object' ? stored as Record<string, string> : {};
    } catch {
        return {};
    }
};

/** The declined upgrades, see {@link declineUpgrade}. */
const declinedUpgrades = ref<Record<string, string>>(readDeclinedUpgrades());

/**
 * @param id   an instance
 * @param link its pack link, `null` if it isn't linked
 * @returns the upgrade to a newer Minecraft version to offer, `null` if there is none or it was declined
 */
export const offeredUpgrade = (id: string, link: PackLink | null): PackUpdate | null => {
    const found: PackUpdate | null | undefined = link?.upgrade;
    if (!found || declinedUpgrades.value[id] === found.versionId) {
        return null;
    }
    return found;
};

/**
 * Doesn't offer an upgrade again, until a newer one is found.
 *
 * @param id        an instance
 * @param versionId the version of the upgrade
 */
export const declineUpgrade = (id: string, versionId: string): void => {
    declinedUpgrades.value = {...declinedUpgrades.value, [id]: versionId};
    try {
        localStorage.setItem(DECLINED_UPGRADES_KEY, JSON.stringify(declinedUpgrades.value));
    } catch {
        return;
    }
};

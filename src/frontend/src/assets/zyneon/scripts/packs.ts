import {ref} from 'vue';
import {ipcInvoke} from './api';
import type {ContentSource} from './content';
import {refreshInstances, type ModLoader} from './instances';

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

/** What an instance was installed from, see `PackLink`. */
export interface PackLink {
    /** The platform. */
    source: ContentSource;
    /** The project. */
    projectId: string;
    /** The installed version (Modrinth) or file (CurseForge). */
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
    /** The newest version found by the last check, `null` before a check or if it is installed. */
    update: PackUpdate | null;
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
}

/** How new versions of a pack are installed: before the next start, after asking, or right away in the background. */
export type PackUpdateMode = 'start' | 'ask' | 'background';

/** What the user chose for a new pack instance; empty values fall back to the values of the pack. */
export interface PackInstallRequest {
    /** The platform. */
    source: ContentSource;
    /** The project. */
    projectId: string;
    /** The version (Modrinth) or file (CurseForge). */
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
export const installPack = (request: PackInstallRequest): Promise<PackInstallResult> => ipcInvoke<PackInstallResult>('packs.install', {...request, name: request.name?.trim() || undefined});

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
        return await ipcInvoke<PackInstallResult>('packs.update', {id, versionId});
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
 * @param id     the instance
 * @param format the format
 * @returns what was written, `null` if the dialog was cancelled
 */
export const exportPack = (id: string, format: PackExportFormat): Promise<PackExportResult | null> => ipcInvoke<PackExportResult | null>('packs.export', {id, format});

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

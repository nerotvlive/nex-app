import {ipcInvoke} from './api';
import type {ContentSource} from './content';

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
}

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

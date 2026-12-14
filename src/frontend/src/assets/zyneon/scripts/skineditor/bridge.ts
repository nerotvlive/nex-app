import {createWebCharacter, deleteWebEntry, hasWebSkinLibrary, isWebLibraryPath, listWebLibrary, readWebFiles, renameWebEntry, saveWebFile, writeWebCharacterName, writeWebOutfit} from "./weblibrary.ts";

declare global {
    interface Window {
        skinEditorOpenFile?: (requestId: string) => Promise<unknown>;
        skinEditorSaveFile?: (requestId: string, fileName: string, base64: string, path: string | null, saveAs: boolean) => Promise<unknown>;
        skinEditorOpenFolder?: () => Promise<unknown>;
        skinEditorPendingFiles?: (requestId: string) => Promise<unknown>;
        skinEditorRecentFiles?: (requestId: string) => Promise<unknown>;
        skinEditorTouchRecent?: (requestId: string, path: string) => Promise<unknown>;
        skinEditorForgetRecent?: (requestId: string, path: string | null) => Promise<unknown>;
        skinEditorReadFile?: (requestId: string, path: string) => Promise<unknown>;
        nexSkinEditorFilesAvailable?: () => void;
        skinLibraryList?: (requestId: string) => Promise<unknown>;
        skinLibraryWrite?: (requestId: string, character: string, outfit: string, base64: string, overwrite: boolean) => Promise<unknown>;
        skinLibraryCreateCharacter?: (requestId: string, name: string) => Promise<unknown>;
        skinLibraryRename?: (requestId: string, path: string, name: string) => Promise<unknown>;
        skinLibraryDelete?: (requestId: string, path: string) => Promise<unknown>;
        skinLibraryOpenInEditor?: (...paths: string[]) => Promise<unknown>;
        skinLibraryPlayerSkin?: (requestId: string, uuid: string) => Promise<unknown>;
        skinLibraryPlayerCapes?: (requestId: string, uuid: string) => Promise<unknown>;
        skinLibraryOpenFolder?: (path: string) => Promise<unknown>;
        skinLibraryCharacterName?: (requestId: string, folder: string, name: string) => Promise<unknown>;
        skinLibraryApplySkin?: (requestId: string, base64: string, variant: string, capeMode: string, capeId: string | null) => Promise<unknown>;
        nexSkinBridgeResolve?: (requestId: string, result: BridgeResult) => void;
    }
}

interface BridgeResult {
    status: 'ok' | 'cancelled' | 'unavailable' | 'error';
    name?: string;
    path?: string;
    data?: string;
    message?: string;
    files?: PendingFileResult[];
    characters?: LibraryFolder[];
    loose?: LibraryFile[];
    url?: string;
    model?: 'classic' | 'slim';
    cape?: string;
    capes?: { id: string, alias: string | null, url: string, active: boolean, data: string }[];
    skinUrl?: string | null;
    capeId?: string | null;
}

/** What happens to the cape when a skin is applied: keep the current one, hide it or show another owned cape. */
export type CapeChange = { mode: 'keep' } | { mode: 'hide' } | { mode: 'set', id: string };

/** The result of applying a skin: the URL of the new skin and the cape that is shown now. */
export interface AppliedSkin {
    skinUrl: string | null;
    capeId: string | null;
}

/** A cape of the player with its image. */
export interface PlayerCape {
    id: string;
    alias: string | null;
    url: string;
    active: boolean;
    bytes: Uint8Array;
}

/** A skin file of the library, `data` holds the file Base64 encoded (`null` for very large files). */
export interface LibraryFile {
    name: string;
    path: string;
    modified: number;
    data: string | null;
}

/** A character folder of the library with its outfits. `displayName` is the stored name of account folders. */
export interface LibraryFolder {
    name: string;
    path: string;
    displayName?: string | null;
    outfits: LibraryFile[];
}

/** The current skin of a player loaded from Mojang, with the cape image if the player shows one. */
export interface PlayerSkin {
    name: string;
    url: string;
    model: 'classic' | 'slim';
    bytes: Uint8Array;
    cape: Uint8Array | null;
}

interface PendingFileResult {
    name: string;
    path: string;
    data?: string;
    error?: string;
}

/** A file the skin editor should open, `error` is set if it couldn't be read. */
export interface PendingFile {
    name: string;
    path: string;
    bytes: Uint8Array | null;
    error: string | null;
}

/** A skin file the user opened. */
export interface OpenedFile {
    name: string;
    path: string | null;
    bytes: Uint8Array;
}

/** A saved skin file, `path` is `null` when it was downloaded in the browser. */
export interface SavedFile {
    name: string;
    path: string | null;
}

const pending = new Map<string, (result: BridgeResult) => void>();
const webPendingFiles: string[] = [];
let webEditorOpener: (() => void) | null = null;

window.nexSkinBridgeResolve = (requestId: string, result: BridgeResult) => {
    const resolve = pending.get(requestId);
    if (resolve) {
        pending.delete(requestId);
        resolve(result);
    }
};

function request(call: (requestId: string) => Promise<unknown> | undefined): Promise<BridgeResult> {
    const requestId = 'skin-' + Date.now().toString(36) + '-' + Math.random().toString(36).substring(2, 8);
    return new Promise<BridgeResult>((resolve, reject) => {
        pending.set(requestId, resolve);
        try {
            const result = call(requestId);
            if (result && typeof result.catch === 'function') {
                result.catch(error => {
                    pending.delete(requestId);
                    reject(error);
                });
            }
        } catch (error) {
            pending.delete(requestId);
            reject(error);
        }
    });
}

/**
 * @returns `true` if the app provides file dialogs, otherwise the browser picker and downloads are used
 */
export function hasNativeFileAccess(): boolean {
    return typeof window.skinEditorOpenFile === 'function' && typeof window.skinEditorSaveFile === 'function';
}

/**
 * @returns the bytes Base64 encoded, also for large arrays
 */
export function bytesToBase64(bytes: Uint8Array): string {
    let binary = '';
    const chunkSize = 0x8000;
    for (let i = 0; i < bytes.length; i += chunkSize) {
        binary += String.fromCharCode.apply(null, Array.from(bytes.subarray(i, i + chunkSize)));
    }
    return btoa(binary);
}

/**
 * @returns the bytes of a Base64 text
 */
export function base64ToBytes(base64: string): Uint8Array {
    const binary = atob(base64);
    const bytes = new Uint8Array(binary.length);
    for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
    return bytes;
}

/**
 * Lets the user pick a `.png` or `.nexskin` file, with the file dialog of the app or the browser picker.
 *
 * @returns the file, `null` if the user cancelled
 */
export async function openSkinFile(): Promise<OpenedFile | null> {
    if (window.skinEditorOpenFile) {
        const result = await request(id => window.skinEditorOpenFile!(id));
        if (result.status === 'cancelled') return null;
        // no native dialog: the file chooser of the webview (GTK on Linux) still works
        if (result.status === 'unavailable') return browserOpen();
        if (result.status !== 'ok' || !result.data) throw new Error(result.message || 'Could not open file');
        return {name: result.name ?? 'skin.png', path: result.path ?? null, bytes: base64ToBytes(result.data)};
    }
    return browserOpen();
}

/** A skin file from the list of recently used files of the app. */
export interface RecentFile {
    name: string;
    path: string;
    exists: boolean;
    modified: number;
}

/**
 * @returns `true` if the app keeps the list of recently used skin files
 */
export function hasNativeRecentFiles(): boolean {
    return typeof window.skinEditorRecentFiles === 'function';
}

/**
 * @returns the recently used skin files of the app, newest first
 */
export async function listRecentFiles(): Promise<RecentFile[]> {
    if (!window.skinEditorRecentFiles) return [];
    const result = await request(id => window.skinEditorRecentFiles!(id));
    if (result.status !== 'ok') return [];
    return (result.files ?? []) as unknown as RecentFile[];
}

/**
 * Moves a file to the top of the recently used files of the app.
 */
export async function touchRecentFile(path: string): Promise<void> {
    if (!window.skinEditorTouchRecent) return;
    await request(id => window.skinEditorTouchRecent!(id, path));
}

/**
 * Removes a file from the recently used files of the app, `null` clears the list.
 */
export async function forgetRecentFile(path: string | null): Promise<void> {
    if (!window.skinEditorForgetRecent) return;
    await request(id => window.skinEditorForgetRecent!(id, path));
}

/**
 * Reads a recently used skin file through the app.
 */
export async function readRecentFile(path: string): Promise<OpenedFile> {
    if (!window.skinEditorReadFile) throw new Error('Recent files can only be read in the app');
    const result = await request(id => window.skinEditorReadFile!(id, path));
    if (result.status !== 'ok' || !result.data) throw new Error(result.message || 'Could not open file');
    return {name: result.name ?? 'skin.nexskin', path: result.path ?? path, bytes: base64ToBytes(result.data)};
}

/**
 * Saves a skin file. With a known `path` and without `saveAs` it is overwritten directly (also library skins of the
 * web version), otherwise the app shows a save dialog or the browser downloads the file.
 *
 * @returns the saved file, `null` if the user cancelled
 */
export async function saveSkinFile(fileName: string, bytes: Uint8Array, path: string | null, saveAs: boolean): Promise<SavedFile | null> {
    if (window.skinEditorSaveFile) {
        const result = await request(id => window.skinEditorSaveFile!(id, fileName, bytesToBase64(bytes), path, saveAs));
        if (result.status === 'cancelled') return null;
        if (result.status !== 'ok') throw new Error(result.message || 'Could not save file');
        return {name: result.name ?? fileName, path: result.path ?? null};
    }
    if (!saveAs && isWebLibraryPath(path)) return saveWebFile(path, bytes);
    browserDownload(fileName, bytes);
    return {name: fileName, path: null};
}

/**
 * @returns the files the skin editor should open (from the command line, the library or the web library), each
 * only once
 */
export async function takePendingFiles(): Promise<PendingFile[]> {
    if (!window.skinEditorPendingFiles) {
        if (!webPendingFiles.length) return [];
        return (await readWebFiles(webPendingFiles.splice(0))).map(file => ({
            name: file.name,
            path: file.path,
            bytes: file.bytes,
            error: file.bytes ? null : 'The skin no longer exists in the library'
        }));
    }
    const result = await request(id => window.skinEditorPendingFiles!(id));
    if (result.status !== 'ok') return [];
    return (result.files ?? []).map(file => ({
        name: file.name,
        path: file.path,
        bytes: file.data ? base64ToBytes(file.data) : null,
        error: file.data ? null : file.error ?? 'Unknown error'
    }));
}

/** Opens the skin library folder in the file manager, only in the app. */
export function openSkinFolder() {
    if (window.skinEditorOpenFolder) {
        void window.skinEditorOpenFolder();
    }
}

function browserOpen(): Promise<OpenedFile | null> {
    return new Promise(resolve => {
        const input = document.createElement('input');
        input.type = 'file';
        input.accept = '.png,.nexskin,image/png';
        let settled = false;
        input.addEventListener('change', async () => {
            settled = true;
            const file = input.files?.[0];
            if (!file) {
                resolve(null);
                return;
            }
            resolve({name: file.name, path: null, bytes: new Uint8Array(await file.arrayBuffer())});
        });
        input.addEventListener('cancel', () => {
            if (!settled) resolve(null);
        });
        input.click();
    });
}

function browserDownload(fileName: string, bytes: Uint8Array) {
    const url = URL.createObjectURL(new Blob([bytes as BlobPart]));
    const link = document.createElement('a');
    link.href = url;
    link.download = fileName;
    document.body.appendChild(link);
    link.click();
    link.remove();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
}

/**
 * @returns `true` if the app provides the skin library on the disk
 */
export function hasNativeSkinLibrary(): boolean {
    return typeof window.skinLibraryList === 'function';
}

/**
 * @returns `true` if a skin library is available: the one of the app, or in the web version the one in the browser
 */
export function hasSkinLibrary(): boolean {
    return hasNativeSkinLibrary() || hasWebSkinLibrary();
}

/**
 * Sets how the web version shows the skin editor when skins of the library should be opened in it.
 *
 * @param opener navigates to the skin editor
 */
export function setWebSkinEditorOpener(opener: (() => void) | null) {
    webEditorOpener = opener;
}

async function libraryCall(call: (requestId: string) => Promise<unknown> | undefined): Promise<BridgeResult> {
    if (!hasNativeSkinLibrary()) throw new Error('This is only available in the app');
    const result = await request(call);
    if (result.status !== 'ok') throw new Error(result.message || 'Skin library request failed');
    return result;
}

/**
 * @returns the character folders and loose skins of the library: on the disk with the app, in the browser in the
 * web version
 */
export async function listSkinLibrary(): Promise<{ characters: LibraryFolder[], loose: LibraryFile[] }> {
    if (!hasNativeSkinLibrary()) return hasWebSkinLibrary() ? listWebLibrary() : {characters: [], loose: []};
    const result = await libraryCall(id => window.skinLibraryList!(id));
    return {characters: result.characters ?? [], loose: result.loose ?? []};
}

/**
 * Writes an outfit into a character folder of the library, creating the folder if needed.
 *
 * @param overwrite `true` to replace an outfit of the same name, otherwise a free name is used
 * @returns the path of the outfit
 */
export async function writeLibraryOutfit(character: string, outfit: string, bytes: Uint8Array, overwrite: boolean = false): Promise<string> {
    if (!hasNativeSkinLibrary()) return writeWebOutfit(character, outfit, bytes, overwrite);
    const result = await libraryCall(id => window.skinLibraryWrite!(id, character, outfit, bytesToBase64(bytes), overwrite));
    return result.path!;
}

/**
 * Creates a character folder with a free name in the library.
 *
 * @returns the name and path of the folder
 */
export async function createLibraryCharacter(name: string): Promise<{ name: string, path: string }> {
    if (!hasNativeSkinLibrary()) return createWebCharacter(name);
    const result = await libraryCall(id => window.skinLibraryCreateCharacter!(id, name));
    return {name: result.name!, path: result.path!};
}

/**
 * Renames a character folder or an outfit of the library.
 *
 * @returns the new path
 */
export async function renameLibraryEntry(path: string, name: string): Promise<string> {
    if (!hasNativeSkinLibrary()) return renameWebEntry(path, name);
    const result = await libraryCall(id => window.skinLibraryRename!(id, path, name));
    return result.path!;
}

/** Deletes an outfit or a character folder with all its outfits. */
export async function deleteLibraryEntry(path: string): Promise<void> {
    if (!hasNativeSkinLibrary()) return deleteWebEntry(path);
    await libraryCall(id => window.skinLibraryDelete!(id, path));
}

/** Opens a folder of the library in the file manager, only in the app. */
export function openLibraryFolder(path: string) {
    if (window.skinLibraryOpenFolder) void window.skinLibraryOpenFolder(path);
}

/**
 * Opens library skins in the skin editor: in its own window in the app, in the embedded editor of the skins page in
 * the web version.
 */
export function openInSkinEditor(paths: string[]) {
    if (!paths.length) return;
    if (window.skinLibraryOpenInEditor) {
        void window.skinLibraryOpenInEditor(...paths);
        return;
    }
    for (const path of paths) if (isWebLibraryPath(path) && !webPendingFiles.includes(path)) webPendingFiles.push(path);
    if (window.nexSkinEditorFilesAvailable) window.nexSkinEditorFilesAvailable();
    else webEditorOpener?.();
}

/**
 * Loads the current skin of a player through the app.
 *
 * @returns the skin, `null` if the player has none
 */
export async function fetchPlayerSkin(uuid: string): Promise<PlayerSkin | null> {
    const result = await libraryCall(id => window.skinLibraryPlayerSkin!(id, uuid));
    if (!result.data || !result.url) return null;
    return {name: result.name ?? '', url: result.url, model: result.model ?? 'classic', bytes: base64ToBytes(result.data), cape: result.cape ? base64ToBytes(result.cape) : null};
}

/**
 * Loads the capes of a player through the app: all owned capes of the signed in account, otherwise only the visible
 * one. Empty outside the app.
 */
export async function fetchPlayerCapes(uuid: string): Promise<PlayerCape[]> {
    if (!window.skinLibraryPlayerCapes) return [];
    const result = await libraryCall(id => window.skinLibraryPlayerCapes!(id, uuid));
    return (result.capes ?? []).map(cape => ({id: cape.id, alias: cape.alias, url: cape.url, active: cape.active, bytes: base64ToBytes(cape.data)}));
}

/** Stores the display name of a character folder, used for account folders named by profile id. */
export async function writeCharacterName(folder: string, name: string): Promise<void> {
    if (!hasNativeSkinLibrary()) return hasWebSkinLibrary() ? writeWebCharacterName(folder, name) : undefined;
    if (!window.skinLibraryCharacterName) return;
    await libraryCall(id => window.skinLibraryCharacterName!(id, folder, name));
}

/**
 * @returns `true` if skins can be applied to the account, only with the app
 */
export function canUploadSkin(): boolean {
    return typeof window.skinLibraryApplySkin === 'function';
}

/**
 * Uploads a skin to the active account and changes its cape.
 *
 * @param png the finished skin texture
 * @param model the arm model
 * @param cape what happens to the cape
 * @returns the new skin URL and the cape that is shown now
 */
export async function uploadPlayerSkin(png: Uint8Array, model: 'classic' | 'slim', cape: CapeChange): Promise<AppliedSkin> {
    if (!window.skinLibraryApplySkin) throw new Error('Skins can only be applied in the app');
    const result = await libraryCall(id => window.skinLibraryApplySkin!(id, bytesToBase64(png), model, cape.mode, cape.mode === 'set' ? cape.id : null));
    return {skinUrl: result.skinUrl ?? null, capeId: result.capeId ?? null};
}

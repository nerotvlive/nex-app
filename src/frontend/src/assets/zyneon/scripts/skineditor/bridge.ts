import {getApiStatus} from "../shared.ts";
import {getLogger} from "../logger.ts";
import {createWebCharacter, deleteWebEntry, hasWebSkinLibrary, isWebLibraryPath, listWebLibrary, readWebFiles, renameWebEntry, saveWebFile, writeWebCharacterName, writeWebOutfit} from "./weblibrary.ts";
import {apiUrl} from "../api.ts";

declare global {
    interface Window {
        skinEditorOpenFile?: (requestId: string) => Promise<unknown>;
        skinEditorSaveFile?: (requestId: string, fileName: string, base64: string, path: string | null, saveAs: boolean) => Promise<unknown>;
        skinEditorOpenFolder?: () => Promise<unknown>;
        skinEditorPendingFiles?: (requestId: string) => Promise<unknown>;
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

export type CapeChange = { mode: 'keep' } | { mode: 'hide' } | { mode: 'set', id: string };

export interface AppliedSkin {
    skinUrl: string | null;
    capeId: string | null;
}

export interface PlayerCape {
    id: string;
    alias: string | null;
    url: string;
    active: boolean;
    bytes: Uint8Array;
}

export interface LibraryFile {
    name: string;
    path: string;
    modified: number;
    data: string | null;
}

export interface LibraryFolder {
    name: string;
    path: string;
    displayName?: string | null;
    outfits: LibraryFile[];
}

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

export interface PendingFile {
    name: string;
    path: string;
    bytes: Uint8Array | null;
    error: string | null;
}

export interface OpenedFile {
    name: string;
    path: string | null;
    bytes: Uint8Array;
}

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

export function hasNativeFileAccess(): boolean {
    return typeof window.skinEditorOpenFile === 'function' && typeof window.skinEditorSaveFile === 'function';
}

export function bytesToBase64(bytes: Uint8Array): string {
    let binary = '';
    const chunkSize = 0x8000;
    for (let i = 0; i < bytes.length; i += chunkSize) {
        binary += String.fromCharCode.apply(null, Array.from(bytes.subarray(i, i + chunkSize)));
    }
    return btoa(binary);
}

export function base64ToBytes(base64: string): Uint8Array {
    const binary = atob(base64);
    const bytes = new Uint8Array(binary.length);
    for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
    return bytes;
}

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

export async function saveSkinFile(fileName: string, bytes: Uint8Array, path: string | null, saveAs: boolean): Promise<SavedFile | null> {
    if (window.skinEditorSaveFile) {
        const result = await request(id => window.skinEditorSaveFile!(id, fileName, bytesToBase64(bytes), path, saveAs));
        if (result.status === 'cancelled') return null;
        if (result.status !== 'ok') throw new Error(result.message || 'Could not save file');
        return {name: result.name ?? fileName, path: result.path ?? null};
    }
    if (!saveAs && isWebLibraryPath(path)) return saveWebFile(path, bytes);
    if (!saveAs && path && viaBackend()) {
        const result = await backendCall('library/save', {path, data: bytesToBase64(bytes)});
        return {name: result.name ?? fileName, path: result.path ?? path};
    }
    browserDownload(fileName, bytes);
    return {name: fileName, path: null};
}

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

export function openSkinFolder() {
    if (window.skinEditorOpenFolder) {
        void window.skinEditorOpenFolder();
    } else if (viaBackend()) {
        backendAction('library/folder');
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

function hasWebviewSkinLibrary(): boolean {
    return typeof window.skinLibraryList === 'function';
}

function viaBackend(): boolean {
    return !hasWebviewSkinLibrary() && getApiStatus().version.build !== 'web-static';
}

async function backendCall(path: string, body: Record<string, unknown> = {}): Promise<BridgeResult> {
    const response = await fetch(apiUrl('/api/skins/' + path), {
        method: 'POST',
        headers: {'Content-Type': 'application/json', 'X-NEX-App': '1'},
        body: JSON.stringify(body)
    });
    let result: BridgeResult | null;
    try {
        result = await response.json() as BridgeResult;
    } catch {
        result = null;
    }
    if (!result) throw new Error(`Skin request failed (HTTP ${response.status})`);
    if (result.status !== 'ok') throw new Error(result.message || `Skin request failed (HTTP ${response.status})`);
    return result;
}

function backendAction(path: string, body: Record<string, unknown> = {}) {
    backendCall(path, body).catch(error => getLogger('Skins').warn(`Request ${path} failed`, error));
}

/**
 * @returns `true` if the skin library on the disk is available: through the webview bindings in the app, or through the
 * REST API when a browser shows the frontend while the app runs on this computer
 */
export function hasNativeSkinLibrary(): boolean {
    return hasWebviewSkinLibrary() || viaBackend();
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
    if (!hasWebviewSkinLibrary()) throw new Error('This is only available in the app');
    const result = await request(call);
    if (result.status !== 'ok') throw new Error(result.message || 'Skin library request failed');
    return result;
}

export async function listSkinLibrary(): Promise<{ characters: LibraryFolder[], loose: LibraryFile[] }> {
    if (!hasNativeSkinLibrary()) return hasWebSkinLibrary() ? listWebLibrary() : {characters: [], loose: []};
    if (viaBackend()) {
        const result = await backendCall('library/list');
        return {characters: result.characters ?? [], loose: result.loose ?? []};
    }
    const result = await libraryCall(id => window.skinLibraryList!(id));
    return {characters: result.characters ?? [], loose: result.loose ?? []};
}

export async function writeLibraryOutfit(character: string, outfit: string, bytes: Uint8Array, overwrite: boolean = false): Promise<string> {
    if (!hasNativeSkinLibrary()) return writeWebOutfit(character, outfit, bytes, overwrite);
    if (viaBackend()) return (await backendCall('library/write', {character, outfit, data: bytesToBase64(bytes), overwrite})).path!;
    const result = await libraryCall(id => window.skinLibraryWrite!(id, character, outfit, bytesToBase64(bytes), overwrite));
    return result.path!;
}

export async function createLibraryCharacter(name: string): Promise<{ name: string, path: string }> {
    if (!hasNativeSkinLibrary()) return createWebCharacter(name);
    if (viaBackend()) {
        const result = await backendCall('library/character', {name});
        return {name: result.name!, path: result.path!};
    }
    const result = await libraryCall(id => window.skinLibraryCreateCharacter!(id, name));
    return {name: result.name!, path: result.path!};
}

export async function renameLibraryEntry(path: string, name: string): Promise<string> {
    if (!hasNativeSkinLibrary()) return renameWebEntry(path, name);
    if (viaBackend()) return (await backendCall('library/rename', {path, name})).path!;
    const result = await libraryCall(id => window.skinLibraryRename!(id, path, name));
    return result.path!;
}

export async function deleteLibraryEntry(path: string): Promise<void> {
    if (!hasNativeSkinLibrary()) return deleteWebEntry(path);
    if (viaBackend()) {
        await backendCall('library/delete', {path});
        return;
    }
    await libraryCall(id => window.skinLibraryDelete!(id, path));
}

export function openLibraryFolder(path: string) {
    if (window.skinLibraryOpenFolder) void window.skinLibraryOpenFolder(path);
    else if (viaBackend()) backendAction('library/folder', {path});
}

export function openInSkinEditor(paths: string[]) {
    if (!paths.length) return;
    if (window.skinLibraryOpenInEditor) {
        void window.skinLibraryOpenInEditor(...paths);
        return;
    }
    if (viaBackend()) {
        backendAction('editor', {paths});
        return;
    }
    for (const path of paths) if (isWebLibraryPath(path) && !webPendingFiles.includes(path)) webPendingFiles.push(path);
    if (window.nexSkinEditorFilesAvailable) window.nexSkinEditorFilesAvailable();
    else webEditorOpener?.();
}

export async function fetchPlayerSkin(uuid: string): Promise<PlayerSkin | null> {
    const result = viaBackend() ? await backendCall('player', {uuid}) : await libraryCall(id => window.skinLibraryPlayerSkin!(id, uuid));
    if (!result.data || !result.url) return null;
    return {name: result.name ?? '', url: result.url, model: result.model ?? 'classic', bytes: base64ToBytes(result.data), cape: result.cape ? base64ToBytes(result.cape) : null};
}

export async function fetchPlayerCapes(uuid: string): Promise<PlayerCape[]> {
    if (!window.skinLibraryPlayerCapes && !viaBackend()) return [];
    const result = viaBackend() ? await backendCall('capes', {uuid}) : await libraryCall(id => window.skinLibraryPlayerCapes!(id, uuid));
    return (result.capes ?? []).map(cape => ({id: cape.id, alias: cape.alias, url: cape.url, active: cape.active, bytes: base64ToBytes(cape.data)}));
}

export async function writeCharacterName(folder: string, name: string): Promise<void> {
    if (!hasNativeSkinLibrary()) return hasWebSkinLibrary() ? writeWebCharacterName(folder, name) : undefined;
    if (viaBackend()) {
        await backendCall('library/name', {folder, name});
        return;
    }
    if (!window.skinLibraryCharacterName) return;
    await libraryCall(id => window.skinLibraryCharacterName!(id, folder, name));
}

export function canUploadSkin(): boolean {
    return typeof window.skinLibraryApplySkin === 'function' || viaBackend();
}

export async function uploadPlayerSkin(png: Uint8Array, model: 'classic' | 'slim', cape: CapeChange): Promise<AppliedSkin> {
    const capeId = cape.mode === 'set' ? cape.id : null;
    let result: BridgeResult;
    if (window.skinLibraryApplySkin) result = await libraryCall(id => window.skinLibraryApplySkin!(id, bytesToBase64(png), model, cape.mode, capeId));
    else if (viaBackend()) result = await backendCall('apply', {data: bytesToBase64(png), variant: model, capeMode: cape.mode, capeId});
    else throw new Error('Skins can only be applied in the app');
    return {skinUrl: result.skinUrl ?? null, capeId: result.capeId ?? null};
}

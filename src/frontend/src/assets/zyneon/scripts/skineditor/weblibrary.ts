import type {LibraryFile, LibraryFolder} from "./bridge.ts";

const DATABASE = 'nexapp-skins';
const STORE = 'entries';
const PREFIX = 'nexweb:/';
const EXTENSION = '.nexskin';

interface Entry {
    path: string;
    kind: 'folder' | 'file';
    parent: string | null;
    name: string;
    modified: number;
    data?: Uint8Array;
    displayName?: string;
}

/**
 * @param path a library path
 * @returns `true` if the path belongs to the skin library of the web version
 */
export function isWebLibraryPath(path: string | null | undefined): path is string {
    return typeof path === 'string' && path.startsWith(PREFIX);
}

/**
 * @returns `true` if the browser can store a skin library (IndexedDB is available)
 */
export function hasWebSkinLibrary(): boolean {
    return typeof indexedDB !== 'undefined';
}

function openDatabase(): Promise<IDBDatabase> {
    return new Promise((resolve, reject) => {
        if (!hasWebSkinLibrary()) {
            reject(new Error('IndexedDB is not available'));
            return;
        }
        const request = indexedDB.open(DATABASE, 1);
        request.onupgradeneeded = () => request.result.createObjectStore(STORE, {keyPath: 'path'});
        request.onsuccess = () => resolve(request.result);
        request.onerror = () => reject(request.error);
    });
}

async function readAll(): Promise<Entry[]> {
    const database = await openDatabase();
    try {
        return await new Promise<Entry[]>((resolve, reject) => {
            const request = database.transaction(STORE, 'readonly').objectStore(STORE).getAll();
            request.onsuccess = () => resolve(request.result as Entry[]);
            request.onerror = () => reject(request.error);
        });
    } finally {
        database.close();
    }
}

interface Change<T> {
    put?: Entry[];
    remove?: string[];
    result: T;
}

async function mutate<T>(change: (entries: Entry[]) => Change<T>): Promise<T> {
    const database = await openDatabase();
    try {
        return await new Promise<T>((resolve, reject) => {
            const transaction = database.transaction(STORE, 'readwrite');
            const store = transaction.objectStore(STORE);
            let outcome: Change<T> | null = null;
            const request = store.getAll();
            request.onsuccess = () => {
                try {
                    outcome = change(request.result as Entry[]);
                    for (const path of outcome.remove ?? []) store.delete(path);
                    for (const entry of outcome.put ?? []) store.put(entry);
                } catch (error) {
                    transaction.abort();
                    reject(error);
                }
            };
            transaction.oncomplete = () => {
                if (outcome) resolve(outcome.result);
            };
            transaction.onerror = () => reject(transaction.error);
            transaction.onabort = () => reject(transaction.error ?? new Error('The skin library could not be changed'));
        });
    } finally {
        database.close();
    }
}

function sanitizeName(name: string | null | undefined, fallback: string): string {
    const clean = (name ?? '').replace(/[\\/:*?"<>|]+/g, '_').replace(/^[.\s]+|[.\s]+$/g, '').trim();
    return clean || fallback;
}

function childPath(parent: string | null, name: string): string {
    return (parent ?? PREFIX.slice(0, -1)) + '/' + name;
}

function uniqueName(entries: Entry[], parent: string | null, name: string, ignore: string | null = null): string {
    const taken = new Set(entries.filter(entry => entry.parent === parent && entry.path !== ignore).map(entry => entry.name.toLowerCase()));
    if (!taken.has(name.toLowerCase())) return name;
    const dot = name.toLowerCase().endsWith(EXTENSION) ? name.length - EXTENSION.length : name.length;
    const base = name.slice(0, dot), extension = name.slice(dot);
    for (let i = 2; ; i++) {
        const candidate = `${base} (${i})${extension}`;
        if (!taken.has(candidate.toLowerCase())) return candidate;
    }
}

function folderFor(entries: Entry[], name: string): Entry | null {
    return entries.find(entry => entry.kind === 'folder' && entry.parent === null && entry.name.toLowerCase() === name.toLowerCase()) ?? null;
}

function toBase64(bytes: Uint8Array): string {
    let binary = '';
    for (let i = 0; i < bytes.length; i += 0x8000) binary += String.fromCharCode.apply(null, Array.from(bytes.subarray(i, i + 0x8000)));
    return btoa(binary);
}

function libraryFile(entry: Entry): LibraryFile {
    return {name: entry.name.slice(0, -EXTENSION.length), path: entry.path, modified: entry.modified, data: entry.data ? toBase64(entry.data) : null};
}

const byName = (a: Entry, b: Entry) => a.name.toLowerCase().localeCompare(b.name.toLowerCase());

/**
 * Lists the characters (folders) and the loose skins of the web skin library, in the same form as the app.
 *
 * @returns the characters and the loose skins
 */
export async function listWebLibrary(): Promise<{ characters: LibraryFolder[], loose: LibraryFile[] }> {
    const entries = await readAll();
    const files = entries.filter(entry => entry.kind === 'file').sort(byName);
    const characters = entries.filter(entry => entry.kind === 'folder').sort(byName).map(folder => ({
        name: folder.name,
        path: folder.path,
        displayName: folder.displayName ?? null,
        outfits: files.filter(file => file.parent === folder.path).map(libraryFile)
    }));
    return {characters, loose: files.filter(file => file.parent === null).map(libraryFile)};
}

/**
 * Writes an outfit into a character folder, creating the folder if needed.
 *
 * @param character the folder name of the character
 * @param outfit the outfit name, without extension
 * @param bytes the .nexskin file
 * @param overwrite `true` to replace an outfit with the same name, otherwise a free name is chosen
 * @returns the path of the written outfit
 */
export function writeWebOutfit(character: string, outfit: string, bytes: Uint8Array, overwrite: boolean): Promise<string> {
    return mutate(entries => {
        const put: Entry[] = [];
        const now = Date.now();
        let folder = folderFor(entries, sanitizeName(character, 'Skins'));
        if (!folder) {
            const name = sanitizeName(character, 'Skins');
            folder = {path: childPath(null, name), kind: 'folder', parent: null, name, modified: now};
            put.push(folder);
        }
        let name = sanitizeName(outfit, 'Outfit') + EXTENSION;
        const existing = entries.find(entry => entry.parent === folder!.path && entry.name.toLowerCase() === name.toLowerCase());
        if (existing && overwrite) name = existing.name;
        else if (existing) name = uniqueName(entries, folder.path, name);
        const path = existing && overwrite ? existing.path : childPath(folder.path, name);
        put.push({path, kind: 'file', parent: folder.path, name, modified: now, data: bytes});
        return {put, result: path};
    });
}

/**
 * Creates a character folder with a free name.
 *
 * @param name the wanted name
 * @returns the name and path of the new folder
 */
export function createWebCharacter(name: string): Promise<{ name: string, path: string }> {
    return mutate(entries => {
        const folderName = uniqueName(entries, null, sanitizeName(name, 'Skins'));
        const path = childPath(null, folderName);
        return {put: [{path, kind: 'folder', parent: null, name: folderName, modified: Date.now()}], result: {name: folderName, path}};
    });
}

/**
 * Renames a character folder or an outfit. Outfits keep their extension, folders move their outfits along.
 *
 * @param path the path of the entry
 * @param name the new name
 * @returns the new path
 */
export function renameWebEntry(path: string, name: string): Promise<string> {
    return mutate(entries => {
        const source = entries.find(entry => entry.path === path);
        if (!source) throw new Error('Unknown skin');
        const folder = source.kind === 'folder';
        let newName = sanitizeName(name, folder ? 'Skins' : 'Outfit') + (folder ? '' : EXTENSION);
        if (newName === source.name) return {result: source.path};
        newName = uniqueName(entries, source.parent, newName, source.path);
        const target = childPath(source.parent, newName);
        const put: Entry[] = [{...source, path: target, name: newName, modified: folder ? source.modified : Date.now()}];
        const remove = [source.path];
        if (folder) {
            for (const child of entries.filter(entry => entry.parent === source.path)) {
                remove.push(child.path);
                put.push({...child, parent: target, path: childPath(target, child.name)});
            }
        }
        return {put, remove, result: target};
    });
}

/**
 * Deletes an outfit or a character folder with all its outfits.
 *
 * @param path the path of the entry
 */
export function deleteWebEntry(path: string): Promise<void> {
    return mutate(entries => {
        if (!entries.some(entry => entry.path === path)) throw new Error('Unknown skin');
        return {remove: entries.filter(entry => entry.path === path || entry.parent === path).map(entry => entry.path), result: undefined};
    });
}

/**
 * Stores the display name of a character folder.
 *
 * @param folder the folder name
 * @param name the display name
 */
export function writeWebCharacterName(folder: string, name: string): Promise<void> {
    return mutate(entries => {
        const entry = folderFor(entries, sanitizeName(folder, 'Skins'));
        if (!entry) throw new Error('Character not found');
        if (!name.trim()) throw new Error('Invalid name');
        return {put: [{...entry, displayName: name.trim()}], result: undefined};
    });
}

/**
 * Overwrites an existing outfit, used when the skin editor saves a skin it opened from the library.
 *
 * @param path the path of the outfit
 * @param bytes the new .nexskin file
 * @returns the name and path of the outfit
 */
export function saveWebFile(path: string, bytes: Uint8Array): Promise<{ name: string, path: string }> {
    return mutate(entries => {
        const entry = entries.find(candidate => candidate.path === path && candidate.kind === 'file');
        if (!entry) throw new Error('The skin no longer exists in the library');
        return {put: [{...entry, data: bytes, modified: Date.now()}], result: {name: entry.name, path: entry.path}};
    });
}

/**
 * Reads outfits of the library.
 *
 * @param paths the paths of the outfits
 * @returns the outfits, `null` bytes for paths that no longer exist
 */
export async function readWebFiles(paths: string[]): Promise<{ name: string, path: string, bytes: Uint8Array | null }[]> {
    const entries = new Map((await readAll()).map(entry => [entry.path, entry]));
    return paths.map(path => {
        const entry = entries.get(path);
        return {name: entry?.name ?? path.split('/').pop() ?? path, path, bytes: entry?.data ?? null};
    });
}

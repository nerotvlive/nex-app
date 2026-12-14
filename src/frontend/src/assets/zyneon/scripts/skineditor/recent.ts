import {forgetRecentFile, hasNativeRecentFiles, listRecentFiles, readRecentFile, touchRecentFile, type OpenedFile} from "./bridge.ts";
import {hasWebSkinLibrary, isWebLibraryPath, readWebFiles} from "./weblibrary.ts";
import {base64ToBytes, bytesToBase64} from "./bridge.ts";
import type {SkinModel} from "./types.ts";

/** A skin the user opened or saved before, shown on the start page of the editor. */
export interface RecentSkin {
    /** The file name. */
    name: string;
    /** The path of the file, a library path in the web version. */
    path: string;
    /** Whether the file still exists. */
    exists: boolean;
    /** When the file was used or changed last, in milliseconds since 1970. */
    time: number;
    /** A small front view as data URL, `null` if none was stored. */
    thumbnail: string | null;
}

/** A stored entry of the web version, where the browser keeps the list. */
interface WebRecentEntry {
    name: string;
    path: string;
    time: number;
}

/** How many skins are listed at most. */
const MAX_RECENT = 20;
/** The local storage key of the small front views, by path. */
const THUMBNAILS_KEY = 'nexapp.neo.skineditor.recentThumbnails';
/** The local storage key of the list in the web version. */
const WEB_KEY = 'nexapp.neo.skineditor.recent';

function readJson<T>(key: string, fallback: T): T {
    try {
        const raw = localStorage.getItem(key);
        return raw ? JSON.parse(raw) as T : fallback;
    } catch {
        return fallback;
    }
}

function writeJson(key: string, value: unknown): void {
    try {
        localStorage.setItem(key, JSON.stringify(value));
    } catch {
        return;
    }
}

function thumbnails(): Record<string, string> {
    return readJson<Record<string, string>>(THUMBNAILS_KEY, {});
}

function storeThumbnail(path: string, thumbnail: string | null, keep: string[]): void {
    const all = thumbnails();
    if (thumbnail) {
        all[path] = thumbnail;
    }
    const kept: Record<string, string> = {};
    for (const entry of keep) {
        if (all[entry]) {
            kept[entry] = all[entry]!;
        }
    }
    writeJson(THUMBNAILS_KEY, kept);
}

/**
 * @returns `true` if a list of recently used skins can be kept here: in the app, or in a browser with a skin library
 */
export function hasRecentSkins(): boolean {
    return hasNativeRecentFiles() || hasWebSkinLibrary();
}

/**
 * @returns the recently used skins, newest first
 */
export async function listRecentSkins(): Promise<RecentSkin[]> {
    const images = thumbnails();
    if (hasNativeRecentFiles()) {
        const files = await listRecentFiles();
        return files.map(file => ({name: file.name, path: file.path, exists: file.exists, time: file.modified, thumbnail: images[file.path] ?? null}));
    }
    const entries = readJson<WebRecentEntry[]>(WEB_KEY, []);
    if (!entries.length) {
        return [];
    }
    const files = await readWebFiles(entries.map(entry => entry.path));
    return entries.map((entry, index) => ({name: entry.name, path: entry.path, exists: !!files[index]?.bytes, time: entry.time, thumbnail: images[entry.path] ?? null}));
}

/**
 * Puts a skin at the top of the recently used skins.
 *
 * @param thumbnail a small front view as data URL, `null` keeps the stored one
 */
export async function rememberRecentSkin(path: string, name: string, thumbnail: string | null): Promise<void> {
    if (hasNativeRecentFiles()) {
        await touchRecentFile(path);
        const files = await listRecentFiles();
        storeThumbnail(path, thumbnail, files.map(file => file.path));
        return;
    }
    if (!isWebLibraryPath(path)) {
        return;
    }
    const entries = readJson<WebRecentEntry[]>(WEB_KEY, []).filter(entry => entry.path !== path);
    entries.unshift({name, path, time: Date.now()});
    const kept = entries.slice(0, MAX_RECENT);
    writeJson(WEB_KEY, kept);
    storeThumbnail(path, thumbnail, kept.map(entry => entry.path));
}

/**
 * Removes a skin from the recently used skins, `null` clears the list.
 */
export async function forgetRecentSkin(path: string | null): Promise<void> {
    if (hasNativeRecentFiles()) {
        await forgetRecentFile(path);
    } else {
        const entries = path === null ? [] : readJson<WebRecentEntry[]>(WEB_KEY, []).filter(entry => entry.path !== path);
        writeJson(WEB_KEY, entries);
    }
    if (path === null) {
        writeJson(THUMBNAILS_KEY, {});
    }
}

/**
 * Reads a recently used skin.
 */
export async function readRecentSkin(path: string): Promise<OpenedFile> {
    if (hasNativeRecentFiles()) {
        return readRecentFile(path);
    }
    const [file] = await readWebFiles([path]);
    if (!file?.bytes) {
        throw new Error('The skin no longer exists in the library');
    }
    return {name: file.name, path: file.path, bytes: file.bytes};
}

/** The local storage key of the skin shown on the start page. */
const HERO_KEY = 'nexapp.neo.skineditor.lastSkin';

/** The skin shown big on the start page of the editor: the texture as PNG and its arm model. */
export interface HeroSkin {
    png: Uint8Array;
    model: SkinModel;
}

/**
 * Keeps the texture of the last opened or saved skin for the start page.
 *
 * @param png the texture, small enough for the local storage (at most 128 pixels wide)
 */
export function rememberHeroSkin(png: Uint8Array, model: SkinModel): void {
    writeJson(HERO_KEY, {model, png: bytesToBase64(png)});
}

/**
 * @returns the texture of the last opened or saved skin, `null` if there is none
 */
export function loadHeroSkin(): HeroSkin | null {
    const stored = readJson<{ model?: unknown, png?: unknown } | null>(HERO_KEY, null);
    if (!stored || typeof stored.png !== 'string' || (stored.model !== 'classic' && stored.model !== 'slim')) {
        return null;
    }
    try {
        return {png: base64ToBytes(stored.png), model: stored.model};
    } catch {
        return null;
    }
}

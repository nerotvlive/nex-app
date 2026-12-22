/**
 * Small previews of large pictures, for example screenshots in the gallery. A preview is made once from the full
 * picture, which is dropped right away, and kept in IndexedDB so the next visit doesn't load the full picture again.
 */

/** The width of a preview in pixels. */
export const THUMBNAIL_WIDTH = 384;

/** How many full pictures are turned into previews at the same time. */
const PARALLEL = 2;

/** The database of the previews. */
const DATABASE = "nexapp-thumbnails";

/** The store of the previews in the database. */
const STORE = "thumbnails";

/** The open database, `null` if IndexedDB is not available. */
let database: Promise<IDBDatabase | null> | null = null;

/** @returns the database, opened on first use */
function open(): Promise<IDBDatabase | null> {
    if (database) return database;
    database = new Promise(resolve => {
        try {
            const request = indexedDB.open(DATABASE, 1);
            request.onupgradeneeded = () => request.result.createObjectStore(STORE);
            request.onsuccess = () => resolve(request.result);
            request.onerror = () => resolve(null);
        } catch {
            resolve(null);
        }
    });
    return database;
}

/**
 * @param key the key of a preview
 * @returns the stored preview, `null` if there is none
 */
async function stored(key: string): Promise<Blob | null> {
    const db = await open();
    if (!db) return null;
    return new Promise(resolve => {
        try {
            const request = db.transaction(STORE, "readonly").objectStore(STORE).get(key);
            request.onsuccess = () => resolve(request.result instanceof Blob ? request.result : null);
            request.onerror = () => resolve(null);
        } catch {
            resolve(null);
        }
    });
}

/**
 * @param key  the key of a preview
 * @param blob the preview
 */
async function store(key: string, blob: Blob): Promise<void> {
    const db = await open();
    if (!db) return;
    try {
        db.transaction(STORE, "readwrite").objectStore(STORE).put(blob, key);
    } catch {
        return;
    }
}

/** The previews that wait for a free slot. */
const waiting: (() => void)[] = [];

/** How many previews are being made. */
let running = 0;

/**
 * Runs a task when a slot is free, so only a few full pictures are in memory at once.
 *
 * @param task the task
 * @returns what the task returns
 */
async function limited<T>(task: () => Promise<T>): Promise<T> {
    if (running >= PARALLEL) {
        await new Promise<void>(resolve => waiting.push(resolve));
    }
    running++;
    try {
        return await task();
    } finally {
        running--;
        waiting.shift()?.();
    }
}

/**
 * Scales a picture down to a JPEG preview.
 *
 * @param source the full picture as a `data:` or blob URL
 * @returns the preview, `null` if the picture can't be read
 */
async function scale(source: string): Promise<Blob | null> {
    try {
        const response = await fetch(source);
        const bitmap = await createImageBitmap(await response.blob());
        const width = Math.min(THUMBNAIL_WIDTH, bitmap.width);
        const height = Math.max(1, Math.round(bitmap.height * width / bitmap.width));
        const canvas = document.createElement("canvas");
        canvas.width = width;
        canvas.height = height;
        const context = canvas.getContext("2d");
        if (!context) return null;
        context.imageSmoothingQuality = "high";
        context.drawImage(bitmap, 0, 0, width, height);
        bitmap.close();
        return await new Promise(resolve => canvas.toBlob(resolve, "image/jpeg", 0.82));
    } catch {
        return null;
    }
}

/**
 * Gives a preview as an object URL: from IndexedDB, or made from the full picture. The caller revokes the URL with
 * `URL.revokeObjectURL` when it isn't shown anymore.
 *
 * @param key  identifies the picture and its version, for example instance, file, time and size
 * @param load loads the full picture as a `data:` URL, `null` if it is missing
 * @returns the preview URL, `null` if there is no picture
 */
export async function thumbnailUrl(key: string, load: () => Promise<string | null>): Promise<string | null> {
    const cached = await stored(key);
    if (cached) return URL.createObjectURL(cached);
    const blob = await limited(async () => {
        const full = await load();
        return full ? scale(full) : null;
    });
    if (!blob) return null;
    void store(key, blob);
    return URL.createObjectURL(blob);
}

import type {PartId, SkinModel} from "./types.ts";
import {forgetPlayerTexture} from "./heads.ts";
import {loadSkinPreview, toNexSkin, type SkinSource} from "./preview.ts";
import {decodeImage, encodePng} from "./png.ts";
import {isNexSkin, readNexSkin, writeNexSkin} from "./nexskin.ts";
import {SkinDocument} from "./document.ts";
import {base64ToBytes, type CapeChange, createLibraryCharacter, deleteLibraryEntry, fetchPlayerSkin, hasNativeSkinLibrary, hasSkinLibrary, type LibraryFile, type LibraryFolder, listSkinLibrary, openInSkinEditor, renameLibraryEntry, saveSkinFile, uploadPlayerSkin, writeCharacterName, writeLibraryOutfit} from "./bridge.ts";

const BUNDLED_PREFIX = 'bundled:';
const LOOSE_ID = 'loose';
const LIVE_PREFIX = 'live:';
const LINK_PREFIX = 'link:';

/**
 * An outfit (skin) in the skin library. `bundled` outfits come with NEX App and can't be changed, `live` outfits are
 * the current skin of an account that isn't saved in the library yet.
 */
export interface SkinOutfit {
    id: string;
    name: string;
    source: string;
    path: string | null;
    bundled: boolean;
    live: boolean;
}

/**
 * A character in the skin library with its outfits: a bundled character, a folder of the library, the folder of an
 * account (`uuid`, named by profile id) or the loose skins (`loose`) outside any folder.
 */
export interface SkinCharacter {
    id: string;
    name: string;
    path: string | null;
    bundled: boolean;
    loose: boolean;
    uuid: string | null;
    outfits: SkinOutfit[];
}

const fileBytes = new Map<string, Uint8Array>();
const storedNames = new Map<string, string | null>();

function fileName(source: string): string {
    return decodeURIComponent(source.split(/[\\/]/).pop() ?? source).replace(/\.(png|nexskin)$/i, '');
}

function characterKey(name: string): string {
    return name.trim().toLowerCase();
}

/**
 * @returns the title stored in a `.nexskin` file: `Character (Outfit)`
 */
export function skinTitle(character: string, outfit: string): string {
    return `${character} (${outfit})`;
}

/**
 * @returns the profile id without dashes and in lower case, `null` if it is no valid profile id
 */
export function uuidKey(uuid: string): string | null {
    const clean = uuid.trim().toLowerCase().replace(/-/g, '');
    return /^[0-9a-f]{32}$/.test(clean) ? clean : null;
}

function uuidFolder(key: string): string {
    return `${key.slice(0, 8)}-${key.slice(8, 12)}-${key.slice(12, 16)}-${key.slice(16, 20)}-${key.slice(20)}`;
}

function characterNameOf(title: string): string | null {
    const match = /^(.*?)\s*\((.+)\)\s*$/.exec(title);
    return match?.[1]?.trim() || null;
}

/**
 * @returns the outfit part of a title like `Character (Outfit)`, the whole title if it has no such part
 */
export function outfitNameOf(title: string): string {
    const match = /^[^(]*\((.+)\)\s*$/.exec(title);
    return (match ? match[1]! : title).trim();
}

function documentName(bytes: Uint8Array): string | null {
    try {
        return isNexSkin(bytes) ? readNexSkin(bytes).name || null : null;
    } catch {
        return null;
    }
}

function withTitle(bytes: Uint8Array, title: string): Uint8Array {
    const doc = readNexSkin(bytes);
    doc.name = title;
    return writeNexSkin(doc);
}

function fileOutfit(file: LibraryFile): SkinOutfit {
    const id = file.path + '?' + file.modified;
    const bytes = file.data ? base64ToBytes(file.data) : null;
    if (bytes) fileBytes.set(id, bytes);
    const title = bytes ? documentName(bytes) : null;
    return {id, name: title ? outfitNameOf(title) : file.name, source: id, path: file.path, bundled: false, live: false};
}

/** Groups the bundled skins by character, their file names look like `Character (Outfit).nexskin`. */
export function groupBundledSkins(sources: string[]): SkinCharacter[] {
    const characters = new Map<string, SkinCharacter>();
    for (const source of sources) {
        const name = fileName(source);
        const match = /^(.*?)\s*\(([^)]+)\)$/.exec(name);
        const characterName = match ? match[1]!.trim() : name;
        const outfitName = match ? match[2]!.trim() : name;
        const id = BUNDLED_PREFIX + characterKey(characterName);
        let character = characters.get(id);
        if (!character) {
            character = {id, name: characterName, path: null, bundled: true, loose: false, uuid: null, outfits: []};
            characters.set(id, character);
        }
        character.outfits.push({id: source, name: outfitName, source, path: null, bundled: true, live: false});
    }
    return [...characters.values()];
}

function folderTitle(folder: LibraryFolder): string | null {
    const newest = [...folder.outfits].sort((a, b) => b.modified - a.modified).find(file => file.data);
    const title = newest?.data ? documentName(base64ToBytes(newest.data)) : null;
    return title ? characterNameOf(title) : null;
}

/**
 * Loads the whole skin library: the bundled characters, merged with library folders of the same name, the account
 * folders and the loose skins.
 *
 * @param bundled the URLs of the bundled skins
 * @param names the current names of the accounts by profile id
 * @param fallbackNames names to use for account folders without stored name
 * @returns the characters
 */
export async function loadLibrary(bundled: string[], names: Record<string, string> = {}, fallbackNames: Record<string, string> = {}): Promise<SkinCharacter[]> {
    const characters = groupBundledSkins(bundled);
    const byName = new Map(characters.map(character => [characterKey(character.name), character]));
    const library = await listSkinLibrary();
    fileBytes.clear();
    storedNames.clear();
    for (const folder of library.characters) {
        const outfits = folder.outfits.map(fileOutfit);
        const uuid = uuidKey(folder.name);
        if (uuid) {
            storedNames.set(uuid, folder.displayName ?? null);
            characters.push({id: folder.path, name: names[uuid] ?? folder.displayName ?? fallbackNames[uuid] ?? folderTitle(folder) ?? folder.name, path: folder.path, bundled: false, loose: false, uuid, outfits});
            continue;
        }
        const match = byName.get(characterKey(folder.name));
        if (match) {
            match.path = folder.path;
            match.outfits.push(...outfits);
        } else {
            characters.push({id: folder.path, name: folder.name, path: folder.path, bundled: false, loose: false, uuid: null, outfits});
        }
    }
    if (library.loose.length) characters.push({id: LOOSE_ID, name: '', path: null, bundled: false, loose: true, uuid: null, outfits: library.loose.map(fileOutfit)});
    return characters;
}

/** Stores the current account names into their folders, so the library shows them later without the account. */
export async function rememberCharacterNames(characters: SkinCharacter[], names: Record<string, string>, fallbackNames: Record<string, string> = {}): Promise<void> {
    for (const character of characters) {
        if (!character.uuid || !character.path || !storedNames.has(character.uuid)) continue;
        const stored = storedNames.get(character.uuid) ?? null;
        const name = names[character.uuid] ?? (stored ? null : fallbackNames[character.uuid]);
        if (!name || name === stored) continue;
        await writeCharacterName(uuidFolder(character.uuid), name);
        storedNames.set(character.uuid, name);
    }
}

/**
 * @returns `true` if a skin library is available (in the app or in the browser)
 */
export function canUseLibraryFiles(): boolean {
    return hasSkinLibrary();
}

/**
 * @returns `true` if library folders can be opened in the file manager, only in the app
 */
export function canOpenLibraryFolders(): boolean {
    return hasNativeSkinLibrary();
}

/**
 * @returns the content of a library outfit, or the URL of a bundled one
 */
export async function outfitSource(outfit: SkinOutfit): Promise<SkinSource> {
    const bytes = fileBytes.get(outfit.source);
    if (outfit.bundled && !bytes) return outfit.source;
    if (!bytes) throw new Error('The skin file could not be read');
    return bytes;
}

async function outfitBytes(outfit: SkinOutfit): Promise<Uint8Array> {
    const source = await outfitSource(outfit);
    if (source instanceof Uint8Array) return source;
    const response = await fetch(source as string);
    if (!response.ok) throw new Error(`Failed to load skin (${response.status})`);
    return new Uint8Array(await response.arrayBuffer());
}

/**
 * Creates a character folder.
 *
 * @returns its path
 */
export async function createCharacter(name: string): Promise<string> {
    return (await createLibraryCharacter(name)).path;
}

function characterFolder(character: SkinCharacter): string {
    if (character.uuid) return uuidFolder(character.uuid);
    return character.path?.split(/[\\/]/).pop() || character.name;
}

/**
 * Imports a skin file (`.png` or `.nexskin`) as outfit of a character.
 *
 * @returns the path of the outfit
 */
export async function importOutfit(character: SkinCharacter, name: string, bytes: Uint8Array): Promise<string> {
    const title = skinTitle(character.name, name);
    return writeLibraryOutfit(characterFolder(character), name, withTitle(await toNexSkin(bytes, title), title));
}

/**
 * Creates an outfit, as copy of another one or empty, and opens it in the skin editor.
 *
 * @param layerName the name of the first layer of an empty outfit
 * @returns the path of the outfit
 */
export async function createOutfitFrom(character: SkinCharacter, outfit: SkinOutfit | null, name: string, layerName: string): Promise<string> {
    const title = skinTitle(character.name, name);
    const bytes = outfit ? withTitle(await toNexSkin(await outfitBytes(outfit), title), title) : writeNexSkin(SkinDocument.createEmpty(title, 'modern', 'classic', layerName));
    const path = await writeLibraryOutfit(characterFolder(character), name, bytes);
    openInSkinEditor([path]);
    return path;
}

/**
 * Changes the outfit name stored in the file of an outfit (the file name stays).
 *
 * @returns the path of the outfit
 */
export async function renameOutfit(character: SkinCharacter, outfit: SkinOutfit, name: string): Promise<string> {
    if (outfit.bundled || !outfit.path) throw new Error('Bundled outfits cannot be renamed');
    const bytes = withTitle(await outfitBytes(outfit), skinTitle(character.name, name));
    const saved = await saveSkinFile(outfit.path.split(/[\\/]/).pop() ?? 'skin.nexskin', bytes, outfit.path, false);
    return saved?.path ?? outfit.path;
}

/**
 * Renames a character folder or an outfit file.
 *
 * @returns the new path
 */
export async function renameEntry(path: string, name: string): Promise<string> {
    return renameLibraryEntry(path, name);
}

/** Deletes a character folder or an outfit. */
export async function deleteEntry(path: string): Promise<void> {
    await deleteLibraryEntry(path);
}

/** Opens the outfits that are library files in the skin editor, bundled ones are skipped. */
export function editOutfits(outfits: SkinOutfit[]) {
    openInSkinEditor(outfits.filter(outfit => !outfit.bundled && outfit.path).map(outfit => outfit.path!));
}

/** The current skin of an account as `.nexskin` file, `texture` identifies the texture on the Minecraft servers. */
export interface PlayerSkinState {
    name: string;
    uuid: string;
    texture: string;
    bytes: Uint8Array;
}

function textureId(url: string): string {
    return (url.split('/').pop() ?? '').replace(/[^0-9a-zA-Z]/g, '') || 'skin';
}

/**
 * Loads the current skin of an account, only with the app.
 *
 * @returns the skin, `null` if the account has none or there is no app
 */
export async function loadPlayerSkin(username: string, uuid: string): Promise<PlayerSkinState | null> {
    const key = uuidKey(uuid);
    if (!hasNativeSkinLibrary() || !key) return null;
    const skin = await fetchPlayerSkin(uuid);
    if (!skin) return null;
    const name = skin.name || username;
    return {name, uuid: key, texture: textureId(skin.url), bytes: await toNexSkin(skin.bytes, name, skin.model)};
}

const fingerprints = new Map<string, Promise<string>>();

async function fingerprint(source: SkinSource): Promise<string> {
    const {composite, layout, model} = await loadSkinPreview(source);
    let hash = 0x811c9dc5;
    for (let i = 0; i < composite.length; i += 4) {
        const visible = composite[i + 3]! > 0;
        for (let channel = 0; channel < 4; channel++) hash = Math.imul(hash ^ (visible ? composite[i + channel]! : 0), 0x01000193);
    }
    return `${layout.format}:${model}:${(hash >>> 0).toString(16)}`;
}

function outfitFingerprint(outfit: SkinOutfit): Promise<string> {
    let value = fingerprints.get(outfit.id);
    if (!value) {
        value = outfitSource(outfit).then(fingerprint);
        value.catch(() => fingerprints.delete(outfit.id));
        fingerprints.set(outfit.id, value);
    }
    return value;
}

/**
 * @returns `true` for the entry of an account that points to an equal outfit somewhere else in the library
 */
export function isLinkedOutfit(outfit: SkinOutfit): boolean {
    return outfit.id.startsWith(LINK_PREFIX);
}

/**
 * @returns the id of the outfit an entry stands for, the original one for linked entries
 */
export function outfitTarget(outfit: SkinOutfit): string {
    return isLinkedOutfit(outfit) ? outfit.id.slice(LINK_PREFIX.length + 33) : outfit.id;
}

async function findOutfit(characters: SkinCharacter[], target: string): Promise<SkinOutfit | null> {
    for (const character of characters) {
        for (const outfit of character.outfits) {
            if (outfit.live || isLinkedOutfit(outfit)) continue;
            if (await outfitFingerprint(outfit).catch(() => null) === target) return outfit;
        }
    }
    return null;
}

/**
 * Shows the current skin of an account in its character: as the equal outfit if the library already has it, linked
 * from another character if it lies there, otherwise as `live` outfit.
 *
 * @param liveName the name of a live outfit
 * @returns the id of the outfit that stands for the current skin
 */
export async function applyPlayerSkin(characters: SkinCharacter[], skin: PlayerSkinState, liveName: string): Promise<string> {
    const character = characters.find(entry => entry.uuid === skin.uuid);
    const match = await findOutfit(characters, await fingerprint(skin.bytes));
    if (match && character?.outfits.includes(match)) return match.id;
    let outfit: SkinOutfit;
    if (match) {
        outfit = {...match, id: LINK_PREFIX + skin.uuid + ':' + match.id, path: null, bundled: true, live: false};
    } else {
        const id = LIVE_PREFIX + skin.uuid + ':' + skin.texture;
        fileBytes.set(id, skin.bytes);
        outfit = {id, name: liveName, source: id, path: null, bundled: false, live: true};
    }
    if (character) character.outfits.unshift(outfit);
    else characters.unshift({id: LIVE_PREFIX + skin.uuid, name: skin.name, path: null, bundled: false, loose: false, uuid: skin.uuid, outfits: [outfit]});
    return match?.id ?? outfit.id;
}

/**
 * Applies an outfit to an account (uploads it to Minecraft) and changes the cape.
 *
 * @returns the new current skin of the account and the cape that is shown now
 */
export async function wearOutfit(outfit: SkinOutfit, player: { name: string, uuid: string }, cape: CapeChange): Promise<{ skin: PlayerSkinState, capeId: string | null }> {
    const key = uuidKey(player.uuid);
    if (!key) throw new Error('Invalid UUID');
    const preview = await loadSkinPreview(await outfitSource(outfit));
    const png = encodePng(preview.composite, preview.layout.width, preview.layout.height);
    const applied = await uploadPlayerSkin(png, preview.model, cape);
    forgetPlayerTexture({uuid: player.uuid, username: player.name});
    const bytes = await toNexSkin(png, player.name, preview.model);
    return {skin: {name: player.name, uuid: key, texture: applied.skinUrl ? textureId(applied.skinUrl) : 'skin', bytes}, capeId: applied.capeId};
}

/**
 * Saves the current skin of an account as outfit into the account folder.
 *
 * @returns the path of the outfit
 */
export async function savePlayerSkin(characters: SkinCharacter[], skin: PlayerSkinState): Promise<string> {
    const outfits = characters.find(entry => entry.uuid === skin.uuid)?.outfits.filter(outfit => !outfit.live) ?? [];
    const used = new Set(outfits.map(outfit => outfit.name.toLowerCase()));
    let outfitName = skin.name;
    for (let i = 2; used.has(outfitName.toLowerCase()); i++) outfitName = `${skin.name} ${i}`;
    const title = skinTitle(skin.name, outfitName);
    return writeLibraryOutfit(uuidFolder(skin.uuid), skin.texture, withTitle(skin.bytes, title), false);
}

const FRONT_LAYOUT: Record<PartId, [number, number]> = {
    head: [4, 0],
    body: [4, 8],
    rightArm: [4, 8],
    leftArm: [12, 8],
    rightLeg: [4, 20],
    leftLeg: [8, 20]
};

const thumbnails = new Map<string, Promise<{ url: string, model: SkinModel }>>();

/**
 * @returns a small front view of an outfit as image URL with its arm model, rendered once and cached
 */
export function outfitThumbnail(outfit: SkinOutfit): Promise<{ url: string, model: SkinModel }> {
    let thumbnail = thumbnails.get(outfit.id);
    if (!thumbnail) {
        thumbnail = renderThumbnail(outfit);
        thumbnail.catch(() => thumbnails.delete(outfit.id));
        thumbnails.set(outfit.id, thumbnail);
    }
    return thumbnail;
}

async function renderThumbnail(outfit: SkinOutfit): Promise<{ url: string, model: SkinModel }> {
    const preview = await loadSkinPreview(await outfitSource(outfit));
    const {layout, composite} = preview;
    const canvas = document.createElement('canvas');
    canvas.width = 16;
    canvas.height = 32;
    const context = canvas.getContext('2d')!;
    const image = context.createImageData(16, 32);
    for (const kind of ['base', 'overlay'] as const) {
        for (const box of layout.boxes) {
            if (box.kind !== kind) continue;
            const face = box.faces.find(entry => entry.dir === 'front');
            if (!face) continue;
            const [baseX, baseY] = FRONT_LAYOUT[box.part];
            const left = box.part === 'rightArm' ? baseX - face.rect.w : baseX;
            const mirrored = layout.format === 'legacy' && (box.part === 'leftArm' || box.part === 'leftLeg');
            for (let y = 0; y < face.rect.h; y++) {
                for (let x = 0; x < face.rect.w; x++) {
                    const sourceX = face.rect.x + (mirrored ? face.rect.w - 1 - x : x);
                    const from = ((face.rect.y + y) * layout.width + sourceX) * 4;
                    const alpha = composite[from + 3]!;
                    if (alpha === 0) continue;
                    const to = ((baseY + y) * 16 + left + x) * 4;
                    const a = alpha / 255;
                    for (let channel = 0; channel < 3; channel++) image.data[to + channel] = composite[from + channel]! * a + image.data[to + channel]! * (1 - a);
                    image.data[to + 3] = Math.max(image.data[to + 3]!, alpha);
                }
            }
        }
    }
    context.putImageData(image, 0, 0);
    return {url: canvas.toDataURL('image/png'), model: preview.model};
}

const capeThumbnails = new Map<string, Promise<string>>();

/**
 * @returns a small front view of a cape as image URL, rendered once and cached
 */
export function capeThumbnail(id: string, bytes: Uint8Array): Promise<string> {
    let thumbnail = capeThumbnails.get(id);
    if (!thumbnail) {
        thumbnail = renderCapeThumbnail(bytes);
        thumbnail.catch(() => capeThumbnails.delete(id));
        capeThumbnails.set(id, thumbnail);
    }
    return thumbnail;
}

async function renderCapeThumbnail(bytes: Uint8Array): Promise<string> {
    const image = await decodeImage(bytes);
    const scale = image.width >= 64 ? Math.max(1, Math.floor(image.width / 64)) : 1;
    const width = 10 * scale, height = 16 * scale;
    const canvas = document.createElement('canvas');
    canvas.width = width;
    canvas.height = height;
    const context = canvas.getContext('2d')!;
    const output = context.createImageData(width, height);
    for (let y = 0; y < height; y++) {
        for (let x = 0; x < width; x++) {
            const from = ((scale + y) * image.width + scale + x) * 4;
            const to = (y * width + x) * 4;
            for (let channel = 0; channel < 4; channel++) output.data[to + channel] = image.data[from + channel] ?? 0;
        }
    }
    context.putImageData(output, 0, 0);
    return canvas.toDataURL('image/png');
}

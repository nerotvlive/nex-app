import {ref} from 'vue';
import {hasBackend, ipcInvoke} from './api';
import {localFileUrl} from './localFiles';
import type {ProjectKind} from './search';

/** A kind of file content in the folder of an instance. */
export type ContentFileKind = 'mods' | 'resourcepacks' | 'shaders';

/** What can be installed from a platform into an instance: the file kinds and worlds (only from CurseForge). */
export type InstallKind = ContentFileKind | 'worlds';

/** The platforms content is recognised on. */
export type ContentSource = 'modrinth' | 'curseforge';

/** What a platform knows about a file. */
export interface ContentMatch {
    /** The platform. */
    source: ContentSource;
    /** The project id. */
    projectId: string;
    /** The version (Modrinth) or file (CurseForge) id. */
    versionId: string;
    /** The name of the project. */
    title: string;
    /** The slug of the project. */
    slug: string;
    /** The version as people read it. */
    versionNumber: string;
    /** The authors, the owner first. */
    authors: string[];
    /** The icon, `null` without one. */
    iconUrl: string | null;
    /** The page of the project. */
    url: string | null;
    /** When the version was published, ISO text. */
    published: string | null;
}

/** A newer version of a file. */
export interface ContentUpdate {
    /** The version (Modrinth) or file (CurseForge) id. */
    versionId: string;
    /** The version as people read it. */
    versionNumber: string;
}

/** A content file as the library shows it, see `ContentManager.ContentFile`. */
export interface ContentFile {
    /** The file name, with `.disabled` while it is switched off. */
    file: string;
    /** The name to show. */
    name: string;
    /** `true` if the game loads it. */
    enabled: boolean;
    /** `true` for a pack folder, which can't be switched off or recognised. */
    folder: boolean;
    /** The size in bytes. */
    size: number;
    /** The modification time in milliseconds. */
    modified: number;
    /** The SHA-1, `null` for folders. */
    sha1: string | null;
    /** The version to show. */
    version: string | null;
    /** The authors to show. */
    authors: string[];
    /** What the file says about itself. */
    description: string | null;
    /** `true` if the file brought its own icon, see {@link contentIcon}. */
    localIcon: boolean;
    /** What the platform the file is followed on knows about it, `null` if nothing yet. */
    match: ContentMatch | null;
    /** The platforms that know exactly this file; the followed one is `match.source`. */
    sources: ContentSource[];
    /** A newer version, `null` if none is known. */
    update: ContentUpdate | null;
}

/** The files of a kind. */
export interface ContentFileList {
    /** The kind. */
    kind: ContentFileKind;
    /** The files, sorted by name. */
    files: ContentFile[];
    /** The Minecraft version of the instance. */
    minecraftVersion: string;
    /** The mod loader of the instance, in lower case. */
    loader: string;
}

/** How a lookup on the platforms went. */
export interface ContentIdentified {
    /** How many files were looked up. */
    looked: number;
    /** How many of them were recognised. */
    recognised: number;
    /** `true` if a platform couldn't be reached. */
    offline: boolean;
    /** The files afterwards. */
    list: ContentFileList;
}

/** A version of a recognised project. */
export interface ContentVersion {
    /** The version (Modrinth) or file (CurseForge) id. */
    id: string;
    /** The name. */
    name: string;
    /** The version number or file name. */
    number: string;
    /** How stable it is. */
    type: 'release' | 'beta' | 'alpha';
    /** When it was published, ISO text. */
    date: string;
    /** The Minecraft versions. */
    gameVersions: string[];
    /** The mod loaders. */
    loaders: string[];
    /** `false` if the platform doesn't allow apps to download it. */
    available: boolean;
}

/** What adding files did. */
export interface ContentAdded {
    /** The names that were added. */
    added: string[];
    /** The names that don't fit. */
    rejected: string[];
}

/** A world of an instance. */
export interface ContentWorld {
    /** The folder in `saves`. */
    folder: string;
    /** The name of the world. */
    name: string;
    /** When it was last played, in milliseconds, `0` if unknown. */
    lastPlayed: number;
    /** The game mode, `null` if unknown. */
    gameMode: 'survival' | 'creative' | 'adventure' | 'spectator' | null;
    /** `true` for hardcore worlds. */
    hardcore: boolean;
    /** `true` if commands are allowed. */
    cheats: boolean;
    /** The Minecraft version it was last saved with. */
    version: string | null;
    /** The size of the folder in bytes. */
    size: number;
    /** `true` if the world has an icon, see {@link worldIcon}. */
    icon: boolean;
}

/** A server of the server list of an instance. */
export interface ContentServer {
    /** The position in the list. */
    index: number;
    /** The name. */
    name: string;
    /** The address with optional port. */
    address: string;
    /** The icon as a `data:` URL, `null` without one. */
    icon: string | null;
}

/**
 * @param id   the instance
 * @param kind the kind
 * @returns the files of the kind, nothing is asked online
 */
export const listContent = (id: string, kind: ContentFileKind): Promise<ContentFileList> => ipcInvoke<ContentFileList>('content.list', {id, kind});

/**
 * Looks the files up on Modrinth and CurseForge; files looked up recently are skipped unless `force` is set.
 *
 * @param id    the instance
 * @param kind  the kind
 * @param force `true` to look up every file again
 * @returns how it went and the files afterwards
 */
export const identifyContent = (id: string, kind: ContentFileKind, force: boolean = false): Promise<ContentIdentified> => ipcInvoke<ContentIdentified>('content.identify', {id, kind, force});

/**
 * @param id    the instance
 * @param kind  the kind
 * @param force `true` to check every file, `false` to skip files checked in the last hours
 * @returns how many files have an update and the files afterwards
 */
export const checkContentUpdates = (id: string, kind: ContentFileKind, force: boolean = true): Promise<{ found: number; list: ContentFileList }> => ipcInvoke('content.updates', {id, kind, force});

/**
 * @param id      the instance
 * @param kind    the kind
 * @param file    the file name as listed
 * @param enabled `true` to switch it on
 * @returns the new file name
 */
export const toggleContent = async (id: string, kind: ContentFileKind, file: string, enabled: boolean): Promise<string> => (await ipcInvoke<{ file: string }>('content.toggle', {id, kind, file, enabled})).file;

/**
 * @param id    the instance
 * @param kind  the kind, also `worlds`
 * @param files file names or world folders
 * @returns the names that couldn't be deleted
 */
export const deleteContent = async (id: string, kind: ContentFileKind | 'worlds' | 'screenshots', files: string[]): Promise<string[]> => (await ipcInvoke<{ failed: string[] }>('content.delete', {id, kind, files})).failed;

/**
 * Lets the user pick files with the native dialog and adds them.
 *
 * @param id   the instance
 * @param kind the kind, also `worlds`
 * @returns what was added, `null` if the dialog was cancelled
 */
export const chooseContent = (id: string, kind: ContentFileKind | 'worlds'): Promise<ContentAdded | null> => ipcInvoke<ContentAdded | null>('content.choose', {id, kind});

/**
 * @param id   the instance
 * @param kind the kind
 * @param file    the file name as listed
 * @param all     `true` for every version, `false` only for those that fit the instance
 * @param project a project on another platform, `null` for the one of the file
 * @returns the versions of the project, newest first
 */
export const contentVersions = (id: string, kind: ContentFileKind, file: string, all: boolean, project: ContentCounterpart | null = null): Promise<ContentVersion[]> => ipcInvoke<ContentVersion[]>('content.versions', {id, kind, file, all, source: project?.source, projectId: project?.projectId});

/**
 * Changes a file to another version; resolves when the download is done.
 *
 * @param id        the instance
 * @param kind      the kind
 * @param file      the file name as listed
 * @param versionId the version to change to
 * @param project   a project on another platform to change to, `null` for the one of the file
 * @returns the new file name
 */
export const setContentVersion = async (id: string, kind: ContentFileKind, file: string, versionId: string, project: ContentCounterpart | null = null): Promise<string> => (await ipcInvoke<{ file: string }>('content.setVersion', {id, kind, file, versionId, source: project?.source, projectId: project?.projectId})).file;

/** A project on another platform that seems to be the same as the one of a file. */
export interface ContentCounterpart {
    /** The platform. */
    source: ContentSource;
    /** The project id. */
    projectId: string;
    /** The name. */
    title: string;
    /** The icon, `null` without one. */
    iconUrl: string | null;
    /** The page, `null` if unknown. */
    url: string | null;
}

/**
 * Follows a file on another platform that knows exactly this file.
 *
 * @param id     the instance
 * @param kind   the kind
 * @param file   the file name as listed
 * @param source the platform
 * @returns the files afterwards
 */
export const setContentSource = (id: string, kind: ContentFileKind, file: string, source: ContentSource): Promise<ContentFileList> => ipcInvoke<ContentFileList>('content.setSource', {id, kind, file, source});

/**
 * @param id     the instance
 * @param kind   the kind
 * @param file   the file name as listed
 * @param source the other platform
 * @returns the project of the file there, `null` if none was found
 */
export const contentCounterpart = (id: string, kind: ContentFileKind, file: string, source: ContentSource): Promise<ContentCounterpart | null> => ipcInvoke<ContentCounterpart | null>('content.counterpart', {id, kind, file, source});

/** A screenshot of an instance. */
export interface ContentScreenshot {
    /** The file name. */
    file: string;
    /** The size in bytes. */
    size: number;
    /** When it was taken, in milliseconds. */
    modified: number;
}

/**
 * @param id the instance
 * @returns its screenshots, newest first
 */
export const listScreenshots = (id: string): Promise<ContentScreenshot[]> => ipcInvoke<ContentScreenshot[]>('content.screenshots', {id});

/**
 * @param id   the instance
 * @param file the file name
 * @returns the screenshot as a `data:` URL, `null` if it is missing or too large
 */
export const screenshotData = (id: string, file: string): Promise<string | null> => ipcInvoke<string | null>('content.screenshot', {id, file}).catch((): null => null);

/**
 * The address to load a screenshot from: in the native windows the file through the app scheme, which the browser
 * loads, decodes and caches like any picture; on the dev server a `data:` address over IPC.
 *
 * @param id   the instance
 * @param shot the screenshot
 * @returns the address, `null` if the screenshot is missing or too large
 */
export const screenshotSource = async (id: string, shot: ContentScreenshot): Promise<string | null> =>
    localFileUrl('screenshots', id, shot.file, shot.modified) ?? screenshotData(id, shot.file);

/**
 * A screenshot for the picture viewer: the file through the app scheme, on the dev server an object URL, so the bytes
 * are kept once by the browser instead of as `data:` text in the memory of the scripts. Give it back with
 * `releaseUrl` (`localFiles.ts`).
 *
 * @param id   the instance
 * @param shot the screenshot
 * @returns the address, `null` if the screenshot is missing or too large
 */
export const screenshotUrl = async (id: string, shot: ContentScreenshot): Promise<string | null> => {
    const file: string | null = localFileUrl('screenshots', id, shot.file, shot.modified);
    if (file) return file;
    const data: string | null = await screenshotData(id, shot.file);
    if (!data) return null;
    try {
        return URL.createObjectURL(await (await fetch(data)).blob());
    } catch {
        return null;
    }
};

/** A folder of the game directory that can be opened: the content, the worlds, the screenshots, the logs and the crash reports. */
export type InstanceFolder = ContentFileKind | 'worlds' | 'screenshots' | 'logs' | 'crash-reports';

/**
 * Opens a folder of the game directory in the file manager, it is created if it doesn't exist yet.
 *
 * @param id   the instance
 * @param kind the folder
 */
export const openContentFolder = (id: string, kind: InstanceFolder): Promise<void> => ipcInvoke<void>('content.openFolder', {id, kind});

/**
 * @param id the instance
 * @returns its worlds, last played first
 */
export const listWorlds = (id: string): Promise<ContentWorld[]> => ipcInvoke<ContentWorld[]>('content.worlds', {id});

/**
 * @param id the instance
 * @returns its server list
 */
export const listServers = (id: string): Promise<ContentServer[]> => ipcInvoke<ContentServer[]>('content.servers', {id});

/**
 * @param id      the instance
 * @param name    the name
 * @param address the address
 * @returns the server list afterwards
 */
export const addServer = (id: string, name: string, address: string): Promise<ContentServer[]> => ipcInvoke<ContentServer[]>('content.servers.add', {id, name, address});

/**
 * @param id      the instance
 * @param index   the position
 * @param name    the new name
 * @param address the new address
 * @returns the server list afterwards
 */
export const updateServer = (id: string, index: number, name: string, address: string): Promise<ContentServer[]> => ipcInvoke<ContentServer[]>('content.servers.update', {id, index, name, address});

/**
 * @param id    the instance
 * @param index the position
 * @returns the server list afterwards
 */
export const removeServer = (id: string, index: number): Promise<ContentServer[]> => ipcInvoke<ContentServer[]>('content.servers.remove', {id, index});

/**
 * @param id   the instance
 * @param from the current position
 * @param to   the new position
 * @returns the server list afterwards
 */
export const moveServer = (id: string, from: number, to: number): Promise<ContentServer[]> => ipcInvoke<ContentServer[]>('content.servers.move', {id, from, to});

/** Icons files brought, by SHA-1; a pending request is shared. */
const iconCache = new Map<string, Promise<string | null>>();

/**
 * @param sha1 the hash of a content file with `localIcon`
 * @returns the icon as a `data:` URL, `null` without one; loaded once per hash
 */
export const contentIcon = (sha1: string): Promise<string | null> => {
    let icon: Promise<string | null> | undefined = iconCache.get(sha1);
    if (!icon) {
        icon = ipcInvoke<string | null>('content.icon', {sha1}).catch((): null => null);
        iconCache.set(sha1, icon);
    }
    return icon;
};

/**
 * @param id     the instance
 * @param folder the world folder
 * @returns the icon of the world as a `data:` URL, `null` without one
 */
export const worldIcon = (id: string, folder: string): Promise<string | null> => ipcInvoke<string | null>('content.worldIcon', {id, folder}).catch((): null => null);

/**
 * @param bytes a size in bytes
 * @returns the size for people, for example `80.9 MB`
 */
export const formatSize = (bytes: number): string => {
    if (bytes < 1024) return `${bytes} B`;
    const units: string[] = ['KB', 'MB', 'GB', 'TB'];
    let value: number = bytes / 1024;
    let unit = 0;
    while (value >= 1024 && unit < units.length - 1) {
        value /= 1024;
        unit++;
    }
    return `${value.toFixed(1)} ${units[unit]}`;
};

/**
 * @param files content files
 * @param query a filter text
 * @returns the files whose name, file name, version or authors contain the text, case ignored
 */
export const filterContent = (files: ContentFile[], query: string): ContentFile[] => {
    const text: string = query.trim().toLowerCase();
    if (!text) return files;
    return files.filter((file: ContentFile) => [file.name, file.file, file.version ?? '', ...file.authors].some((value: string) => value.toLowerCase().includes(text)));
};

/** What installing a project did. */
export interface ContentInstalled {
    /** The file names that were added, the project and its required dependencies. */
    files: string[];
    /** The projects that were installed already. */
    skipped: string[];
}

/**
 * Installs a project with its required dependencies into an instance; resolves when the downloads are done.
 *
 * @param id        the instance
 * @param kind      the kind
 * @param source    the platform
 * @param projectId the project
 * @param versionId the version, `null` for the newest that fits the instance; a world takes the file for the version of
 *                  the instance or else the newest one for an older version
 * @returns what was added, for a world the folder of the new world (a world is never replaced, it gets a new folder)
 */
export const installContent = async (id: string, kind: InstallKind, source: ContentSource, projectId: string, versionId: string | null = null, replace: boolean = false): Promise<ContentInstalled> => {
    const key: string = `${id}:${source}:${projectId}`;
    markInstall(key, true);
    try {
        const result = await ipcInvoke<ContentInstalled>('content.install', {id, kind, source, projectId, versionId: versionId ?? undefined, replace});
        contentChanged(id);
        return result;
    } finally {
        markInstall(key, false);
    }
};

/**
 * The installs that are running, so every install button of a project shows it: `<instance>:<source>:<project>` for
 * content, `pack:<source>:<project>` for modpacks.
 */
export const runningInstalls = ref<Set<string>>(new Set());

/**
 * @param key the key of an install, see {@link runningInstalls}
 * @param running `true` when it starts, `false` when it ends
 */
export const markInstall = (key: string, running: boolean): void => {
    const next: Set<string> = new Set(runningInstalls.value);
    if (running) {
        next.add(key);
    } else {
        next.delete(key);
    }
    runningInstalls.value = next;
};

/** The last change of the files of an instance made through the app; content lists reload when it changes. */
export const contentChange = ref<{ instance: string; revision: number }>({instance: '', revision: 0});

/**
 * Tells the content lists that files of an instance changed, so they reload at once.
 *
 * @param instance the instance
 */
export const contentChanged = (instance: string): void => {
    contentChange.value = {instance, revision: contentChange.value.revision + 1};
};

/**
 * @param id   the instance
 * @param kind the kind
 * @returns the installed projects as `source:projectId` keys
 */
export const installedProjects = async (id: string, kind: ContentFileKind): Promise<Set<string>> => {
    const projects: Record<string, string[]> = await ipcInvoke<Record<string, string[]>>('content.installed', {id, kind});
    const keys = new Set<string>();
    for (const [source, ids] of Object.entries(projects)) {
        for (const projectId of ids) keys.add(`${source}:${projectId}`);
    }
    return keys;
};

/**
 * @param kind a kind of project in the search
 * @returns what it is installed as, `worlds` for worlds, `null` for modpacks (they become instances of their own)
 */
export const installKindOf = (kind: ProjectKind): InstallKind | null => kind === 'world' ? 'worlds' : contentKindOf(kind);

/**
 * @param kind the kind of a project in the search
 * @returns the folder kind of the project, `null` for modpacks and worlds
 */
export const contentKindOf = (kind: ProjectKind): ContentFileKind | null => {
    switch (kind) {
        case 'mod':
            return 'mods';
        case 'resourcepack':
            return 'resourcepacks';
        case 'shader':
            return 'shaders';
        default:
            return null;
    }
};

/**
 * Uses a screenshot as a picture of the instance; only editable instances can change their pictures.
 *
 * @param id   the instance
 * @param file the screenshot file name
 * @param kind which picture: `icon`, `logo`, `thumbnail` or `background`
 */
export const useScreenshotAsImage = (id: string, file: string, kind: 'icon' | 'logo' | 'thumbnail' | 'background'): Promise<void> => ipcInvoke<void>('content.screenshotAsImage', {id, file, kind});

/** Where a picture to save comes from: a screenshot of an instance, a web address or a `data:` URL. */
export type PictureSource = { id: string, file: string } | { url: string } | { data: string };

/**
 * Lets the user save a picture with the native save dialog. The backend reads screenshots and web addresses itself.
 *
 * @param name    the suggested file name, the extension follows the picture
 * @param picture where the picture comes from
 * @returns the name of the saved file, `null` if the dialog was cancelled
 */
export const savePicture = (name: string, picture: PictureSource): Promise<string | null> => ipcInvoke<string | null>('content.savePicture', {name, ...picture});

/**
 * @param src a picture as a `data:` URL or a web address
 * @returns the picture as a `data:` URL, `null` if it couldn't be loaded
 */
export const pictureDataUrl = async (src: string): Promise<string | null> => {
    if (src.startsWith('data:')) return src;
    try {
        const blob: Blob = await (await fetch(src)).blob();
        return await new Promise<string>((resolve, reject) => {
            const reader = new FileReader();
            reader.onload = () => resolve(String(reader.result));
            reader.onerror = () => reject(reader.error);
            reader.readAsDataURL(blob);
        });
    } catch {
        if (!hasBackend() || !/^https?:\/\//.test(src)) return null;
        return ipcInvoke<string>('content.pictureData', {url: src}).catch((): null => null);
    }
};

/**
 * Copies a picture to the clipboard.
 *
 * @param dataUrl the picture as a `data:` URL or a web address
 * @returns `true` if it was copied
 */
export const copyPicture = async (dataUrl: string): Promise<boolean> => {
    try {
        const data: string | null = await pictureDataUrl(dataUrl);
        if (!data) return false;
        const blob: Blob = await (await fetch(data)).blob();
        const png: Blob = blob.type === 'image/png' ? blob : await toPng(blob);
        await navigator.clipboard.write([new ClipboardItem({'image/png': png})]);
        return true;
    } catch {
        return false;
    }
};

/**
 * @param blob a picture in another format
 * @returns the picture as PNG, the clipboard only takes PNG
 */
const toPng = async (blob: Blob): Promise<Blob> => {
    const bitmap: ImageBitmap = await createImageBitmap(blob);
    const canvas: HTMLCanvasElement = document.createElement('canvas');
    canvas.width = bitmap.width;
    canvas.height = bitmap.height;
    canvas.getContext('2d')!.drawImage(bitmap, 0, 0);
    return new Promise<Blob>((resolve, reject) => canvas.toBlob((png: Blob | null) => png ? resolve(png) : reject(new Error('No PNG')), 'image/png'));
};

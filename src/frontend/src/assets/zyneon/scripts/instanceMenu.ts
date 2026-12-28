import {ref} from 'vue';
import type {ContextMenuEntry} from './contextMenu';
import {openContentFolder, type InstanceFolder} from './content';
import {launchMenuEntries, runOutsideView, startInstance, type LaunchHandlers} from './instanceLaunch';
import {instanceRunState, openInstanceFolder, refreshInstanceStates, restartInstance, stopInstance, type LocalInstance} from './instances';
import {instanceSection, keepSectionFor, settingsTab} from './libraryState';
import {exportPack, repairInstance, type PackExportFormat} from './packs';

/** A message about an action of the instance menu, shown by the library page. */
export interface LibraryNotice {
    /** The translation key. */
    key: string;
    /** The values for the translation. */
    params?: Record<string, unknown>;
    /** `true` for a failure. */
    error: boolean;
    /** `true` to keep it until the next message, for example while something runs. */
    sticky?: boolean;
}

/** The last message of the instance menu, `null` without one. */
export const libraryNotice = ref<LibraryNotice | null>(null);

/** Hides the message again after a while. */
let noticeTimer: ReturnType<typeof setTimeout> | undefined;

/**
 * Shows a message of the instance menu for a few seconds.
 *
 * @param notice the message
 */
export const showLibraryNotice = (notice: LibraryNotice): void => {
    libraryNotice.value = notice;
    clearTimeout(noticeTimer);
    if (notice.sticky) return;
    noticeTimer = setTimeout((): void => {
        libraryNotice.value = null;
    }, 6000);
};

/** The export the dialog asks about, `null` while it is closed; shown by the library page. */
export const exportRequest = ref<{ instance: LocalInstance; format: PackExportFormat } | null>(null);

/** The export formats in the order of the menu, with their icons. */
const EXPORT_FORMATS: { format: PackExportFormat; icon: string }[] = [
    {format: 'nexpack', icon: 'icon-package'},
    {format: 'mrpack', icon: 'icon-file-archive'},
    {format: 'curseforge', icon: 'icon-file-archive'}
];

/**
 * Exports an instance and shows the result.
 *
 * @param instance the instance
 * @param format   the format
 * @param include  the top level files and folders to put into the pack, the default ones without it
 */
export const runExport = async (instance: LocalInstance, format: PackExportFormat, include?: string[]): Promise<void> => {
    showLibraryNotice({key: 'pages.library.menu.instance.exporting', params: {name: instance.name}, error: false, sticky: true});
    try {
        const result = await exportPack(instance.id, format, include);
        if (!result) {
            libraryNotice.value = null;
            return;
        }
        showLibraryNotice({key: 'pages.library.menu.instance.exported', params: {name: instance.name, referenced: result.referenced, included: result.included}, error: false});
    } catch {
        showLibraryNotice({key: 'pages.library.menu.instance.exportFailed', params: {name: instance.name}, error: true});
    }
};

/**
 * Repairs an instance and shows the result.
 *
 * @param instance the instance
 */
const runRepair = async (instance: LocalInstance): Promise<void> => {
    showLibraryNotice({key: 'pages.library.menu.instance.repairing', params: {name: instance.name}, error: false, sticky: true});
    try {
        await repairInstance(instance.id);
        showLibraryNotice({key: 'pages.library.menu.instance.repaired', params: {name: instance.name}, error: false});
    } catch {
        showLibraryNotice({key: 'pages.library.menu.instance.repairFailed', params: {name: instance.name}, error: true});
    }
};

/** The instance the delete dialog asks about, `null` while it is closed; shown by the library page. */
export const deleteRequest = ref<LocalInstance | null>(null);

/** The folders of the folder submenu in their order, with their icons; `null` is the game directory itself. */
const FOLDERS: { folder: InstanceFolder | null; key: string; icon: string }[] = [
    {folder: null, key: 'main', icon: 'icon-folder-open'},
    {folder: 'mods', key: 'mods', icon: 'icon-puzzle'},
    {folder: 'worlds', key: 'worlds', icon: 'icon-globe'},
    {folder: 'resourcepacks', key: 'resourcepacks', icon: 'icon-palette'},
    {folder: 'shaders', key: 'shaders', icon: 'icon-sun'},
    {folder: 'screenshots', key: 'screenshots', icon: 'icon-image'},
    {folder: 'logs', key: 'logs', icon: 'icon-file-text'},
    {folder: 'crash-reports', key: 'crashReports', icon: 'icon-bug'}
];

/**
 * Opens a folder of an instance in the file manager and shows a message if that fails.
 *
 * @param instance the instance
 * @param folder   the folder, the game directory with `null`
 */
const openFolder = async (instance: LocalInstance, folder: InstanceFolder | null): Promise<void> => {
    try {
        await (folder === null ? openInstanceFolder(instance.id) : openContentFolder(instance.id, folder));
    } catch {
        showLibraryNotice({key: 'pages.library.menu.instance.folderFailed', params: {name: instance.name}, error: true});
    }
};

/** What the place that opens the menu can do with the instance. */
export interface InstanceMenuActions {
    /**
     * Shows the instance, leave it out where it is shown already. With it the menu also gets the play button and its
     * menu, since the play button isn't next to it.
     */
    open?: () => void;
    /** Asks the player to sign in, for a start without an account. */
    loginRequired?: () => void;
}

/**
 * The play button and the entries of its menu, for a menu outside the instance view.
 *
 * @param instance the instance
 * @param handlers what a start outside the view needs
 * @returns the entries
 */
const playEntries = (instance: LocalInstance, handlers: LaunchHandlers): ContextMenuEntry[] => {
    const {state, games} = instanceRunState(instance.id);
    const running = state === 'RUNNING';
    const busy = state === 'PREPARING' || state === 'UPDATING';
    const run = (work: () => Promise<unknown>): void => {
        void runOutsideView(work, handlers).then(refreshInstanceStates);
    };
    return [
        {
            id: 'play',
            labelKey: running ? 'pages.library.menu.instance.stop' : 'pages.library.menu.instance.play',
            icon: running ? 'icon-square' : 'icon-play',
            danger: running,
            disabled: busy,
            action: () => run(() => running ? stopInstance(instance.id) : startInstance(instance, {}, handlers))
        },
        ...(busy ? [] : launchMenuEntries(running, games, {
            launch: options => run(() => startInstance(instance, options, handlers)),
            restart: () => run(() => restartInstance(instance.id)),
            stop: game => run(() => stopInstance(instance.id, game))
        }))
    ];
};

/**
 * The entries of the menu of an instance: the three-dot button of the instance and the right click on an instance.
 *
 * @param instance the instance
 * @param actions  what the place that opens the menu can do
 * @returns the entries
 */
export const instanceMenu = (instance: LocalInstance, actions: InstanceMenuActions = {}): ContextMenuEntry[] => {
    const open = actions.open;
    const handlers: LaunchHandlers = {open: () => open?.(), loginRequired: () => actions.loginRequired?.()};
    return [
        {id: 'open', labelKey: 'pages.library.menu.instance.open', icon: 'icon-log-in', visible: !!open, action: () => open?.()},
        ...(open ? playEntries(instance, handlers) : []),
        {
            id: 'settings',
            labelKey: 'pages.library.menu.instance.settings',
            icon: 'icon-settings',
            action: () => {
                if (open) keepSectionFor(instance.id);
                instanceSection.value = 'settings';
                settingsTab.value = 'instance';
                open?.();
            }
        },
        {separator: true},
        {
            id: 'folder',
            labelKey: 'pages.library.menu.instance.folder',
            icon: 'icon-folder-open',
            action: () => void openFolder(instance, null),
            children: FOLDERS.map(entry => ({
                id: 'folder-' + entry.key,
                labelKey: 'pages.library.menu.instance.folders.' + entry.key,
                icon: entry.icon,
                action: () => void openFolder(instance, entry.folder)
            }))
        },
        {
            id: 'export',
            labelKey: 'pages.library.menu.instance.export',
            icon: 'icon-share',
            children: EXPORT_FORMATS.map(entry => ({
                id: 'export-' + entry.format,
                labelKey: 'pages.library.menu.instance.formats.' + entry.format,
                icon: entry.icon,
                action: () => {
                    exportRequest.value = {instance, format: entry.format};
                }
            }))
        },
        {id: 'repair', labelKey: 'pages.library.menu.instance.repair', icon: 'icon-wrench', action: () => void runRepair(instance)},
        {separator: true},
        {
            id: 'delete',
            labelKey: 'pages.library.menu.instance.delete',
            icon: 'icon-trash-2',
            danger: true,
            action: () => {
                deleteRequest.value = instance;
            }
        }
    ];
};

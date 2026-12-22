import {ref} from 'vue';
import type {ContextMenuEntry} from './contextMenu';
import {openInstanceFolder, type LocalInstance} from './instances';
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
    {format: 'nexpack', icon: 'bi bi-box-seam'},
    {format: 'mrpack', icon: 'bi bi-file-earmark-zip'},
    {format: 'curseforge', icon: 'bi bi-file-earmark-zip'}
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

/** What the place that opens the menu can do with the instance. */
export interface InstanceMenuActions {
    /** Shows the instance, leave it out where it is shown already. */
    open?: () => void;
    /** Starts the instance, leave it out where the play button is next to the menu. */
    play?: () => void;
}

/**
 * The entries of the menu of an instance: the three-dot button of the instance and the right click on an instance.
 *
 * @param instance the instance
 * @param actions  what the place that opens the menu can do
 * @returns the entries
 */
export const instanceMenu = (instance: LocalInstance, actions: InstanceMenuActions = {}): ContextMenuEntry[] => [
    {id: 'open', labelKey: 'pages.library.menu.instance.open', icon: 'bi bi-box-arrow-in-right', visible: !!actions.open, action: () => actions.open?.()},
    {id: 'play', labelKey: 'pages.library.menu.instance.play', icon: 'bi bi-play-fill', visible: !!actions.play, action: () => actions.play?.()},
    {separator: true},
    {id: 'folder', labelKey: 'pages.library.menu.instance.folder', icon: 'bi bi-folder2-open', action: () => void openInstanceFolder(instance.id)},
    {
        id: 'export',
        labelKey: 'pages.library.menu.instance.export',
        icon: 'bi bi-box-arrow-up',
        children: EXPORT_FORMATS.map(entry => ({
            id: 'export-' + entry.format,
            labelKey: 'pages.library.menu.instance.formats.' + entry.format,
            icon: entry.icon,
            action: () => {
                exportRequest.value = {instance, format: entry.format};
            }
        }))
    },
    {id: 'repair', labelKey: 'pages.library.menu.instance.repair', icon: 'bi bi-wrench-adjustable', action: () => void runRepair(instance)}
];

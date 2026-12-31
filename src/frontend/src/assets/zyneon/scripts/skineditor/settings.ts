import {reactive, watch} from "vue";
import type {SkinFormat, SkinModel} from "./types.ts";

/** Where new skins are stored: in the skin folder of the NEX App or at a place the user picks. */
export type SkinStorageMode = 'nex' | 'custom';

/** The preferences of the skin editor. */
export interface SkinEditorSettings {
    /** Whether the previous tool is selected again after the colour picker was used. */
    returnFromPicker: boolean;
    /** Whether the pixel grid of the 2D view is shown for new windows. */
    grid2d: boolean;
    /** Whether the pixel grid is shown on the inner layer of the 3D view. */
    grid3dBase: boolean;
    /** Whether the pixel grid is shown on the outer layer of the 3D view. */
    grid3dOverlay: boolean;
    /** Whether the 3D view shades the faces of the model. */
    shading: boolean;
    /** Whether the middle mouse button fills while a pencil is selected. */
    middleClickFills: boolean;
    /** The format that is preselected for new skins. */
    defaultFormat: SkinFormat;
    /** The arm model that is preselected for new skins. */
    defaultModel: SkinModel;
    /** The resolution scale that is preselected for new skins. */
    defaultScale: number;
    /** Where new skins are stored by default. */
    defaultStorage: SkinStorageMode;
    /** How many steps of undo history are kept per skin. */
    historySteps: number;
    /** Whether unsaved work is kept as a draft and restored after a restart. */
    autosaveDrafts: boolean;
    /**
     * The render effects in the editor: `false` turns off shadows, blur and the glow of the theme and draws the views on
     * an opaque background, `null` follows the render effects of the app.
     */
    renderEffects: boolean | null;
    /** Whether the 3D view is used, without it the editor only shows the flat texture. */
    enable3d: boolean;
    /** Which graphics card the 3D view asks for. */
    gpuPreference: GpuPreference;
    /** Whether the edges in the 3D view are smoothed. */
    antialias: boolean;
    /** The largest number of screen pixels per CSS pixel the 3D view renders, `0` follows the display up to 2. */
    renderScale: number;
    /** Whether the layer list shows live previews of the layers. */
    layerThumbnails: boolean;
    /** The options of the last skin created with the new skin dialog, `null` before the first one. */
    lastNew: LastNewSkin | null;
    /** The pose the 3D player of the skin library starts with. */
    libraryPose: LibraryPose;
    /** Whether the 3D player of the skin library makes a random gesture now and then while it idles. */
    libraryGestures: boolean;
}

/** The poses the 3D player of the skin library can start with: standing still, idling or walking. */
export type LibraryPose = 'stand' | 'idle' | 'walk';

/** Which graphics card the 3D view asks the browser for. */
export type GpuPreference = 'default' | 'high-performance' | 'low-power';

/** The options a skin was created with, offered again on the start page. */
export interface LastNewSkin {
    format: SkinFormat;
    model: SkinModel;
    scale: number;
}

/** The values used until the user changes something. */
export const DEFAULT_SKIN_EDITOR_SETTINGS: SkinEditorSettings = {
    returnFromPicker: true,
    grid2d: true,
    grid3dBase: false,
    grid3dOverlay: false,
    shading: true,
    middleClickFills: true,
    defaultFormat: 'modern',
    defaultModel: 'classic',
    defaultScale: 1,
    defaultStorage: 'nex',
    historySteps: 500,
    autosaveDrafts: true,
    renderEffects: null,
    enable3d: true,
    gpuPreference: 'default',
    antialias: true,
    renderScale: 0,
    layerThumbnails: true,
    lastNew: null,
    libraryPose: 'idle',
    libraryGestures: true
};

/** The preferences shown together in one card of the settings, each card can be reset on its own. */
export const SKIN_EDITOR_SETTING_GROUPS = {
    library: ['libraryPose', 'libraryGestures'],
    tools: ['returnFromPicker', 'middleClickFills', 'historySteps'],
    view: ['grid2d', 'grid3dBase', 'grid3dOverlay', 'shading', 'renderEffects'],
    project: ['autosaveDrafts', 'defaultFormat', 'defaultModel', 'defaultScale', 'defaultStorage'],
    performance: ['enable3d', 'gpuPreference', 'antialias', 'renderScale', 'layerThumbnails']
} satisfies Record<string, (keyof SkinEditorSettings)[]>;

/** The key the settings are stored under in the local storage. */
const STORAGE_KEY = 'nexapp.neo.skineditor.settings';

function load(): SkinEditorSettings {
    const settings: SkinEditorSettings = {...DEFAULT_SKIN_EDITOR_SETTINGS};
    try {
        const raw = localStorage.getItem(STORAGE_KEY);
        if (raw) {
            const stored = JSON.parse(raw) as Record<string, unknown>;
            const target = settings as unknown as Record<string, unknown>;
            for (const key of Object.keys(DEFAULT_SKIN_EDITOR_SETTINGS)) {
                if (key in stored && (typeof stored[key] === typeof target[key] || key === 'lastNew' || (key === 'renderEffects' && (stored[key] === null || typeof stored[key] === 'boolean')))) {
                    target[key] = stored[key];
                }
            }
        }
    } catch {
        return {...DEFAULT_SKIN_EDITOR_SETTINGS};
    }
    return settings;
}

/** The shared, reactive settings of every skin editor in this window. */
export const skinEditorSettings: SkinEditorSettings = reactive(load());

let applyingExternal = false;

watch(skinEditorSettings, () => {
    if (applyingExternal) {
        return;
    }
    try {
        localStorage.setItem(STORAGE_KEY, JSON.stringify(skinEditorSettings));
    } catch {
        return;
    }
}, {deep: true});

window.addEventListener('storage', (event: StorageEvent) => {
    if (event.key !== STORAGE_KEY) {
        return;
    }
    applyingExternal = true;
    Object.assign(skinEditorSettings, load());
    queueMicrotask(() => {
        applyingExternal = false;
    });
});

/**
 * Sets preferences back to their defaults.
 *
 * @param keys the preferences to reset, all if none are given
 */
export function resetSkinEditorSettings(...keys: (keyof SkinEditorSettings)[]): void {
    const target = skinEditorSettings as unknown as Record<string, unknown>;
    const defaults = DEFAULT_SKIN_EDITOR_SETTINGS as unknown as Record<string, unknown>;
    for (const key of keys.length ? keys : Object.keys(DEFAULT_SKIN_EDITOR_SETTINGS) as (keyof SkinEditorSettings)[]) {
        target[key] = defaults[key];
    }
}

/**
 * @returns `true` if one of the preferences differs from its default
 */
export function isSkinEditorSettingChanged(...keys: (keyof SkinEditorSettings)[]): boolean {
    const current = skinEditorSettings as unknown as Record<string, unknown>;
    const defaults = DEFAULT_SKIN_EDITOR_SETTINGS as unknown as Record<string, unknown>;
    return keys.some(key => current[key] !== defaults[key]);
}


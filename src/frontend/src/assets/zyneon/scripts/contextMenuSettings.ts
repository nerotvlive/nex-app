import type {ContextMenuEntry, ContextMenuItem} from "./contextMenu";
import {i18n} from "./lang";
import {ANIMATION_LEVELS, ROUNDING_RANGE, SCALE_RANGE, ZyneonSettings} from "./settings";
import {isApp} from "./shared";
import {NEW_TAB_PAGE_KEY, openTab, START_LAST_PAGE, START_NEW_TAB, START_PAGE_KEY} from "./tabs";
import {hasBackend, ipcInvoke} from "./api";
import {discordStatus, setDiscordEnabled} from "./discord";
import type {InstanceField, InstanceSettingsData, InstanceValues} from "./instances";
import {
    DEFAULT_SKIN_EDITOR_SETTINGS,
    resetSkinEditorSettings,
    SKIN_EDITOR_SETTING_GROUPS,
    type SkinEditorSettings,
    skinEditorSettings
} from "./skineditor/settings";

/**
 * The settings submenu of the development menu: every setting of the app as a switch or a list of choices, grouped like
 * the settings page, so they can be changed quickly while developing. Numbers get a few useful presets, each group ends
 * with an entry that opens its page of the settings.
 */

/** The bridge functions of the app window that keep settings in the backend. */
interface SettingsBridge {
    getRememberWindow?: () => Promise<unknown>;
    setRememberWindow?: (remember: boolean) => Promise<unknown>;
}

/** The settings that live in the backend, loaded in the background so the menu can open at once. */
interface BackendSettings {
    /** Whether the Discord status can be shown, `null` until known. */
    discordAvailable: boolean | null;
    /** Whether the Discord status is shown. */
    discordEnabled: boolean;
    /** Whether the window remembers its size and position, `null` if the window can't tell. */
    rememberWindow: boolean | null;
    /** The default settings of all instances, `null` until loaded. */
    instanceDefaults: InstanceValues | null;
}

const bridge = window as unknown as SettingsBridge;

const backend: BackendSettings = {
    discordAvailable: null,
    discordEnabled: false,
    rememberWindow: null,
    instanceDefaults: null
};

/** The pages a new tab can show, as in the general settings. */
const START_PAGES = [
    {path: "/dashboard", labelKey: "menu.dashboard", app: true},
    {path: "/discover", labelKey: "menu.discover", app: true},
    {path: "/library", labelKey: "menu.library", app: true},
    {path: "/skins", labelKey: "menu.skins", app: false}
];

/** The languages, `auto` follows the system. */
const LANGUAGES = ["auto", "en", "de", "fr"] as const;

/** The scale presets in percent. */
const SCALES = [75, 90, 100, 110, 125, 150];

/** The rounding presets in percent. */
const ROUNDINGS = [0, 50, 100, 150, 200];

/** The memory presets in MB. */
const MEMORY_PRESETS = [2048, 4096, 6144, 8192, 12288, 16384];

/** The window size presets of the game, `0×0` is the size the game picks. */
const RESOLUTIONS = [[0, 0], [854, 480], [1280, 720], [1600, 900], [1920, 1080]];

/** The skin editor settings with a list of choices, the others are switches or numbers. */
const SKIN_EDITOR_CHOICES: Partial<Record<keyof SkinEditorSettings, { value: string | number, label?: string, labelKey?: string }[]>> = {
    defaultFormat: [{value: "modern", label: "64×64 (1.8+)"}, {value: "legacy", label: "64×32"}],
    defaultModel: [{value: "classic", labelKey: "pages.skineditor.model.classic"}, {value: "slim", labelKey: "pages.skineditor.model.slim"}],
    defaultScale: [1, 2, 4, 8, 16].map(scale => ({value: scale, label: (64 * scale) + " px"})),
    defaultStorage: [{value: "nex", labelKey: "pages.skineditor.storage.nex"}, {value: "custom", labelKey: "pages.skineditor.storage.custom"}],
    gpuPreference: [
        {value: "default", labelKey: "pages.settings.skineditor.gpuPreference.default"},
        {value: "high-performance", labelKey: "pages.settings.skineditor.gpuPreference.highPerformance"},
        {value: "low-power", labelKey: "pages.settings.skineditor.gpuPreference.lowPower"}
    ],
    renderScale: [
        {value: 0, labelKey: "pages.settings.skineditor.renderScale.auto"},
        {value: 1, label: "100 %"},
        {value: 1.5, label: "150 %"},
        {value: 2, label: "200 %"}
    ],
    historySteps: [100, 250, 500, 1000, 2500, 5000].map(steps => ({value: steps, label: String(steps)}))
};

/**
 * Loads the settings that live in the backend. The menu shows the last known values, this keeps them current.
 */
export async function refreshBackendSettings(): Promise<void> {
    const jobs: Promise<void>[] = [];
    if (hasBackend()) {
        jobs.push(discordStatus().then(status => {
            backend.discordAvailable = status.available;
            backend.discordEnabled = status.enabled;
        }).catch(() => undefined));
    }
    if (ZyneonSettings.canChangeFrame && typeof bridge.getRememberWindow === "function") {
        jobs.push(bridge.getRememberWindow().then(remember => {
            backend.rememberWindow = remember === true;
        }).catch(() => undefined));
    }
    if (hasBackend()) {
        jobs.push(ipcInvoke<InstanceSettingsData>("instances.settings", {}).then(data => {
            backend.instanceDefaults = data.defaults;
        }).catch(() => undefined));
    }
    await Promise.all(jobs);
}

/**
 * @param value     the value to compare
 * @param presets   the presets
 * @returns the preset closest to the value
 */
function nearest(value: number, presets: number[]): number {
    return presets.reduce((best, preset) => Math.abs(preset - value) < Math.abs(best - value) ? preset : best, presets[0]);
}

/**
 * @param page the section of the settings page
 * @returns the entry that opens that section in a new tab
 */
function openEntry(page: string): ContextMenuEntry[] {
    return [
        {separator: true},
        {
            id: "open-" + page,
            labelKey: "contextMenu.settings.open",
            icon: "bi bi-box-arrow-up-right",
            action: () => {
                openTab("/settings?view=" + page);
            }
        }
    ];
}

/**
 * Sets the language like the language switcher does: a language is stored, `auto` follows the system.
 *
 * @param language the language
 */
function setLanguage(language: typeof LANGUAGES[number]): void {
    const locale = i18n.global.locale as unknown as { value: string };
    if (language === "auto") {
        localStorage.removeItem("user-lang");
        const system = navigator.language.split("-")[0];
        locale.value = ["en", "de", "fr"].includes(system) ? system : "en";
    } else {
        localStorage.setItem("user-lang", language);
        locale.value = language;
    }
    ZyneonSettings.reloadMain();
}

/** @returns the entries of the general settings */
function generalEntries(): ContextMenuItem {
    const language = localStorage.getItem("user-lang") ?? "auto";
    const startPage = localStorage.getItem(NEW_TAB_PAGE_KEY) ?? "/dashboard";
    const launchPage = localStorage.getItem(START_PAGE_KEY) ?? START_NEW_TAB;
    const children: ContextMenuEntry[] = [
        {
            id: "language",
            labelKey: "pages.start.setup.language.title",
            icon: "bi bi-translate",
            children: LANGUAGES.map(code => ({
                id: "language-" + code,
                labelKey: "languages." + code + ".name",
                checked: language === code,
                action: () => setLanguage(code)
            }))
        },
        {
            id: "startPage",
            labelKey: "pages.settings.general.basics.landingPage.title",
            icon: "bi bi-house",
            children: START_PAGES.filter(page => isApp || !page.app).map(page => ({
                id: "startPage-" + page.path,
                labelKey: page.labelKey,
                checked: startPage === page.path,
                action: () => localStorage.setItem(NEW_TAB_PAGE_KEY, page.path)
            }))
        },
        {
            id: "launchPage",
            labelKey: "pages.settings.general.basics.startPage.title",
            icon: "bi bi-rocket-takeoff",
            children: [
                {id: "launchPage-" + START_NEW_TAB, labelKey: "pages.settings.general.basics.startPage.newTab"},
                {id: "launchPage-" + START_LAST_PAGE, labelKey: "pages.settings.general.basics.startPage.last"},
                ...START_PAGES.filter(page => isApp || !page.app).map(page => ({id: "launchPage-" + page.path, labelKey: page.labelKey}))
            ].map(entry => {
                const value = entry.id.substring("launchPage-".length);
                return {...entry, checked: launchPage === value, action: () => localStorage.setItem(START_PAGE_KEY, value)};
            })
        },
        {
            id: "menuExpanded",
            labelKey: "contextMenu.settings.menuExpanded",
            icon: "bi bi-layout-sidebar",
            checked: ZyneonSettings.isMenuExpanded,
            action: () => ZyneonSettings.setMenuExpanded(!ZyneonSettings.isMenuExpanded)
        }
    ];
    if (backend.discordAvailable !== null) {
        children.push({
            id: "discordRpc",
            labelKey: "pages.settings.general.privacy.discordRPC.title",
            icon: "bi bi-discord",
            checked: backend.discordEnabled,
            disabled: !backend.discordAvailable,
            action: () => {
                backend.discordEnabled = !backend.discordEnabled;
                void setDiscordEnabled(backend.discordEnabled).catch(() => undefined);
            }
        });
    }
    children.push(...openEntry("general"));
    return {id: "settings-general", labelKey: "pages.settings.menu.general", icon: "bi bi-gear-wide-connected", children};
}

/** @returns the entries of the appearance settings */
function appearanceEntries(): ContextMenuItem {
    const appearance = ZyneonSettings.appearance;
    const active = ZyneonSettings.activeTheme;
    const scale = nearest(Math.round(appearance.scale * 100), SCALES);
    const rounding = nearest(Math.round(appearance.rounding * 100), ROUNDINGS);
    const toggle = (id: "transparency" | "shadows" | "classicMenu" | "nativeWindowBackdrop", labelKey: string, icon: string): ContextMenuItem => ({
        id: "appearance-" + id,
        labelKey,
        icon,
        checked: appearance[id],
        action: () => {
            appearance[id] = !appearance[id];
        }
    });
    const children: ContextMenuEntry[] = [
        {
            id: "theme",
            labelKey: "pages.settings.appearance.themes.title",
            icon: "bi bi-palette",
            children: ZyneonSettings.themes.map(theme => ({
                id: "theme-" + theme.id,
                label: theme.builtIn ? undefined : theme.name,
                labelKey: theme.builtIn ? "pages.settings.appearance.themes.builtIn." + theme.id : undefined,
                checked: active?.id === theme.id,
                action: () => ZyneonSettings.applyTheme(theme)
            }))
        },
        {
            id: "appearance-light",
            labelKey: "pages.settings.appearance.colors.light.title",
            icon: "bi bi-sun",
            checked: appearance.light,
            action: () => ZyneonSettings.setLight(!appearance.light)
        },
        {
            id: "animations",
            labelKey: "pages.settings.appearance.personal.animations.title",
            icon: "bi bi-magic",
            children: ANIMATION_LEVELS.map(level => ({
                id: "animations-" + level,
                labelKey: "pages.settings.appearance.personal.animations." + level,
                checked: appearance.animations === level,
                action: () => {
                    appearance.animations = level;
                }
            }))
        },
        {
            id: "scale",
            labelKey: "pages.settings.appearance.display.scale.title",
            icon: "bi bi-arrows-angle-expand",
            children: SCALES.filter(value => value >= SCALE_RANGE.min * 100 && value <= SCALE_RANGE.max * 100).map(value => ({
                id: "scale-" + value,
                label: value + " %",
                checked: scale === value,
                action: () => {
                    appearance.scale = value / 100;
                }
            }))
        },
        {
            id: "rounding",
            labelKey: "pages.settings.appearance.display.borderRadiusMultiplier.title",
            icon: "bi bi-app",
            children: ROUNDINGS.filter(value => value >= ROUNDING_RANGE.min * 100 && value <= ROUNDING_RANGE.max * 100).map(value => ({
                id: "rounding-" + value,
                label: value + " %",
                checked: rounding === value,
                action: () => {
                    appearance.rounding = value / 100;
                }
            }))
        },
        {separator: true},
        toggle("transparency", "pages.settings.appearance.personal.transparency.title", "bi bi-transparency"),
        toggle("shadows", "pages.settings.appearance.personal.shadows.title", "bi bi-shadows"),
        toggle("classicMenu", "pages.settings.appearance.display.classicMenu.title", "bi bi-layout-sidebar-inset"),
        toggle("nativeWindowBackdrop", "pages.settings.appearance.display.backdrop.title", "bi bi-window-stack")
    ];
    if (ZyneonSettings.canChangeFrame) {
        children.push({
            id: "nativeFrame",
            labelKey: "pages.settings.appearance.display.nativeFrame.title",
            icon: "bi bi-window",
            checked: !ZyneonSettings.isBorderless,
            action: () => ZyneonSettings.setNativeFrame(ZyneonSettings.isBorderless)
        });
    }
    if (backend.rememberWindow !== null) {
        children.push({
            id: "rememberWindow",
            labelKey: "pages.settings.appearance.display.rememberWindow.title",
            icon: "bi bi-aspect-ratio",
            checked: backend.rememberWindow,
            action: () => {
                backend.rememberWindow = !backend.rememberWindow;
                void bridge.setRememberWindow?.(backend.rememberWindow);
            }
        });
    }
    children.push(
        {separator: true},
        {
            id: "appearance-reset",
            labelKey: "pages.settings.appearance.reset",
            icon: "bi bi-arrow-counterclockwise",
            danger: true,
            action: () => ZyneonSettings.resetAppearance()
        },
        ...openEntry("appearance")
    );
    return {id: "settings-appearance", labelKey: "pages.settings.menu.appearance", icon: "bi bi-palette", children};
}

/** @returns the entries of the skin editor settings, one submenu per group as on the settings page */
function skinEditorEntries(): ContextMenuItem {
    const values = skinEditorSettings as unknown as Record<string, unknown>;
    const groups = Object.entries(SKIN_EDITOR_SETTING_GROUPS).map(([group, keys]) => ({
        id: "skinEditor-" + group,
        labelKey: "pages.settings.skineditor." + group + ".title",
        children: (keys as (keyof SkinEditorSettings)[])
            .filter(key => isApp || key !== "defaultStorage")
            .map(key => skinEditorEntry(key, values))
    }) as ContextMenuItem);
    return {
        id: "settings-skinEditor",
        labelKey: "pages.settings.menu.skineditor",
        icon: "bi bi-brush",
        children: [
            ...groups,
            {separator: true},
            {
                id: "skinEditor-reset",
                labelKey: "pages.settings.appearance.reset",
                icon: "bi bi-arrow-counterclockwise",
                danger: true,
                action: () => resetSkinEditorSettings(...(Object.keys(DEFAULT_SKIN_EDITOR_SETTINGS) as (keyof SkinEditorSettings)[]))
            },
            ...openEntry("skineditor")
        ]
    };
}

/**
 * @param key    a skin editor setting
 * @param values the settings
 * @returns a switch for a boolean setting, a list of choices otherwise
 */
function skinEditorEntry(key: keyof SkinEditorSettings, values: Record<string, unknown>): ContextMenuItem {
    const labelKey = "pages.settings.skineditor." + key + ".title";
    const choices = SKIN_EDITOR_CHOICES[key];
    if (!choices) {
        return {
            id: "skinEditor-" + key,
            labelKey,
            checked: values[key] === true,
            action: () => {
                values[key] = values[key] !== true;
            }
        };
    }
    return {
        id: "skinEditor-" + key,
        labelKey,
        children: choices.map(choice => ({
            id: "skinEditor-" + key + "-" + choice.value,
            label: choice.label,
            labelKey: choice.labelKey,
            checked: values[key] === choice.value,
            action: () => {
                values[key] = choice.value;
            }
        }))
    };
}

/**
 * Saves a default setting of all instances.
 *
 * @param field the setting
 * @param value the new value
 */
function saveInstanceDefault(field: InstanceField, value: unknown): void {
    if (backend.instanceDefaults) {
        (backend.instanceDefaults as unknown as Record<string, unknown>)[field] = value;
    }
    void ipcInvoke<InstanceSettingsData>("instances.setting", {field, value})
        .then(data => {
            backend.instanceDefaults = data.defaults;
        })
        .catch(() => void refreshBackendSettings());
}

/** @returns the entries of the default settings of all instances, empty without a backend */
function instanceEntries(): ContextMenuItem[] {
    const defaults = backend.instanceDefaults;
    if (!defaults) {
        return [];
    }
    const toggle = (field: "fullscreen" | "minimizeOnStart" | "restoreOnExit", labelKey: string, icon: string): ContextMenuItem => ({
        id: "instances-" + field,
        labelKey,
        icon,
        checked: defaults[field],
        action: () => saveInstanceDefault(field, !defaults[field])
    });
    return [{
        id: "settings-instances",
        labelKey: "pages.settings.menu.instance",
        icon: "bi bi-controller",
        children: [
            toggle("fullscreen", "pages.settings.instance.window.fullscreen.title", "bi bi-fullscreen"),
            {
                id: "instances-resolution",
                labelKey: "contextMenu.settings.resolution",
                icon: "bi bi-aspect-ratio",
                children: RESOLUTIONS.map(([width, height]) => ({
                    id: "instances-resolution-" + width + "x" + height,
                    label: width === 0 ? undefined : width + " × " + height,
                    labelKey: width === 0 ? "contextMenu.settings.resolutionDefault" : undefined,
                    checked: defaults.width === width && defaults.height === height,
                    action: () => {
                        saveInstanceDefault("width", width);
                        saveInstanceDefault("height", height);
                    }
                }))
            },
            {
                id: "instances-memory",
                labelKey: "pages.settings.java.arguments.memory.title",
                icon: "bi bi-memory",
                children: MEMORY_PRESETS.map(memory => ({
                    id: "instances-memory-" + memory,
                    label: (memory / 1024) + " GB",
                    checked: defaults.memory === memory,
                    action: () => saveInstanceDefault("memory", memory)
                }))
            },
            {separator: true},
            toggle("minimizeOnStart", "pages.settings.instance.startStopBehavior.minimize.title", "bi bi-dash-square"),
            toggle("restoreOnExit", "pages.settings.instance.startStopBehavior.restore.title", "bi bi-window-fullscreen"),
            ...openEntry("instance")
        ]
    }];
}

/**
 * @returns the settings submenu, its values are read when the menu opens; the backend values are loaded again in the
 * background for the next time
 */
export function settingsEntries(): ContextMenuItem {
    void refreshBackendSettings();
    return {
        id: "settings",
        labelKey: "contextMenu.settings.title",
        icon: "bi bi-sliders",
        children: [
            generalEntries(),
            appearanceEntries(),
            skinEditorEntries(),
            ...instanceEntries(),
            {separator: true},
            {
                id: "settings-open",
                labelKey: "contextMenu.settings.openAll",
                icon: "bi bi-gear",
                action: () => {
                    openTab("/settings");
                }
            }
        ]
    };
}

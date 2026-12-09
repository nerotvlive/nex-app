import {reactive, ref, watch} from "vue";
import {WindowControls} from "./windowControls.ts";

declare global {
    interface Window {
        themeList?: () => Promise<unknown>;
        themeWrite?: (id: string, name: string, values: ThemeValues) => Promise<unknown>;
        themeDelete?: (id: string) => Promise<unknown>;
        nexThemesChanged?: () => void;
        setNativeTitlebar?: (caption: string, text: string) => void;
    }
}

/** The look of the frontend, stored in the local storage and shared by all windows. */
export interface Appearance {
    /** The accent color as hex color. */
    accent: string;
    /** The background color of all windows as hex color. */
    background: string;
    /** The color of text and icons as hex color. */
    foreground: string;
    /** The color of the glow in the bottom right corner as hex color, or `accent` to follow the accent color. */
    glow: string;
    /** The strength of the glow, from 0 to 1. */
    glowStrength: number;
    /** The size of text and elements, 1 is the normal size. */
    scale: number;
    /** The multiplier of all corner radii, 0 makes every corner sharp. */
    rounding: number;
    /** Uses the darker classic look for the menu and the window background. */
    classicMenu: boolean;
    /** The color of the menu and the window background with the classic menu as hex color, or `auto` for black in dark and white in light mode. */
    classicMenuColor: string;
    /** Optimises overlays, inputs and buttons for a light background, see `:root.zyn-light` in theme.css. */
    light: boolean;
    /** `false` turns off all transparency and blur, a personal preference that themes don't change. */
    transparency: boolean;
    /** `false` turns off all shadows, a personal preference that themes don't change. */
    shadows: boolean;
    /** 'true' makes the UI background transparent to let the native window background show through. */
    nativeWindowBackdrop: boolean;
    /** Which animations play, a personal preference that themes don't change. */
    animations: AnimationLevel;
}

/** How many animations play: `none`, `reduced` (only the side menu slides) or `all`. */
export type AnimationLevel = "none" | "reduced" | "all";

/** The animation levels in the order of the selector. */
export const ANIMATION_LEVELS: readonly AnimationLevel[] = Object.freeze(["none", "reduced", "all"]);

/** The appearance of a fresh installation. */
export const DEFAULT_APPEARANCE: Readonly<Appearance> = Object.freeze({
    accent: "#8400FF",
    background: "#131316",
    foreground: "#FFFFFF",
    glow: "accent",
    glowStrength: 0.15,
    scale: 1,
    rounding: 1,
    classicMenu: false,
    classicMenuColor: "auto",
    light: false,
    transparency: true,
    shadows: true,
    nativeWindowBackdrop: false,
    animations: "all"
});


/**
 * The parts of the appearance a theme sets. The scale, the transparency, the shadows and the animations are left out, they are
 * personal preferences and not part of a look.
 */
export type ThemeValues = Omit<Appearance, "scale" | "transparency" | "shadows" | "animations">;

/** A named set of appearance values to switch between. */
export interface Theme {
    /** A unique id, built-in themes use fixed ids. */
    id: string;
    /** The name of a custom theme, built-in themes are named by the translation `pages.settings.appearance.themes.builtIn.<id>`. */
    name: string;
    /** `true` for the themes that come with NEX App, they can't be deleted. */
    builtIn: boolean;
    /** The values the theme sets. */
    values: ThemeValues;
}

/** The fields a theme sets, in a fixed order. */
export const THEME_FIELDS: readonly (keyof ThemeValues)[] = Object.freeze(
    ["accent", "background", "foreground", "glow", "glowStrength", "rounding", "classicMenu", "light", "nativeWindowBackdrop", "classicMenuColor"]);

function theme(id: string, values: Partial<ThemeValues>): Theme {
    const {scale: _scale, transparency: _transparency, shadows: _shadows, animations: _animations, ...defaults} = DEFAULT_APPEARANCE;
    return {id, name: id, builtIn: true, values: {...defaults, ...values}};
}

/** The themes that come with NEX App. */
export const BUILT_IN_THEMES: readonly Theme[] = Object.freeze([
    theme("neoAmethyst", {}),
    theme("neoTeal", {accent: "#007194", background: "#131316", foreground: "#FFF7ED", glowStrength: 0.3}),
    theme("neoOcean", {accent: "#117CFF", background: "#18181b", foreground: "#FFFFFF", glowStrength: 0.3}),
    theme("neoMint", {accent: "#3FAD76", background: "#18181B", foreground: "#ECFDF5", glowStrength: 0.2}),
    theme("legacy", {accent: "#8400FF", background: "#18181B", foreground: "#E4E4E7", glow: "#18181B", glowStrength: 1, classicMenu: true, rounding: 0.8}),
    theme("monochrome", {accent: "#383838", background: "#000000", foreground: "#FFFFFF", glow: "#000000", glowStrength: 1}),
    theme("amethyst", {background: "#1a1625"}),
    theme("teal", {accent: "#007194", background: "#0f292f", foreground: "#FFF7ED", glowStrength: 0.15}),
    theme("ocean", {accent: "#117CFF", background: "#001B35", foreground: "#FFFFFF", glowStrength: 0.4}),
    theme("mint", {accent: "#3FAD76", background: "#051e1f", foreground: "#ECFDF5", glowStrength: 0.2}),
    theme("anvil", {accent: "#EB622B", background: "#0B0B0D", foreground: "#FFF7ED", glow: "#000000", glowStrength: 0.6, rounding: 0}),
    theme("emerald", {accent: "#1BBB5E", background: "#101114", foreground: "#FFFFFF", glow: "#101114", glowStrength: 1, rounding: 1.25, classicMenu: true, classicMenuColor: "#27292e"}),
    theme("light", {accent: "#a94dff", background: "#c3c3d0", foreground: "#18181b", glowStrength: 0.3, light: true}),
    theme("lightClassic", {accent: "#8400ff", background: "#f5f5f5", foreground: "#18181b", glow: "#adadad", glowStrength: 1, light: true, classicMenu: true, rounding: 0.8}),
    theme("sandyDune", {accent: "#879bba", background: "#e3decc", foreground: "#101012", glowStrength: 0.40, rounding: 2, light: true}),
    theme("pinkCloud", {accent: "#ae6697", background: "#f4e3ee", foreground: "#101012", glow: "#ffabe3", glowStrength: 0.5, rounding: 0.5, light: true}),
    theme("anvilLight", {accent: "#EB622B", background: "#d6d6d6", foreground: "#000000", glow: "#454545", glowStrength: 0.6, rounding: 0, light: true}),
    theme("emeraldLight", {accent: "#1BBB5E", background: "#FFFFFF", foreground: "#000000", glow: "#b0b0b0", glowStrength: 1, rounding: 1.25, light: true, classicMenu: true}),
]);

/**
 * The ids of the themes shown above the others in the theme settings until the user picks other themes, see
 * {@link settings.recentThemes}. The other themes are folded away there.
 */
export const FEATURED_THEMES: readonly string[] = Object.freeze(["neoAmethyst", "neoTeal", "neoOcean", "neoMint","legacy","monochrome"]);

/** How many themes the theme settings show above the others. */
export const RECENT_THEME_COUNT = 6;

/**
 * The themes shown above the others, from left to right. A newly picked theme is added on the left and pushes the
 * rightmost one out, picking a shown theme doesn't move anything.
 */
interface RecentThemes {
    slots: string[];
}

/** The allowed range of {@link Appearance.scale}. */
export const SCALE_RANGE = {min: 0.75, max: 1.5} as const;

/** The allowed range of {@link Appearance.rounding}. */
export const ROUNDING_RANGE = {min: 0, max: 2} as const;

const THEME_KEY = "nexapp.neo.settings.theme.default.";
const STORAGE_KEYS: Record<keyof Appearance, string> = {
    accent: THEME_KEY + "accent",
    background: THEME_KEY + "backgroundColor",
    foreground: THEME_KEY + "foreground",
    glow: THEME_KEY + "backgroundAccent",
    glowStrength: THEME_KEY + "backgroundAccentOpacity",
    scale: "nexapp.neo.settings.view.scale",
    rounding: THEME_KEY + "roundingMultiplier",
    classicMenu: THEME_KEY + "classicMenu",
    classicMenuColor: THEME_KEY + "classicMenuColor",
    light: THEME_KEY + "light",
    transparency: "nexapp.neo.settings.view.transparency",
    shadows: "nexapp.neo.settings.view.shadows",
    nativeWindowBackdrop: THEME_KEY + "nativeWindowBackdrop",
    animations: "nexapp.neo.settings.view.animations"
};
/** The `format` field of exported theme files. */
export const THEME_FILE_FORMAT = "nexapp-themes";

const CUSTOM_THEMES_KEY = "nexapp.neo.settings.theme.custom";
const THEME_FILES_KEY = "nexapp.neo.settings.theme.files";
const SELECTED_THEME_KEY = "nexapp.neo.settings.theme.selected";
const RECENT_THEMES_KEY = "nexapp.neo.settings.theme.recent";
const NATIVE_FRAME_KEY = "nexapp.neo.settings.view.nativeFrame";
const NATIVE_FRAME_APPLIED_KEY = "nexapp.neo.settings.view.nativeFrameApplied";
const NATIVE_FRAME_TITLEBAR_KEY = "nexapp.neo.settings.view.nativeFrameTitlebar";
const HEX_COLOR = /^#[0-9a-fA-F]{6}$/;

function clamp(value: number, range: {min: number, max: number}): number {
    return Math.min(range.max, Math.max(range.min, value));
}

function readColor(key: string, fallback: string): string {
    const value = localStorage.getItem(key);
    return value && HEX_COLOR.test(value) ? value : fallback;
}

function readNumber(key: string, fallback: number, range: {min: number, max: number}): number {
    const value = parseFloat(localStorage.getItem(key) ?? "");
    return Number.isFinite(value) ? clamp(value, range) : fallback;
}

function migrateAppearance() {
    if (localStorage.getItem(STORAGE_KEYS.accent) !== null) {
        return;
    }
    if (localStorage.getItem(STORAGE_KEYS.glow)?.toLowerCase() === "#8400ff") {
        localStorage.setItem(STORAGE_KEYS.glow, "accent");
    }
    if (localStorage.getItem(STORAGE_KEYS.glowStrength) === "0.25") {
        localStorage.setItem(STORAGE_KEYS.glowStrength, String(DEFAULT_APPEARANCE.glowStrength));
    }
    localStorage.setItem(STORAGE_KEYS.accent, DEFAULT_APPEARANCE.accent);
}

function loadAppearance(): Appearance {
    const glow = localStorage.getItem(STORAGE_KEYS.glow);
    return {
        accent: readColor(STORAGE_KEYS.accent, DEFAULT_APPEARANCE.accent),
        background: readColor(STORAGE_KEYS.background, DEFAULT_APPEARANCE.background),
        foreground: readColor(STORAGE_KEYS.foreground, DEFAULT_APPEARANCE.foreground),
        glow: glow === "accent" ? glow : readColor(STORAGE_KEYS.glow, DEFAULT_APPEARANCE.glow),
        glowStrength: readNumber(STORAGE_KEYS.glowStrength, DEFAULT_APPEARANCE.glowStrength, {min: 0, max: 1}),
        scale: readNumber(STORAGE_KEYS.scale, DEFAULT_APPEARANCE.scale, SCALE_RANGE),
        rounding: readNumber(STORAGE_KEYS.rounding, DEFAULT_APPEARANCE.rounding, ROUNDING_RANGE),
        classicMenu: localStorage.getItem(STORAGE_KEYS.classicMenu) === "true",
        classicMenuColor: readColor(STORAGE_KEYS.classicMenuColor, DEFAULT_APPEARANCE.classicMenuColor),
        light: localStorage.getItem(STORAGE_KEYS.light) === "true",
        transparency: localStorage.getItem(STORAGE_KEYS.transparency) !== "false",
        shadows: localStorage.getItem(STORAGE_KEYS.shadows) !== "false",
        nativeWindowBackdrop: localStorage.getItem(STORAGE_KEYS.nativeWindowBackdrop) === "true",
        animations: ANIMATION_LEVELS.find(level => level === localStorage.getItem(STORAGE_KEYS.animations)) ?? DEFAULT_APPEARANCE.animations
    };
}

function loadRecentThemes(): RecentThemes {
    const ids = (value: unknown) => Array.isArray(value)
        ? value.filter((id): id is string => typeof id === "string").slice(0, RECENT_THEME_COUNT)
        : null;
    try {
        const stored = JSON.parse(localStorage.getItem(RECENT_THEMES_KEY) ?? "null");
        const slots = ids(stored?.slots);
        if (slots) {
            return {slots};
        }
    } catch {
        // invalid stored value, the featured themes are used instead
    }
    return {slots: [...FEATURED_THEMES]};
}

function loadCustomThemes(): Theme[] {
    try {
        return parseThemes(JSON.parse(localStorage.getItem(CUSTOM_THEMES_KEY) ?? "[]"));
    } catch {
        return [];
    }
}

function parseThemes(stored: unknown): Theme[] {
    if (!Array.isArray(stored)) return [];
    return stored.filter(entry => entry && typeof entry.id === "string" && typeof entry.name === "string" && entry.values && typeof entry.values === "object")
        .map(entry => ({id: entry.id, name: entry.name, builtIn: false, values: themeValues(entry.values)}));
}

function themeValues(values: Partial<ThemeValues>): ThemeValues {
    const color = (value: unknown, fallback: string) => typeof value === "string" && HEX_COLOR.test(value) ? value : fallback;
    const number = (value: unknown, fallback: number, range: {min: number, max: number}) =>
        typeof value === "number" && Number.isFinite(value) ? clamp(value, range) : fallback;
    return {
        accent: color(values.accent, DEFAULT_APPEARANCE.accent),
        background: color(values.background, DEFAULT_APPEARANCE.background),
        foreground: color(values.foreground, DEFAULT_APPEARANCE.foreground),
        glow: values.glow === "accent" ? "accent" : color(values.glow, DEFAULT_APPEARANCE.glow),
        glowStrength: number(values.glowStrength, DEFAULT_APPEARANCE.glowStrength, {min: 0, max: 1}),
        rounding: number(values.rounding, DEFAULT_APPEARANCE.rounding, ROUNDING_RANGE),
        classicMenu: values.classicMenu === true,
        classicMenuColor: color(values.classicMenuColor, DEFAULT_APPEARANCE.classicMenuColor),
        nativeWindowBackdrop: values.nativeWindowBackdrop === true,
        light: values.light === true
    };
}

/** The classes the body gets for the operating system, see {@link detectPlatform}. */
const PLATFORM_CLASSES: readonly string[] = Object.freeze(["windows", "macos", "linux"]);

/**
 * @returns `windows`, `macos` or `linux` from the user agent of the window, `null` if it is none of them
 */
function detectPlatform(): string | null {
    const agent = navigator.userAgent.toLowerCase();
    if (agent.includes("windows")) return "windows";
    if (agent.includes("mac") || agent.includes("darwin")) return "macos";
    if (agent.includes("linux") || agent.includes("x11")) return "linux";
    return null;
}

function sameValue(a: unknown, b: unknown): boolean {
    if (typeof a === "string" && typeof b === "string") return a.toLowerCase() === b.toLowerCase();
    if (typeof a === "number" && typeof b === "number") return Math.abs(a - b) < 0.005;
    return a === b;
}

/**
 * The view settings of the frontend (appearance, menu, frame, development mode), stored in the local storage. Use the
 * shared instance {@link ZyneonSettings}.
 */
export class settings {

    /**
     * The appearance, reactive. Changing a field applies it at once and stores it, other windows of the app follow
     * through the storage event.
     */
    public readonly appearance: Appearance;

    /**
     * The themes the user saved, reactive. In the app they are stored as files (see {@link loadThemeFiles}) and shared
     * by all windows, the local storage only keeps a copy for a fast start and for the web version.
     */
    public readonly customThemes: Theme[];

    private readonly selectedTheme = ref(localStorage.getItem(SELECTED_THEME_KEY));
    private appliedTitlebar: string | null = null;
    private readonly nativeFrameTitlebar = ref(localStorage.getItem(NATIVE_FRAME_TITLEBAR_KEY) !== "false");
    private readonly recent: RecentThemes = reactive(loadRecentThemes());

    private menuExpanded = false;
    private dev = false;
    private borderless = false;
    private secondaryFrame = false;
    private readonly nativeWindow = typeof window.pageLoadEvent === "function";

    constructor() {
        migrateAppearance();
        this.appearance = reactive(loadAppearance());
        this.customThemes = reactive(loadCustomThemes());
        window.nexThemesChanged = () => void this.loadThemeFiles();

        const params = new URLSearchParams(window.location.search);
        if (params.has("borderless")) {
            this.borderless = params.get("borderless") === "true";
            localStorage.setItem("nexapp.neo.settings.view.borderless", String(this.borderless));
        } else {
            this.borderless = localStorage.getItem("nexapp.neo.settings.view.borderless") === "true";
        }

        this.applyAppearance();
        if (!document.body) {
            document.addEventListener("DOMContentLoaded", () => this.applyAppearance(), {once: true});
        }
        watch(this.appearance, () => {
            this.saveAppearance();
            this.applyAppearance();
        }, {deep: true});
        window.addEventListener("storage", event => {
            if (event.key === null || Object.values(STORAGE_KEYS).includes(event.key)) {
                Object.assign(this.appearance, loadAppearance());
            }
            if (event.key === null || event.key === CUSTOM_THEMES_KEY) {
                this.customThemes.splice(0, this.customThemes.length, ...loadCustomThemes());
            }
            if (event.key === null || event.key === RECENT_THEMES_KEY) {
                Object.assign(this.recent, loadRecentThemes());
            }
            if (event.key === null || event.key === SELECTED_THEME_KEY) {
                this.selectedTheme.value = localStorage.getItem(SELECTED_THEME_KEY);
            }
        });
    }

    public get isSecondaryFrame(): boolean {
        return this.secondaryFrame;
    }

    public get isMenuExpanded(): boolean {
        return this.menuExpanded;
    }

    public get isDev(): boolean {
        return this.dev;
    }

    /** `true` if the window draws its own title bar instead of the frame of the operating system. */
    public get isBorderless(): boolean {
        return this.borderless;
    }

    /** `true` if the own title bar is shown below the native window frame, see {@link setNativeFrameTitlebar}. */
    public get isNativeFrameTitlebar(): boolean {
        return this.nativeFrameTitlebar.value;
    }

    /** `true` if the own title bar is shown, with the own window frame or by choice with the native one. */
    public get showTitlebar(): boolean {
        return this.borderless || this.nativeFrameTitlebar.value;
    }

    /** `true` if the window frame can be switched, only in windows of the app. */
    public get canChangeFrame(): boolean {
        return this.nativeWindow && typeof window.toggleNativeWindow === "function";
    }

    /** Puts every appearance setting back to {@link DEFAULT_APPEARANCE}. */
    public resetAppearance(...keys: (keyof Appearance)[]) {
        const fields = keys.length > 0 ? keys : Object.keys(DEFAULT_APPEARANCE) as (keyof Appearance)[];
        for (const key of fields) {
            (this.appearance as any)[key] = DEFAULT_APPEARANCE[key];
        }
    }

    /** The built-in themes followed by the custom themes. */
    public get themes(): Theme[] {
        return [...BUILT_IN_THEMES, ...this.customThemes];
    }

    /**
     * @returns the theme whose values match the current appearance, `null` if none matches. If several themes have the
     * same values, the one picked or saved last wins.
     */
    public get activeTheme(): Theme | null {
        const matches = (theme: Theme) => THEME_FIELDS.every(field => sameValue(theme.values[field], this.appearance[field]));
        const themes = this.themes;
        const selected = themes.find(theme => theme.id === this.selectedTheme.value);
        return selected && matches(selected) ? selected : themes.find(matches) ?? null;
    }

    /**
     * The themes shown above the others, left to right: the {@link FEATURED_THEMES} at first, then always the last
     * used themes. A theme that is picked and not shown yet is added on the left, the rightmost theme drops out.
     * Places of deleted themes are filled with featured and then other themes.
     */
    public get recentThemes(): Theme[] {
        const themes = this.themes;
        const shown: Theme[] = [];
        const add = (id: string) => {
            const theme = themes.find(entry => entry.id === id);
            if (theme && !shown.includes(theme) && shown.length < RECENT_THEME_COUNT) {
                shown.push(theme);
            }
        };
        this.recent.slots.forEach(add);
        FEATURED_THEMES.forEach(add);
        themes.forEach(theme => add(theme.id));
        return shown;
    }

    /**
     * @returns the custom theme the user picked or saved last, `null` if that was a built-in theme or got deleted.
     * Unlike {@link activeTheme} it stays selected while the appearance is changed, so it can be overwritten.
     */
    public get selectedCustomTheme(): Theme | null {
        return this.customThemes.find(theme => theme.id === this.selectedTheme.value) ?? null;
    }

    /** @returns `true` if a custom theme is selected and the appearance differs from it, see {@link overwriteTheme}. */
    public get selectedThemeChanged(): boolean {
        const selected = this.selectedCustomTheme;
        return selected !== null && !THEME_FIELDS.every(field => sameValue(selected.values[field], this.appearance[field]));
    }

    /**
     * Replaces the values of a custom theme with the current appearance and writes its file again.
     *
     * @param id the id of a custom theme, built-in themes can't be overwritten
     * @returns the overwritten theme, `null` if there is no custom theme with this id
     */
    public overwriteTheme(id: string): Theme | null {
        const target = this.customThemes.find(theme => theme.id === id);
        if (!target) return null;
        const values = {} as Record<string, unknown>;
        for (const field of THEME_FIELDS) {
            values[field] = this.appearance[field];
        }
        target.values = values as unknown as ThemeValues;
        this.saveCustomThemes();
        void this.writeThemeFile(target);
        this.selectTheme(target.id);
        return target;
    }

    /** Switches the optimisations for light backgrounds on or off. The colors stay as they are. */
    public setLight(light: boolean) {
        this.appearance.light = light;
    }

    /** Applies the values of a theme to the appearance, the scale stays as it is. */
    public applyTheme(theme: Theme) {
        Object.assign(this.appearance, theme.values);
        this.selectTheme(theme.id);
    }

    /**
     * Saves the current appearance as a new custom theme.
     *
     * @param name the name of the theme, trimmed
     * @returns the new theme
     */
    public saveTheme(name: string): Theme {
        const values = {} as Record<string, unknown>;
        for (const field of THEME_FIELDS) {
            values[field] = this.appearance[field];
        }
        const created: Theme = {
            id: `custom-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 6)}`,
            name: name.trim(),
            builtIn: false,
            values: values as unknown as ThemeValues
        };
        this.customThemes.push(created);
        this.saveCustomThemes();
        void this.writeThemeFile(created);
        this.selectTheme(created.id);
        return created;
    }

    /**
     * Writes themes as JSON for a theme file: `{"format": "nexapp-themes", "version": 1, "themes": [{name, values}]}`.
     *
     * @param themes the themes to write
     * @param name the name each theme gets in the file, built-in themes are named by translations in the UI
     */
    public exportThemes(themes: Theme[], name: (theme: Theme) => string = theme => theme.name): string {
        return JSON.stringify({
            format: THEME_FILE_FORMAT,
            version: 1,
            themes: themes.map(theme => ({name: name(theme), values: theme.values}))
        }, null, 2);
    }

    /**
     * Adds the themes of a theme file as custom themes. Missing or invalid values get the default values, so files of
     * older or newer versions still load. A single theme object (`{name, values}`) is accepted as well.
     *
     * @param json the content of the file
     * @returns the added themes
     * @throws Error if the text is no theme file
     */
    public importThemes(json: string): Theme[] {
        let data: any;
        try {
            data = JSON.parse(json);
        } catch {
            throw new Error("The file is no valid JSON");
        }
        const entries: any[] = Array.isArray(data?.themes) ? data.themes : data?.values ? [data] : [];
        const valid = entries.filter(entry => entry && typeof entry === "object" && entry.values && typeof entry.values === "object");
        if (valid.length === 0) {
            throw new Error("The file contains no themes");
        }
        const added = valid.map((entry, index) => ({
            id: `custom-${Date.now().toString(36)}-${index}-${Math.random().toString(36).slice(2, 6)}`,
            name: typeof entry.name === "string" && entry.name.trim() ? entry.name.trim().slice(0, 40) : "Theme",
            builtIn: false,
            values: themeValues(entry.values)
        }));
        this.customThemes.push(...added);
        this.saveCustomThemes();
        added.forEach(theme => void this.writeThemeFile(theme));
        return added;
    }

    /** Deletes a custom theme, built-in themes stay. */
    public deleteTheme(id: string) {
        const index = this.customThemes.findIndex(theme => theme.id === id);
        if (index >= 0) {
            this.customThemes.splice(index, 1);
            this.saveCustomThemes();
            if (typeof window.themeDelete === "function") {
                window.themeDelete(id).catch(error => console.warn("Failed to delete the theme file", error));
            }
        }
    }

    /**
     * Loads the custom themes from the theme files of the app (`<data>/themes`), if this window runs in the app.
     * The first time, themes that only exist in the local storage of this window are written as files,
     * so they move over from older versions. Runs at the start and whenever the files changed.
     */
    public async loadThemeFiles(): Promise<void> {
        if (typeof window.themeList !== "function") return;
        try {
            const result = await window.themeList() as {status?: string, themes?: unknown} | null;
            if (result?.status !== "ok") return;
            const stored = parseThemes(result.themes);
            if (localStorage.getItem(THEME_FILES_KEY) !== "true") {
                localStorage.setItem(THEME_FILES_KEY, "true");
                const missing = this.customThemes.filter(theme => !stored.some(file => file.id === theme.id));
                await Promise.all(missing.map(theme => this.writeThemeFile(theme)));
                stored.push(...missing);
            }
            this.customThemes.splice(0, this.customThemes.length, ...stored);
            this.saveCustomThemes();
        } catch (error) {
            console.warn("Failed to load the theme files", error);
        }
    }

    /**
     * Switches between the frame of the operating system and the own title bar. The backend stores the choice in
     * `data/settings.json`, and the windows of the app open again with the new frame.
     *
     * @param nativeFrame `true` for the frame of the operating system
     */
    public setNativeFrame(nativeFrame: boolean) {
        if (nativeFrame === this.borderless) {
            WindowControls.toggleNative();
        }
    }

    /**
     * Shows or hides the own title bar below the native window frame. Its window controls stay hidden. It has no
     * effect while the own window frame is used.
     *
     * @param visible `true` to show the own title bar
     */
    public setNativeFrameTitlebar(visible: boolean) {
        this.nativeFrameTitlebar.value = visible;
        localStorage.setItem(NATIVE_FRAME_TITLEBAR_KEY, String(visible));
    }

    /**
     * Moves a frame choice that older versions kept in the local storage to the backend once, which stores it from now
     * on. Switches the frame if the old choice differs from the current one.
     */
    public migrateNativeFrame() {
        const stored = localStorage.getItem(NATIVE_FRAME_KEY);
        if (stored === null) return;
        localStorage.removeItem(NATIVE_FRAME_KEY);
        localStorage.removeItem(NATIVE_FRAME_APPLIED_KEY);
        if (this.canChangeFrame && (stored === "true") === this.borderless) {
            WindowControls.toggleNative();
        }
    }

    public setSecondaryFrame(value: boolean) {
        this.secondaryFrame = value;
    }

    public setDev(value: boolean) {
        this.dev = value;
    }

    public setMenuExpanded(value: boolean) {
        localStorage.setItem("nexapp.neo.settings.view.menu", value.toString());
        this.menuExpanded = value;
        const menu = document.getElementById("navigation");
        if (menu) {
            if (value) {
                menu.classList.add("active");
                if (window.hideNotifications) {
                    window.hideNotifications();
                }
            } else {
                menu.classList.remove("active");
            }
        }
    }

    public toggleMenuExpanded() {
        this.setMenuExpanded(!this.isMenuExpanded);
    }

    /** Reloads the other windows of the app, for example after the language changed. */
    public reloadMain(force?: boolean) {
        if (force) {
            WindowControls.reloadMain();
        } else {
            WindowControls.reloadAll();
        }
    }

    private selectTheme(id: string) {
        this.selectedTheme.value = id;
        localStorage.setItem(SELECTED_THEME_KEY, id);
        this.rememberTheme(id);
    }

    /** Adds a theme on the left of the last used themes unless it is shown already, see {@link recentThemes}. */
    private rememberTheme(id: string) {
        const slots: string[] = this.recentThemes.map(theme => theme.id);
        if (slots.includes(id)) {
            return;
        }
        this.recent.slots = [id, ...slots].slice(0, RECENT_THEME_COUNT);
        localStorage.setItem(RECENT_THEMES_KEY, JSON.stringify({slots: this.recent.slots}));
    }

    private async writeThemeFile(theme: Theme) {
        if (typeof window.themeWrite !== "function") return;
        try {
            await window.themeWrite(theme.id, theme.name, {...theme.values});
        } catch (error) {
            console.warn("Failed to write the theme file", error);
        }
    }

    private saveCustomThemes() {
        localStorage.setItem(CUSTOM_THEMES_KEY, JSON.stringify(this.customThemes.map(theme => ({
            id: theme.id,
            name: theme.name,
            values: theme.values
        }))));
    }

    private saveAppearance() {
        for (const key of Object.keys(STORAGE_KEYS) as (keyof Appearance)[]) {
            const value = String(this.appearance[key]);
            if (localStorage.getItem(STORAGE_KEYS[key]) !== value) {
                localStorage.setItem(STORAGE_KEYS[key], value);
            }
        }
    }

    private applyAppearance() {
        const appearance = this.appearance;
        const root = document.documentElement.style;
        const glow = appearance.glow === "accent" ? "var(--zyn-accent)" : appearance.glow;
        const strength = Math.round(clamp(appearance.glowStrength, {min: 0, max: 1}) * 100);
        let nativeBackdrop = (navigator as any).userAgent.includes("Zyneon/NEXApp") || (navigator as any).userAgent.includes("WINDOWS");
        if(nativeBackdrop) {
            nativeBackdrop = appearance.nativeWindowBackdrop;
        }
        root.setProperty("--zyn-accent", appearance.accent);
        root.setProperty("--zyn-background-color", appearance.background);
        root.setProperty("--zyn-foreground-alt", appearance.foreground);
        root.setProperty("--zyn-background-glow", glow);
        root.setProperty("--zyn-background-glow-strength", `${strength}%`);
        root.setProperty("--zyn-background-body",
            `radial-gradient(circle at bottom right, color-mix(in srgb, ${glow} ${strength}%, transparent) 0%, var(--zyn-background-color) 90%)`);
        root.setProperty("--zyn-br", `${clamp(appearance.rounding, ROUNDING_RANGE)}rem`);
        root.fontSize = `${clamp(appearance.scale, SCALE_RANGE) * 100}%`;
        if (appearance.classicMenu && appearance.classicMenuColor !== "auto") {
            root.setProperty("--zyn-background-alt", appearance.classicMenuColor);
        } else {
            root.removeProperty("--zyn-background-alt");
        }
        document.body?.classList.toggle("classic-menu", appearance.classicMenu);
        const platform = detectPlatform();
        PLATFORM_CLASSES.forEach(name => document.body?.classList.toggle(name, name === platform));
        document.documentElement.classList.toggle("zyn-light", appearance.light);
        document.documentElement.classList.toggle("zyn-no-transparency", !appearance.transparency);
        document.documentElement.classList.toggle("zyn-no-shadows", !appearance.shadows);
        document.documentElement.classList.toggle("zyn-window-backdrop", nativeBackdrop)
        document.documentElement.classList.toggle("zyn-animations-none", appearance.animations === "none");
        document.documentElement.classList.toggle("zyn-animations-reduced", appearance.animations === "reduced");
        this.applyNativeTitlebar();
    }

    /**
     * Colors the title bar of the native window frame like the classic menu: the classic menu color as caption and the
     * foreground color as text. Without the classic menu the title bar gets its system colors back. The window ignores
     * this where the system can't color the title bar or where the own window frame is used.
     */
    private applyNativeTitlebar() {
        if (typeof window.setNativeTitlebar !== "function") {
            return;
        }
        const appearance = this.appearance;
        let caption = "";
        let text = "";
        if (appearance.classicMenu) {
            const automatic = appearance.light ? "#ffffff" : "#000000";
            caption = appearance.classicMenuColor === "auto" ? automatic : appearance.classicMenuColor;
            text = appearance.foreground;
        }
        const applied = caption + text;
        if (applied !== this.appliedTitlebar) {
            this.appliedTitlebar = applied;
            window.setNativeTitlebar(caption, text);
        }
    }
}

/** The view settings of the frontend. */
export const ZyneonSettings = new settings();

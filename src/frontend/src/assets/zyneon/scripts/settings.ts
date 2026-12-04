import {reactive, watch} from "vue";
import {WindowControls} from "./windowControls.ts";

/** The look of the frontend, stored in the local storage and shared by all windows. */
export interface Appearance {
    /** The accent color as hex color. */
    accent: string;
    /** The background color of all windows as hex color. */
    background: string;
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
}

/** The appearance of a fresh installation. */
export const DEFAULT_APPEARANCE: Readonly<Appearance> = Object.freeze({
    accent: "#8400FF",
    background: "#131316",
    glow: "accent",
    glowStrength: 0.15,
    scale: 1,
    rounding: 1,
    classicMenu: false
});

/** The allowed range of {@link Appearance.scale}. */
export const SCALE_RANGE = {min: 0.75, max: 1.5} as const;

/** The allowed range of {@link Appearance.rounding}. */
export const ROUNDING_RANGE = {min: 0, max: 2} as const;

const THEME_KEY = "nexapp.neo.settings.theme.default.";
const STORAGE_KEYS: Record<keyof Appearance, string> = {
    accent: THEME_KEY + "accent",
    background: THEME_KEY + "backgroundColor",
    glow: THEME_KEY + "backgroundAccent",
    glowStrength: THEME_KEY + "backgroundAccentOpacity",
    scale: "nexapp.neo.settings.view.scale",
    rounding: THEME_KEY + "roundingMultiplier",
    classicMenu: THEME_KEY + "classicMenu"
};
const NATIVE_FRAME_KEY = "nexapp.neo.settings.view.nativeFrame";
const NATIVE_FRAME_APPLIED_KEY = "nexapp.neo.settings.view.nativeFrameApplied";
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
        glow: glow === "accent" ? glow : readColor(STORAGE_KEYS.glow, DEFAULT_APPEARANCE.glow),
        glowStrength: readNumber(STORAGE_KEYS.glowStrength, DEFAULT_APPEARANCE.glowStrength, {min: 0, max: 1}),
        scale: readNumber(STORAGE_KEYS.scale, DEFAULT_APPEARANCE.scale, SCALE_RANGE),
        rounding: readNumber(STORAGE_KEYS.rounding, DEFAULT_APPEARANCE.rounding, ROUNDING_RANGE),
        classicMenu: localStorage.getItem(STORAGE_KEYS.classicMenu) === "true"
    };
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

    private menuExpanded = false;
    private dev = false;
    private borderless = false;
    private secondaryFrame = false;
    private readonly nativeWindow = typeof window.pageLoadEvent === "function";

    constructor() {
        migrateAppearance();
        this.appearance = reactive(loadAppearance());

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

    /** `true` if the window frame can be switched, only in windows of the app and not in browser tabs. */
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

    /**
     * Switches between the frame of the operating system and the own title bar. The choice is stored, and the windows
     * of the app open again with the new frame.
     *
     * @param nativeFrame `true` for the frame of the operating system
     */
    public setNativeFrame(nativeFrame: boolean) {
        localStorage.setItem(NATIVE_FRAME_KEY, String(nativeFrame));
        if (nativeFrame === this.borderless) {
            WindowControls.toggleNative();
        }
    }

    /**
     * Opens the windows again with the stored frame choice if it differs from the current frame, for example after a
     * start of the app. Does nothing if this happened in the last 30 seconds, so a frame that can't be changed doesn't
     * reopen the windows over and over.
     */
    public restoreNativeFrame() {
        const stored = localStorage.getItem(NATIVE_FRAME_KEY);
        if (stored === null || !this.canChangeFrame || (stored === "true") !== this.borderless) {
            return;
        }
        const lastApplied = parseInt(localStorage.getItem(NATIVE_FRAME_APPLIED_KEY) ?? "0");
        if (Date.now() - lastApplied < 30_000) {
            return;
        }
        localStorage.setItem(NATIVE_FRAME_APPLIED_KEY, String(Date.now()));
        WindowControls.toggleNative();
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
                if (window.hideFriends) {
                    window.hideFriends();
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
        root.setProperty("--zyn-accent", appearance.accent);
        root.setProperty("--zyn-background-color", appearance.background);
        root.setProperty("--zyn-background-body",
            `radial-gradient(circle at bottom right, color-mix(in srgb, ${glow} ${strength}%, transparent) 0%, var(--zyn-background-color) 90%)`);
        root.setProperty("--zyn-br", `${clamp(appearance.rounding, ROUNDING_RANGE)}rem`);
        root.fontSize = `${clamp(appearance.scale, SCALE_RANGE) * 100}%`;
        document.body?.classList.toggle("classic-menu", appearance.classicMenu);
    }
}

/** The view settings of the frontend. */
export const ZyneonSettings = new settings();

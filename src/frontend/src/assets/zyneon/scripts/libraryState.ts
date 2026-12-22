import {ref, watch, type Ref} from "vue";

/** The parts of the instance view: contents (with its tabs), logs and settings. */
export const INSTANCE_SECTIONS = ["contents", "logs", "settings"] as const;

/** A part of the instance view. */
export type InstanceSection = typeof INSTANCE_SECTIONS[number];

/** The tabs of the contents part, in the order they are shown. */
export const CONTENTS_TABS = ["about", "mods", "worlds", "servers", "resourcepacks", "shaders", "gallery"] as const;

/** A tab of the contents part. */
export type ContentsTab = typeof CONTENTS_TABS[number];

/** The key that remembers the part of the instance view. */
const SECTION_KEY = "nexapp.neo.library.section";

/** The key that remembers the tab of the contents. */
const TAB_KEY = "nexapp.neo.library.contentsTab";

/**
 * @param key   a local storage key
 * @param valid the allowed values
 * @param value the value if nothing valid is stored
 * @returns a reference that starts with the stored value and stores every change
 */
function remembered<T extends string>(key: string, valid: readonly T[], value: T): Ref<T> {
    let stored: string | null = null;
    try {
        stored = localStorage.getItem(key);
    } catch {
        stored = null;
    }
    const state = ref((valid as readonly string[]).includes(stored ?? "") ? stored as T : value) as Ref<T>;
    watch(state, now => {
        try {
            localStorage.setItem(key, now);
        } catch {
            return;
        }
    });
    return state;
}

/** The part of the instance view that is shown; kept across instances and restarts. */
export const instanceSection = remembered<InstanceSection>(SECTION_KEY, INSTANCE_SECTIONS, "contents");

/** The tab of the contents that is shown; kept across instances and restarts. */
export const contentsTab = remembered<ContentsTab>(TAB_KEY, CONTENTS_TABS, "about");

/**
 * @param value a text from a link
 * @returns the part it names, `null` if it names none
 */
export const parseSection = (value: string | undefined): InstanceSection | null =>
    (INSTANCE_SECTIONS as readonly string[]).includes(value ?? "") ? value as InstanceSection : null;

/**
 * @param value a text from a link
 * @returns the tab it names, `null` if it names none
 */
export const parseContentsTab = (value: string | undefined): ContentsTab | null =>
    (CONTENTS_TABS as readonly string[]).includes(value ?? "") ? value as ContentsTab : null;

/** What the logs part should show when it opens next: a game session or a file of the game directory. */
export interface LogFocus {
    /** The instance. */
    instance: string;
    /** The log session of a game, see `gameLogs.ts`. */
    session?: string;
    /** A file as `gameLogs.files` lists it, for example `crash-reports/crash-….txt`. */
    path?: string;
}

/** Set to show a log; the logs part takes it and sets it back to `null`. */
export const logFocus = ref<LogFocus | null>(null);

/**
 * Shows the logs of an instance, optionally a session or file.
 *
 * @param focus what to show
 */
export const showLog = (focus: LogFocus): void => {
    logFocus.value = focus;
    instanceSection.value = "logs";
};

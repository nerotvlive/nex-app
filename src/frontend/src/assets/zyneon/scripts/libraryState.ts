import {ref, watch} from "vue";

/** The parts of the instance view: contents (with its tabs), logs and settings. */
export const INSTANCE_SECTIONS = ["contents", "logs", "settings"] as const;

/** A part of the instance view. */
export type InstanceSection = typeof INSTANCE_SECTIONS[number];

/** The tabs of the contents part, in the order they are shown. */
export const CONTENTS_TABS = ["about", "mods", "worlds", "servers", "resourcepacks", "shaders", "gallery"] as const;

/** A tab of the contents part. */
export type ContentsTab = typeof CONTENTS_TABS[number];

/** The key that remembers the tab of the contents per instance. */
const TABS_KEY = "nexapp.neo.library.contentsTabs";

/** Keys of older versions that remembered one part and one tab for all instances. */
const OLD_KEYS: readonly string[] = ["nexapp.neo.library.section", "nexapp.neo.library.contentsTab"];

/** Removes the keys of older versions. */
const forgetOldKeys = (): void => {
    try {
        OLD_KEYS.forEach((key: string) => localStorage.removeItem(key));
    } catch {
        return;
    }
};

forgetOldKeys();

/**
 * The part of the instance view that is shown. It isn't stored: after a reload and when another instance is chosen
 * the contents are shown, see {@link resetSection}.
 */
export const instanceSection = ref<InstanceSection>("contents");

/** The tabs of the settings of an instance, in the order they are shown. */
export const SETTINGS_TABS = ["instance", "design", "game"] as const;

/** A tab of the settings of an instance. */
export type SettingsTab = typeof SETTINGS_TABS[number];

/**
 * The tab of the settings of the instance that is shown. Like {@link instanceSection} it goes back to the first one
 * when another instance is chosen, unless the part was kept for it.
 */
export const settingsTab = ref<SettingsTab>("instance");

/** The instance whose next choice keeps the part, see {@link keepSectionFor}. */
let keptFor: string | null = null;

/**
 * Keeps the part when the given instance is chosen next, for example when a link names the part or the instance was
 * renamed.
 *
 * @param instance the instance that is chosen next
 */
export const keepSectionFor = (instance: string): void => {
    keptFor = instance;
};

/**
 * Shows the contents (and the first tab of the settings) again after another instance was chosen, unless the part was
 * kept for it.
 *
 * @param instance the instance that was chosen
 */
export const resetSection = (instance: string): void => {
    const kept: boolean = keptFor === instance;
    keptFor = null;
    if (!kept) {
        instanceSection.value = "contents";
        settingsTab.value = "instance";
    }
};

/**
 * @returns the stored tabs per instance, without invalid entries
 */
const readTabs = (): Record<string, ContentsTab> => {
    try {
        const stored: unknown = JSON.parse(localStorage.getItem(TABS_KEY) ?? "{}");
        if (!stored || typeof stored !== "object") {
            return {};
        }
        return Object.fromEntries(Object.entries(stored as Record<string, unknown>)
            .filter(([, tab]) => (CONTENTS_TABS as readonly unknown[]).includes(tab))) as Record<string, ContentsTab>;
    } catch {
        return {};
    }
};

/** The tab of the contents per instance; instances that aren't named show `about`. */
const contentsTabs = ref<Record<string, ContentsTab>>(readTabs());

watch(contentsTabs, (tabs: Record<string, ContentsTab>) => {
    try {
        localStorage.setItem(TABS_KEY, JSON.stringify(tabs));
    } catch {
        return;
    }
});

/**
 * @param instance an instance
 * @returns the tab of its contents, `about` if none was chosen yet
 */
export const contentsTabOf = (instance: string): ContentsTab => contentsTabs.value[instance] ?? "about";

/**
 * Remembers the tab of the contents of an instance.
 *
 * @param instance the instance
 * @param tab      the tab
 */
export const setContentsTab = (instance: string, tab: ContentsTab): void => {
    if (!instance || contentsTabOf(instance) === tab) {
        return;
    }
    const next: Record<string, ContentsTab> = {...contentsTabs.value};
    if (tab === "about") {
        delete next[instance];
    } else {
        next[instance] = tab;
    }
    contentsTabs.value = next;
};

/**
 * Moves the remembered tab to the new id of a renamed instance.
 *
 * @param from the old id
 * @param to   the new id
 */
export const moveContentsTab = (from: string, to: string): void => {
    const tab: ContentsTab = contentsTabOf(from);
    const next: Record<string, ContentsTab> = {...contentsTabs.value};
    delete next[from];
    if (tab !== "about") {
        next[to] = tab;
    }
    contentsTabs.value = next;
};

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

/**
 * @param value a text from a link
 * @returns the tab of the settings it names, `null` if it names none
 */
export const parseSettingsTab = (value: string | undefined): SettingsTab | null =>
    (SETTINGS_TABS as readonly string[]).includes(value ?? "") ? value as SettingsTab : null;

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

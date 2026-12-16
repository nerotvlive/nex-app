import {inject, type InjectionKey, onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, ref, watchEffect} from "vue";

/** Where the tabs experiment is switched on or off. */
const ENABLED_KEY = "nexapp.neo.settings.experiments.tabs";
/** Where the open tabs are kept between starts of the app. */
const TABS_KEY = "nexapp.neo.tabs.open";

/** A tab of the main window: a page of the app that the user can switch back to. */
export interface AppTab {
    /** Tells the tabs apart, unique while the app runs. */
    id: number;
    /** The page of the tab, with its query. */
    path: string;
}

/** What is kept of the tabs between starts of the app. */
interface StoredTabs {
    tabs: AppTab[];
    active: number;
}

/** Whether the tabs experiment is on. Tabs are only shown while the own title bar is shown. */
export const tabsEnabled = ref(localStorage.getItem(ENABLED_KEY) === "true");
/** The open tabs, in their order in the title bar. */
export const appTabs = ref<AppTab[]>([]);
/** The id of the tab that is shown. */
export const activeTabId = ref(0);
/** The id the next tab gets. */
let nextId = 1;

/**
 * Restores the tabs of the last start of the app.
 */
function restore() {
    try {
        const raw = localStorage.getItem(TABS_KEY);
        if (!raw) return;
        const stored = JSON.parse(raw) as StoredTabs;
        const valid = (stored.tabs ?? []).filter(tab => typeof tab.path === "string" && tab.path.startsWith("/"));
        const active = valid.findIndex(tab => tab.id === stored.active);
        const tabs = valid.map((tab, index) => ({id: index + 1, path: tab.path}));
        appTabs.value = tabs;
        nextId = tabs.length + 1;
        activeTabId.value = tabs[Math.max(0, active)]?.id ?? 0;
    } catch {
        appTabs.value = [];
    }
}

/**
 * Keeps the tabs for the next start of the app.
 */
function store() {
    const stored: StoredTabs = {tabs: appTabs.value, active: activeTabId.value};
    localStorage.setItem(TABS_KEY, JSON.stringify(stored));
}

restore();

/**
 * Switches the tabs experiment on or off. Switching it off forgets the open tabs.
 */
export function setTabsEnabled(enabled: boolean) {
    tabsEnabled.value = enabled;
    localStorage.setItem(ENABLED_KEY, String(enabled));
    if (!enabled) {
        appTabs.value = [];
        activeTabId.value = 0;
        localStorage.removeItem(TABS_KEY);
    }
}

/**
 * @returns the tab that is shown, `null` if there are no tabs yet
 */
export function activeTab(): AppTab | null {
    return appTabs.value.find(tab => tab.id === activeTabId.value) ?? null;
}

/**
 * Opens a new tab after the shown one and shows it. There is no limit, the title bar scrolls.
 *
 * @param path the page of the new tab
 * @returns the new tab
 */
export function openTab(path: string): AppTab {
    const tab: AppTab = {id: nextId++, path};
    const index = appTabs.value.findIndex(entry => entry.id === activeTabId.value);
    appTabs.value.splice(index < 0 ? appTabs.value.length : index + 1, 0, tab);
    activeTabId.value = tab.id;
    store();
    return tab;
}

/**
 * Closes a tab. The last tab can't be closed.
 *
 * @returns the tab that is shown now if the shown tab was closed, else `null`
 */
export function closeTab(id: number): AppTab | null {
    const tabs = appTabs.value;
    const index = tabs.findIndex(tab => tab.id === id);
    if (index < 0 || tabs.length <= 1) return null;
    tabs.splice(index, 1);
    let shown: AppTab | null = null;
    if (id === activeTabId.value) {
        shown = tabs[Math.min(index, tabs.length - 1)]!;
        activeTabId.value = shown.id;
    }
    store();
    return shown;
}

/**
 * Closes all tabs but one and shows it.
 */
export function closeOtherTabs(id: number) {
    const tab = appTabs.value.find(entry => entry.id === id);
    if (!tab) return;
    appTabs.value = [tab];
    activeTabId.value = tab.id;
    store();
}

/**
 * Shows a tab.
 *
 * @returns the tab, `null` if there is none with the id
 */
export function activateTab(id: number): AppTab | null {
    const tab = appTabs.value.find(entry => entry.id === id) ?? null;
    if (!tab) return null;
    activeTabId.value = tab.id;
    store();
    return tab;
}

/**
 * Moves a tab to another place in the title bar.
 *
 * @param to the index the tab gets
 */
export function moveTab(id: number, to: number) {
    const tabs = appTabs.value;
    const from = tabs.findIndex(tab => tab.id === id);
    if (from < 0) return;
    const [tab] = tabs.splice(from, 1);
    tabs.splice(Math.max(0, Math.min(to, tabs.length)), 0, tab!);
    store();
}

/**
 * Remembers the page the shown tab is on, called whenever the page changes. Creates the first tab if there is none.
 */
export function followPage(path: string) {
    const tab = activeTab();
    if (!tab) {
        appTabs.value = [{id: nextId, path}];
        activeTabId.value = nextId++;
    } else if (tab.path === path) {
        return;
    } else {
        tab.path = path;
    }
    store();
}

/**
 * @returns the path of a page without its query and hash
 */
export function pagePath(path: string): string {
    return path.split(/[?#]/)[0] ?? path;
}

/**
 * @returns the name under which the page of a tab is kept while the app runs
 */
export function pageKey(tabId: number, path: string): string {
    return 'tab-' + tabId + ':' + pagePath(path);
}

/** Given to every page that is kept for a tab: the name under which it is kept, see {@link pageKey}. */
export const TAB_PAGE: InjectionKey<string> = Symbol('tabPage');

/** A name a page or a part of it wants its tab to show. */
interface TitleEntry {
    /** The name, `null` lets the page show its usual name. */
    title: string | null;
    /** The CSS classes of the icon, `null` keeps the usual icon. */
    icon: string | null;
}

/** The names pages want their tabs to show, by kept page, the latest registered entry with a name wins. */
const pageTitles = reactive(new Map<string, TitleEntry[]>());
/** The checks of the pages that use Ctrl+W and Ctrl+Tab for their own tabs, by kept page. */
const shortcutOwners = reactive(new Map<string, () => boolean>());
/** The kept pages that are shown right now, only their checks count. */
const shownPages = reactive(new Set<string>());

/**
 * Lets a page, or a part of it, name its tab while tabs are on, for example after the section that is open. Nested
 * parts win over their page while they are there. Does nothing without tabs.
 *
 * @param title the name, `null` for the usual name of the page
 * @param icon the CSS classes of the icon, `null` for the usual icon
 */
export function useTabTitle(title: () => string | null, icon: () => string | null = () => null) {
    const key = inject(TAB_PAGE, null);
    if (!key) return;
    const entry = reactive<TitleEntry>({title: null, icon: null});
    if (!pageTitles.has(key)) pageTitles.set(key, []);
    pageTitles.get(key)!.push(entry);
    watchEffect(() => {
        entry.title = title();
        entry.icon = icon();
    });
    onBeforeUnmount(() => {
        const entries = pageTitles.get(key);
        if (!entries) return;
        const index = entries.indexOf(entry);
        if (index >= 0) entries.splice(index, 1);
        if (!entries.length) pageTitles.delete(key);
    });
}

/**
 * @returns the name and icon a kept page wants its tab to show, `null` for its usual ones. `context` is the name of
 * the next outer part that names the tab differently, `null` if there is none and the usual name of the page fits.
 */
export function tabTitle(key: string): { title: string, icon: string | null, context: string | null } | null {
    const entries = pageTitles.get(key);
    if (!entries) return null;
    for (let index = entries.length - 1; index >= 0; index--) {
        const entry = entries[index]!;
        if (!entry.title) continue;
        let context: string | null = null;
        for (let outer = index - 1; outer >= 0; outer--) {
            const name = entries[outer]!.title;
            if (name && name !== entry.title) {
                context = name;
                break;
            }
        }
        return {title: entry.title, icon: entry.icon, context};
    }
    return null;
}

/**
 * Lets a page use Ctrl+W and Ctrl+Tab for tabs of its own while it is shown and the check says so; the tabs of the
 * app leave these keys to it then. Does nothing without tabs.
 *
 * @param owns whether the page wants the keys right now, for example only while it has tabs of its own open
 */
export function useOwnTabShortcuts(owns: () => boolean) {
    const key = inject(TAB_PAGE, null);
    if (!key) return;
    shortcutOwners.set(key, owns);
    const show = () => {
        shownPages.add(key);
    };
    const hide = () => {
        shownPages.delete(key);
    };
    onMounted(show);
    onActivated(show);
    onDeactivated(hide);
    onBeforeUnmount(() => {
        hide();
        if (shortcutOwners.get(key) === owns) shortcutOwners.delete(key);
    });
}

/**
 * @returns `true` if the shown page uses Ctrl+W and Ctrl+Tab for tabs of its own right now
 */
export function pageOwnsTabShortcuts(): boolean {
    for (const key of shownPages) {
        if (shortcutOwners.get(key)?.()) return true;
    }
    return false;
}

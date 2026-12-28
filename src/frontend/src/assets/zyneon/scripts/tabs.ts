import {computed, inject, type InjectionKey, onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, ref, watchEffect} from "vue";

/** Where the tabs could be switched off while they were an experiment, removed on start. */
const OLD_ENABLED_KEY = "nexapp.neo.settings.experiments.tabs";
/** Where the page of new tabs is chosen, in the general settings. */
export const NEW_TAB_PAGE_KEY = "nexapp.neo.settings.general.startpage";
/** The page of new tabs if none is chosen. */
export const DEFAULT_NEW_TAB_PAGE = "/dashboard";
/** Where the page the app starts with is chosen: a page, {@link START_LAST_PAGE} or {@link START_NEW_TAB}. */
export const START_PAGE_KEY = "nexapp.neo.settings.general.launchpage";
/** The start page choice that opens the page that was shown last. */
export const START_LAST_PAGE = "last";
/** The start page choice that opens the page of new tabs, the default. */
export const START_NEW_TAB = "newtab";
/** Where the page that was shown last is kept, for {@link START_LAST_PAGE}. */
const LAST_PAGE_KEY = "nexapp.neo.tabs.lastPage";
/** Pages that are never a start page or the last page: the start redirect and the setup. */
const NO_START_PAGES = ["/", "/start", "/intro", "/setup"];
/** Where the pinned tabs and the tab groups with their tabs are kept between starts of the app. */
const TABS_KEY = "nexapp.neo.tabs.open";
/** Where all open tabs and groups are kept while the app runs, so reloading the page keeps them. */
const SESSION_TABS_KEY = "nexapp.neo.tabs.session";

/** The colours a tab group can have, as CSS colours. */
export const TAB_GROUP_COLORS = {
    grey: "#8a8f98",
    blue: "#4c8bf5",
    red: "#e8554e",
    yellow: "#f2b43a",
    green: "#3fb36b",
    pink: "#e86aa6",
    purple: "#9b6cf0",
    cyan: "#3cc4d4",
    orange: "#f08a3c"
} as const;

/** The name of a colour of a tab group. */
export type TabGroupColor = keyof typeof TAB_GROUP_COLORS;

/** A tab of the main window: a page of the app that the user can switch back to. */
export interface AppTab {
    /** Tells the tabs apart, unique while the app runs. */
    id: number;
    /** The page of the tab, with its query. */
    path: string;
    /** Pinned tabs stand at the front, only show their icon and can't be in a group. */
    pinned?: boolean;
    /** The group the tab belongs to, see {@link TabGroup}. */
    group?: number | null;
    /** The pages before the shown one, the last is the one "back" shows. Kept for reloads, not for the next start. */
    back?: string[];
    /** The pages "forward" shows again after going back, the last is the next one. */
    forward?: string[];
}

/** Tabs that belong together, shown next to each other behind a coloured label. */
export interface TabGroup {
    /** Tells the groups apart, unique while the app runs. */
    id: number;
    /** The name on the label, may be empty. */
    name: string;
    /** The colour of the label and of the line under its tabs. */
    color: TabGroupColor;
    /** Hides the tabs of the group, except the shown one. */
    collapsed: boolean;
}

/** What is kept of the tabs between starts of the app. */
interface StoredTabs {
    tabs: AppTab[];
    groups?: TabGroup[];
    active: number;
}

/** The open tabs, in their order in the title bar: pinned tabs first, the tabs of a group next to each other. */
export const appTabs = ref<AppTab[]>([]);
/** The tab groups. */
export const tabGroups = ref<TabGroup[]>([]);
/** The id of the tab that is shown. */
export const activeTabId = ref(0);
/** The id the next tab gets. */
let nextId = 1;
/** The id the next group gets. */
let nextGroupId = 1;

/**
 * @returns `true` if the value is the name of a colour of tab groups
 */
function isGroupColor(value: unknown): value is TabGroupColor {
    return typeof value === "string" && value in TAB_GROUP_COLORS;
}

/**
 * @returns the storage of this run of the app, `null` where there is none
 */
function sessionTabs(): Storage | null {
    try {
        return globalThis.sessionStorage ?? null;
    } catch {
        return null;
    }
}

/** How many pages a tab remembers in each direction of its history. */
const HISTORY_LIMIT = 50;

/**
 * @param value a stored history of a tab
 * @returns its pages, without anything that isn't one
 */
function pages(value: unknown): string[] {
    if (!Array.isArray(value)) return [];
    return value.filter((page): page is string => typeof page === "string" && page.startsWith("/")).slice(-HISTORY_LIMIT);
}

/**
 * Restores the tabs: all of them after the page was reloaded, the pinned ones and the groups with their tabs after a
 * new start of the app.
 */
function restore() {
    try {
        const session = sessionTabs()?.getItem(SESSION_TABS_KEY) ?? null;
        const raw = session ?? localStorage.getItem(TABS_KEY);
        if (!raw) return;
        const stored = JSON.parse(raw) as StoredTabs;
        if (!session) {
            stored.tabs = (stored.tabs ?? []).filter(tab => tab.pinned === true || typeof tab.group === "number");
        }
        const groups = (stored.groups ?? []).filter(group => typeof group.id === "number").map((group, index) => ({
            id: index + 1,
            old: group.id,
            name: typeof group.name === "string" ? group.name : "",
            color: isGroupColor(group.color) ? group.color : "grey" as TabGroupColor,
            collapsed: group.collapsed === true
        }));
        const valid = (stored.tabs ?? []).filter(tab => typeof tab.path === "string" && tab.path.startsWith("/"));
        const active = valid.findIndex(tab => tab.id === stored.active);
        const tabs: AppTab[] = valid.map((tab, index) => ({
            id: index + 1,
            path: tab.path,
            pinned: tab.pinned === true,
            group: tab.pinned ? null : groups.find(group => group.old === tab.group)?.id ?? null,
            back: session ? pages(tab.back) : [],
            forward: session ? pages(tab.forward) : []
        }));
        tabGroups.value = groups.map(({old: _old, ...group}) => group);
        appTabs.value = tabs;
        nextId = tabs.length + 1;
        nextGroupId = groups.length + 1;
        activeTabId.value = active >= 0 ? tabs[active]!.id : session ? tabs[0]?.id ?? 0 : 0;
        tidy();
    } catch {
        appTabs.value = [];
        tabGroups.value = [];
    }
}

/**
 * Keeps all tabs for reloads of the page, and the pinned ones and the groups with their tabs for the next start of the
 * app.
 */
function store() {
    const stored: StoredTabs = {tabs: appTabs.value, groups: tabGroups.value, active: activeTabId.value};
    sessionTabs()?.setItem(SESSION_TABS_KEY, JSON.stringify(stored));
    const lasting = appTabs.value.filter(tab => tab.pinned || (tab.group !== null && tab.group !== undefined)).map(({back: _back, forward: _forward, ...tab}) => tab);
    const kept: StoredTabs = {tabs: lasting, groups: tabGroups.value, active: lasting.some(tab => tab.id === activeTabId.value) ? activeTabId.value : 0};
    localStorage.setItem(TABS_KEY, JSON.stringify(kept));
}

/**
 * Puts the tabs in order: pinned tabs first, then the others with the tabs of each group next to each other where the
 * group starts. Forgets groups without tabs.
 */
function tidy() {
    const tabs = appTabs.value;
    const pinned = tabs.filter(tab => tab.pinned);
    const rest: AppTab[] = [];
    const placed = new Set<number>();
    for (const tab of tabs) {
        if (tab.pinned) {
            tab.group = null;
            continue;
        }
        const group = tab.group ?? null;
        if (group === null || !tabGroups.value.some(entry => entry.id === group)) {
            tab.group = null;
            rest.push(tab);
            continue;
        }
        if (placed.has(group)) continue;
        placed.add(group);
        rest.push(...tabs.filter(entry => !entry.pinned && entry.group === group));
    }
    appTabs.value = [...pinned, ...rest];
    tabGroups.value = tabGroups.value.filter(group => placed.has(group.id));
}

/**
 * Puts the tabs in order and keeps them.
 */
function changed() {
    tidy();
    store();
}

localStorage.removeItem(OLD_ENABLED_KEY);
restore();

/**
 * @param page a page with its query
 * @returns `true` if the page can be opened at the start of the app
 */
function isStartable(page: string | null): page is string {
    return !!page && page.startsWith("/") && !NO_START_PAGES.includes(pagePath(page));
}

/**
 * @returns the page new tabs open with, chosen in the general settings
 */
export function newTabPage(): string {
    const page = localStorage.getItem(NEW_TAB_PAGE_KEY);
    return isStartable(page) ? page : DEFAULT_NEW_TAB_PAGE;
}

/**
 * @returns the page the app starts with, chosen in the general settings: a page, the page that was shown last or the
 * page of new tabs
 */
export function startPage(): string {
    const choice = localStorage.getItem(START_PAGE_KEY) ?? START_NEW_TAB;
    if (choice === START_LAST_PAGE) {
        const last = localStorage.getItem(LAST_PAGE_KEY);
        return isStartable(last) ? last : newTabPage();
    }
    return isStartable(choice) ? choice : newTabPage();
}

/**
 * Keeps the shown page for the start page choice {@link START_LAST_PAGE}.
 *
 * @param page the page with its query, without the parameters of the window
 */
export function rememberPage(page: string) {
    if (isStartable(page)) localStorage.setItem(LAST_PAGE_KEY, page);
}

/**
 * Closes all tabs and groups and forgets them, the next page opens the first tab again.
 */
export function forgetTabs() {
    appTabs.value = [];
    tabGroups.value = [];
    activeTabId.value = 0;
    localStorage.removeItem(TABS_KEY);
    sessionTabs()?.removeItem(SESSION_TABS_KEY);
}

/**
 * @returns the tab that is shown, `null` if there are no tabs yet
 */
export function activeTab(): AppTab | null {
    return appTabs.value.find(tab => tab.id === activeTabId.value) ?? null;
}

/**
 * @returns the group with the id, `null` if there is none
 */
export function groupOf(id: number | null | undefined): TabGroup | null {
    if (id === null || id === undefined) return null;
    return tabGroups.value.find(group => group.id === id) ?? null;
}

/**
 * Opens a new tab after the shown one and shows it. There is no limit, the title bar scrolls. Next to a grouped tab
 * the new tab joins its group.
 *
 * @param path the page of the new tab
 * @param group the group of the new tab, the one of the shown tab if omitted
 * @returns the new tab
 */
export function openTab(path: string, group?: number | null): AppTab {
    const current = activeTab();
    const tab: AppTab = {id: nextId++, path, pinned: false, group: group === undefined ? current?.group ?? null : group};
    const tabs = appTabs.value;
    let index = tabs.findIndex(entry => entry.id === activeTabId.value);
    if (tab.group !== null && tab.group !== undefined) {
        const last = tabs.map(entry => entry.group).lastIndexOf(tab.group);
        if (last >= 0 && (index < 0 || tabs[index]?.group !== tab.group)) index = last;
    }
    tabs.splice(index < 0 ? tabs.length : index + 1, 0, tab);
    activeTabId.value = tab.id;
    changed();
    return tab;
}

/**
 * Closes tabs. If no tab would be left, a new one with the page of new tabs is opened instead.
 *
 * @returns the tab that is shown now if the shown tab was closed, else `null`
 */
export function closeTabs(ids: number[]): AppTab | null {
    const tabs = appTabs.value;
    const closing = new Set(ids);
    const index = tabs.findIndex(tab => tab.id === activeTabId.value);
    if (tabs.every(tab => closing.has(tab.id))) {
        const fresh: AppTab = {id: nextId++, path: newTabPage(), pinned: false, group: null};
        appTabs.value = [fresh];
        activeTabId.value = fresh.id;
        changed();
        return fresh;
    }
    let shown: AppTab | null = null;
    if (closing.has(activeTabId.value)) {
        const after = tabs.slice(index + 1).find(tab => !closing.has(tab.id));
        const before = tabs.slice(0, Math.max(0, index)).reverse().find(tab => !closing.has(tab.id));
        shown = after ?? before ?? null;
        if (shown) activeTabId.value = shown.id;
    }
    appTabs.value = tabs.filter(tab => !closing.has(tab.id));
    changed();
    return shown;
}

/**
 * Closes a tab. The last tab can't be closed.
 *
 * @returns the tab that is shown now if the shown tab was closed, else `null`
 */
export function closeTab(id: number): AppTab | null {
    if (appTabs.value.length <= 1) return null;
    return closeTabs([id]);
}

/**
 * Closes all tabs but one and the pinned ones, and shows it.
 */
export function closeOtherTabs(id: number) {
    const tab = appTabs.value.find(entry => entry.id === id);
    if (!tab) return;
    appTabs.value = appTabs.value.filter(entry => entry.id === id || entry.pinned);
    activeTabId.value = tab.id;
    changed();
}

/**
 * The parameters that hold the state of a page (the shown instance, the open tab), per path, see `usePageQuery` in
 * `pageQuery.ts`. They are written by the page itself, so they don't make it another page.
 */
export const PAGE_STATE_PARAMS: Readonly<Record<string, readonly string[]>> = {
    "/library": ["view", "instance", "section", "tab", "settings"],
    "/settings": ["view"],
    "/resource": ["tab"],
    "/skins": ["view"]
};

/**
 * @param path a page with its query
 * @returns the page in a form that doesn't depend on the order of the query parameters or on the state of the page
 */
function comparablePath(path: string): string {
    const url = new URL(path, "http://nex.invalid");
    const state = PAGE_STATE_PARAMS[url.pathname] ?? [];
    const query = [...url.searchParams.entries()].filter(([key]) => !state.includes(key)).sort(([a, valueA], [b, valueB]) => a === b ? valueA.localeCompare(valueB) : a.localeCompare(b));
    return url.pathname + "?" + new URLSearchParams(query).toString() + url.hash;
}

/**
 * Shows the tab that already shows exactly this page (same page and query, in any order, apart from the state of the
 * page, see {@link PAGE_STATE_PARAMS}), else opens a new one.
 *
 * @param path the page with its query
 * @param group the group of a new tab, see {@link openTab}
 * @returns the shown tab
 */
export function showOrOpenTab(path: string, group?: number | null): AppTab {
    const wanted = comparablePath(path);
    const existing = appTabs.value.find(tab => comparablePath(tab.path) === wanted);
    if (existing) {
        if (existing.group !== null && existing.group !== undefined && groupOf(existing.group)?.collapsed) {
            toggleGroupCollapsed(existing.group);
        }
        activateTab(existing.id);
        return existing;
    }
    return openTab(path, group);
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
 * Moves a tab to another place in the title bar. Dropped between two tabs of a group it joins the group, dropped
 * away from its group it leaves it. Pinned tabs stay in front.
 *
 * @param to the index the tab gets
 */
export function moveTab(id: number, to: number) {
    const tabs = appTabs.value;
    const from = tabs.findIndex(tab => tab.id === id);
    if (from < 0) return;
    const [tab] = tabs.splice(from, 1);
    const index = Math.max(0, Math.min(to, tabs.length));
    tabs.splice(index, 0, tab!);
    if (!tab!.pinned) {
        const before = tabs[index - 1]?.group ?? null;
        const after = tabs[index + 1]?.group ?? null;
        if (before !== null && before === after) {
            tab!.group = before;
        } else if (tab!.group !== null && tab!.group !== undefined && before !== tab!.group && after !== tab!.group) {
            tab!.group = null;
        }
    }
    changed();
}

/**
 * Puts a dragged tab where it was dropped, with the group it was dropped into. Pinned tabs stay in front and never
 * join a group.
 *
 * @param to the index the tab gets among the other tabs
 * @param group the group the tab joins, `null` for none
 */
export function placeTab(id: number, to: number, group: number | null) {
    const tabs = appTabs.value;
    const from = tabs.findIndex(tab => tab.id === id);
    if (from < 0) return;
    const [tab] = tabs.splice(from, 1);
    tabs.splice(Math.max(0, Math.min(to, tabs.length)), 0, tab!);
    tab!.group = tab!.pinned || !groupOf(group) ? null : group;
    changed();
}

/**
 * Pins a tab to the front or lets it go again. Pinned tabs leave their group.
 */
export function setPinned(id: number, pinned: boolean) {
    const tab = appTabs.value.find(entry => entry.id === id);
    if (!tab) return;
    const tabs = appTabs.value;
    tabs.splice(tabs.indexOf(tab), 1);
    const pinnedCount = tabs.filter(entry => entry.pinned).length;
    tab.pinned = pinned;
    tab.group = null;
    tabs.splice(pinnedCount, 0, tab);
    changed();
}

/**
 * Puts a tab into a new group.
 *
 * @returns the new group
 */
export function groupTab(id: number, color?: TabGroupColor): TabGroup | null {
    const tab = appTabs.value.find(entry => entry.id === id);
    if (!tab) return null;
    const used = new Set(tabGroups.value.map(group => group.color));
    const free = (Object.keys(TAB_GROUP_COLORS) as TabGroupColor[]).find(name => !used.has(name)) ?? "grey";
    const group: TabGroup = {id: nextGroupId++, name: "", color: color ?? free, collapsed: false};
    tabGroups.value.push(group);
    tab.pinned = false;
    tab.group = group.id;
    changed();
    return group;
}

/**
 * Puts a tab into an existing group, behind its last tab.
 */
export function addToGroup(id: number, groupId: number) {
    const tabs = appTabs.value;
    const tab = tabs.find(entry => entry.id === id);
    if (!tab || !groupOf(groupId)) return;
    tabs.splice(tabs.indexOf(tab), 1);
    const last = tabs.map(entry => entry.group).lastIndexOf(groupId);
    tab.pinned = false;
    tab.group = groupId;
    tabs.splice(last + 1, 0, tab);
    changed();
}

/**
 * Takes a tab out of its group, it is placed behind the group.
 */
export function removeFromGroup(id: number) {
    const tabs = appTabs.value;
    const tab = tabs.find(entry => entry.id === id);
    if (!tab || tab.group === null || tab.group === undefined) return;
    const group = tab.group;
    tabs.splice(tabs.indexOf(tab), 1);
    const last = tabs.map(entry => entry.group).lastIndexOf(group);
    tab.group = null;
    tabs.splice(last + 1, 0, tab);
    changed();
}

/**
 * Renames a group.
 */
export function renameGroup(id: number, name: string) {
    const group = groupOf(id);
    if (!group) return;
    group.name = name.trim();
    store();
}

/**
 * Gives a group another colour.
 */
export function setGroupColor(id: number, color: TabGroupColor) {
    const group = groupOf(id);
    if (!group) return;
    group.color = color;
    store();
}

/**
 * Collapses a group or opens it again.
 */
export function toggleGroupCollapsed(id: number) {
    const group = groupOf(id);
    if (!group) return;
    group.collapsed = !group.collapsed;
    store();
}

/**
 * Dissolves a group, its tabs stay open.
 */
export function ungroup(id: number) {
    for (const tab of appTabs.value) {
        if (tab.group === id) tab.group = null;
    }
    changed();
}

/**
 * Closes all tabs of a group.
 *
 * @returns the tab that is shown now if the shown tab was closed, else `null`
 */
export function closeGroup(id: number): AppTab | null {
    return closeTabs(appTabs.value.filter(tab => tab.group === id).map(tab => tab.id));
}

/** A step through the history of a tab that waits for the router to show its page, see {@link historyStep}. */
let pendingStep: { tab: number; direction: "back" | "forward"; to: string } | null = null;

/**
 * @param list a history of a tab
 * @param page a page to add at its end
 */
function remember(list: string[], page: string) {
    list.push(page);
    if (list.length > HISTORY_LIMIT) list.splice(0, list.length - HISTORY_LIMIT);
}

/**
 * Remembers the page the shown tab is on, called whenever the page changes. Creates the first tab if there is none.
 * A new page puts the old one into the history of the tab (and forgets the pages to go forward to), unless it only
 * replaced the old one (`router.replace`, for example a cleaned up address). A page that replaces the old one with the
 * page it came from (a link to `/library` that the page completes to its last state) drops that page from the history
 * again, so going back doesn't show the same page twice. A step of {@link historyStep} moves the page from one side
 * of the history to the other instead.
 *
 * @param path     the page with its query
 * @param replaced `true` if the page replaced the old one instead of following it
 */
export function followPage(path: string, replaced = false) {
    const tab = activeTab();
    const step = pendingStep;
    pendingStep = null;
    if (!tab) {
        appTabs.value = [...appTabs.value, {id: nextId, path, pinned: false, group: null, back: [], forward: []}];
        activeTabId.value = nextId++;
    } else if (tab.path === path) {
        return;
    } else {
        const back = tab.back ??= [];
        const forward = tab.forward ??= [];
        if (step && step.tab === tab.id && step.to === path) {
            (step.direction === "back" ? back : forward).pop();
            remember(step.direction === "back" ? forward : back, tab.path);
        } else if (!replaced) {
            remember(back, tab.path);
            forward.length = 0;
        } else if (back[back.length - 1] === path) {
            back.pop();
        }
        tab.path = path;
    }
    store();
}

/** Whether the shown tab can go back and forward. */
export const tabHistory = computed(() => {
    const tab = activeTab();
    return {back: (tab?.back?.length ?? 0) > 0, forward: (tab?.forward?.length ?? 0) > 0};
});

/**
 * Starts a step back or forward in the history of the shown tab: the caller lets the router show the returned page,
 * {@link followPage} then moves the pages of the history.
 *
 * @param direction where to go
 * @returns the page to show, `null` if there is none in that direction
 */
export function historyStep(direction: "back" | "forward"): string | null {
    const tab = activeTab();
    const list = direction === "back" ? tab?.back : tab?.forward;
    const to = list?.[list.length - 1];
    if (!tab || !to) return null;
    pendingStep = {tab: tab.id, direction, to};
    return to;
}

/** Goes back or forward in the shown tab, set by the main window; `null` in windows without tabs. */
let historyNavigator: ((direction: "back" | "forward") => void) | null = null;

/**
 * Sets what goes back and forward in the shown tab, done by the main window.
 *
 * @param navigator the navigation, `null` to remove it
 */
export function setHistoryNavigator(navigator: ((direction: "back" | "forward") => void) | null) {
    historyNavigator = navigator;
}

/**
 * Goes back or forward like the buttons of the title bar, for other inputs such as the gamepad.
 *
 * @param direction where to go
 * @returns `false` if this window has no such navigation, then the caller can use the history of the browser
 */
export function goInHistory(direction: "back" | "forward"): boolean {
    if (!historyNavigator) return false;
    historyNavigator(direction);
    return true;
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

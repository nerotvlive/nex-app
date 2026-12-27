import {beforeAll, beforeEach, describe, expect, it} from "vitest";

/** A simple stand-in for the storage of the browser, the tests run without one. */
class MemoryStorage {
    private readonly values = new Map<string, string>();

    getItem(key: string): string | null {
        return this.values.get(key) ?? null;
    }

    setItem(key: string, value: string) {
        this.values.set(key, String(value));
    }

    removeItem(key: string) {
        this.values.delete(key);
    }
}

let tabs: typeof import("./tabs.ts");

/**
 * @returns the paths of the open tabs in their order
 */
function paths(): string[] {
    return tabs.appTabs.value.map(tab => tab.path);
}

describe('tabs', () => {
    beforeAll(async () => {
        Object.defineProperty(globalThis, 'localStorage', {value: new MemoryStorage(), configurable: true});
        tabs = await import("./tabs.ts");
    });

    beforeEach(() => {
        tabs.forgetTabs();
    });

    it('keeps a history per tab and goes back and forward in it', () => {
        tabs.followPage('/dashboard');
        tabs.followPage('/library');
        tabs.followPage('/library?view=overview', true);
        expect(tabs.tabHistory.value).toEqual({back: true, forward: false});
        expect(tabs.historyStep('back')).toBe('/dashboard');
        tabs.followPage('/dashboard');
        expect(tabs.tabHistory.value).toEqual({back: false, forward: true});
        expect(tabs.historyStep('forward')).toBe('/library?view=overview');
        tabs.followPage('/library?view=overview');
        expect(tabs.tabHistory.value).toEqual({back: true, forward: false});
        tabs.followPage('/skins');
        tabs.historyStep('back');
        tabs.followPage('/library?view=overview');
        tabs.followPage('/settings');
        expect(tabs.tabHistory.value).toEqual({back: true, forward: false});
        const other = tabs.openTab('/discover');
        tabs.followPage('/discover');
        expect(other.back ?? []).toEqual([]);
        expect(tabs.historyStep('back')).toBeNull();
    });

    it('drops a page from the history when the next page replaces it with that page again', () => {
        tabs.followPage('/settings?view=java');
        tabs.followPage('/library?view=overview');
        tabs.followPage('/library');
        tabs.followPage('/library?view=overview', true);
        expect(tabs.historyStep('back')).toBe('/settings?view=java');
    });

    it('creates the first tab from the shown page and follows it', () => {
        tabs.followPage('/library');
        tabs.followPage('/settings');
        expect(paths()).toEqual(['/settings']);
        expect(tabs.activeTab()?.path).toBe('/settings');
    });

    it('shows a tab that already has exactly the page instead of opening another one', () => {
        tabs.followPage('/library');
        const resource = tabs.openTab('/resource?source=modrinth&modrinth=AAA&kind=mod');
        tabs.openTab('/skins');
        const shown = tabs.showOrOpenTab('/resource?kind=mod&modrinth=AAA&source=modrinth');
        expect(shown.id).toBe(resource.id);
        expect(tabs.activeTabId.value).toBe(resource.id);
        expect(paths()).toHaveLength(3);
        tabs.showOrOpenTab('/resource?source=modrinth&modrinth=AAA&kind=mod&instance=x');
        expect(paths()).toHaveLength(4);
        const versions = tabs.openTab('/resource?source=modrinth&modrinth=BBB&tab=versions');
        expect(tabs.showOrOpenTab('/resource?modrinth=BBB&source=modrinth').id).toBe(versions.id);
    });

    it('opens new tabs after the shown one and shows them', () => {
        tabs.followPage('/library');
        const first = tabs.activeTabId.value;
        tabs.openTab('/skins');
        tabs.activateTab(first);
        tabs.openTab('/dashboard');
        expect(paths()).toEqual(['/library', '/dashboard', '/skins']);
        expect(tabs.activeTab()?.path).toBe('/dashboard');
    });

    it('shows the neighbour when the shown tab is closed and keeps the last tab', () => {
        tabs.followPage('/library');
        const second = tabs.openTab('/skins');
        tabs.openTab('/settings');
        tabs.activateTab(second.id);
        expect(tabs.closeTab(second.id)?.path).toBe('/settings');
        expect(paths()).toEqual(['/library', '/settings']);
        tabs.closeOtherTabs(tabs.activeTabId.value);
        expect(paths()).toEqual(['/settings']);
        expect(tabs.closeTab(tabs.activeTabId.value)).toBeNull();
        expect(paths()).toEqual(['/settings']);
    });

    it('moves tabs and opens as many as wanted', () => {
        tabs.followPage('/library');
        const skins = tabs.openTab('/skins');
        tabs.openTab('/settings');
        tabs.moveTab(skins.id, 0);
        expect(paths()).toEqual(['/skins', '/library', '/settings']);
        for (let i = 0; i < 500; i++) tabs.openTab('/dashboard');
        expect(tabs.appTabs.value.length).toBe(503);
        expect(new Set(tabs.appTabs.value.map(tab => tab.id)).size).toBe(503);
    });

    it('keeps pinned tabs in front and groups together', () => {
        tabs.followPage('/library');
        const library = tabs.activeTabId.value;
        const skins = tabs.openTab('/skins');
        const settings = tabs.openTab('/settings');
        tabs.setPinned(settings.id, true);
        expect(paths()).toEqual(['/settings', '/library', '/skins']);
        tabs.moveTab(settings.id, 2);
        expect(paths()[0]).toBe('/settings');
        const group = tabs.groupTab(library)!;
        tabs.activateTab(skins.id);
        const tools = tabs.openTab('/tools', null);
        tabs.addToGroup(skins.id, group.id);
        expect(paths()).toEqual(['/settings', '/library', '/skins', '/tools']);
        expect(tabs.appTabs.value.filter(tab => tab.group === group.id).length).toBe(2);
        tabs.moveTab(tools.id, 2);
        expect(tabs.appTabs.value.find(tab => tab.id === tools.id)?.group).toBe(group.id);
        tabs.moveTab(tools.id, 0);
        expect(tabs.appTabs.value.find(tab => tab.id === tools.id)?.group ?? null).toBeNull();
        expect(paths()).toEqual(['/settings', '/tools', '/library', '/skins']);
    });

    it('places dropped tabs into and out of groups', () => {
        tabs.followPage('/library');
        const library = tabs.activeTabId.value;
        const group = tabs.groupTab(library)!;
        const skins = tabs.openTab('/skins', null);
        tabs.placeTab(skins.id, 1, group.id);
        expect(tabs.appTabs.value.map(tab => tab.group ?? null)).toEqual([group.id, group.id]);
        tabs.placeTab(skins.id, 0, null);
        expect(paths()).toEqual(['/skins', '/library']);
        expect(tabs.appTabs.value[0]!.group ?? null).toBeNull();
        tabs.setPinned(skins.id, true);
        tabs.placeTab(skins.id, 1, group.id);
        expect(paths()).toEqual(['/skins', '/library']);
        expect(tabs.appTabs.value[0]!.group ?? null).toBeNull();
    });

    it('renames, colours, dissolves and closes groups', () => {
        tabs.followPage('/library');
        const first = tabs.activeTabId.value;
        const group = tabs.groupTab(first, 'red')!;
        const second = tabs.openTab('/skins');
        expect(second.group).toBe(group.id);
        tabs.renameGroup(group.id, '  Work  ');
        tabs.setGroupColor(group.id, 'green');
        tabs.toggleGroupCollapsed(group.id);
        expect(tabs.groupOf(group.id)).toMatchObject({name: 'Work', color: 'green', collapsed: true});
        tabs.ungroup(group.id);
        expect(tabs.tabGroups.value).toEqual([]);
        const again = tabs.groupTab(first)!;
        tabs.addToGroup(second.id, again.id);
        expect(tabs.closeGroup(again.id)?.path).toBe('/dashboard');
        expect(paths()).toEqual(['/dashboard']);
        expect(tabs.tabGroups.value).toEqual([]);
    });

    it('keeps pages per tab and path, without query', () => {
        expect(tabs.pageKey(3, '/settings?view=java#top')).toBe('tab-3:/settings');
        expect(tabs.pageKey(3, '/settings')).not.toBe(tabs.pageKey(4, '/settings'));
    });

    it('keeps the tabs and can forget them', () => {
        tabs.followPage('/library');
        tabs.openTab('/skins');
        expect(JSON.parse(localStorage.getItem('nexapp.neo.tabs.open')!).tabs.length).toBe(0);
        tabs.forgetTabs();
        expect(tabs.appTabs.value).toEqual([]);
        expect(localStorage.getItem('nexapp.neo.tabs.open')).toBeNull();
    });

    it('keeps only pinned tabs for the next start', () => {
        tabs.followPage('/library');
        tabs.openTab('/skins');
        tabs.setPinned(tabs.appTabs.value[0]!.id, true);
        const kept = JSON.parse(localStorage.getItem('nexapp.neo.tabs.open')!);
        expect(kept.tabs.map((tab: {path: string}) => tab.path)).toEqual(['/library']);
        expect(kept.active).toBe(0);
    });

    it('keeps tab groups with their tabs for the next start', () => {
        tabs.followPage('/library');
        const group = tabs.groupTab(tabs.appTabs.value[0]!.id, 'green')!;
        tabs.renameGroup(group.id, 'Work');
        tabs.openTab('/skins');
        tabs.openTab('/settings', null);
        const kept = JSON.parse(localStorage.getItem('nexapp.neo.tabs.open')!);
        expect(kept.tabs.map((tab: {path: string}) => tab.path)).toEqual(['/library', '/skins']);
        expect(kept.groups).toMatchObject([{name: 'Work', color: 'green'}]);
        expect(kept.active).toBe(0);
    });

    it('starts with the chosen page, the last page or the page of new tabs', () => {
        localStorage.setItem(tabs.NEW_TAB_PAGE_KEY, '/discover');
        localStorage.removeItem(tabs.START_PAGE_KEY);
        expect(tabs.startPage()).toBe('/discover');
        localStorage.setItem(tabs.START_PAGE_KEY, tabs.START_LAST_PAGE);
        expect(tabs.startPage()).toBe('/discover');
        tabs.rememberPage('/library?view=instance&instance=fo');
        tabs.rememberPage('/setup');
        expect(tabs.startPage()).toBe('/library?view=instance&instance=fo');
        localStorage.setItem(tabs.START_PAGE_KEY, '/skins');
        expect(tabs.startPage()).toBe('/skins');
        localStorage.setItem(tabs.START_PAGE_KEY, '/intro');
        expect(tabs.startPage()).toBe('/discover');
    });
});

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
        tabs.setTabsEnabled(false);
        tabs.setTabsEnabled(true);
    });

    it('creates the first tab from the shown page and follows it', () => {
        tabs.followPage('/library');
        tabs.followPage('/settings');
        expect(paths()).toEqual(['/settings']);
        expect(tabs.activeTab()?.path).toBe('/settings');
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

    it('keeps pages per tab and path, without query', () => {
        expect(tabs.pageKey(3, '/settings?view=java#top')).toBe('tab-3:/settings');
        expect(tabs.pageKey(3, '/settings')).not.toBe(tabs.pageKey(4, '/settings'));
    });

    it('keeps the tabs and forgets them when the experiment is switched off', () => {
        tabs.followPage('/library');
        tabs.openTab('/skins');
        expect(JSON.parse(localStorage.getItem('nexapp.neo.tabs.open')!).tabs.length).toBe(2);
        tabs.setTabsEnabled(false);
        expect(tabs.appTabs.value).toEqual([]);
        expect(localStorage.getItem('nexapp.neo.tabs.open')).toBeNull();
    });
});

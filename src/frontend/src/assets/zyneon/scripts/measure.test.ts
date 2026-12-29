import {afterEach, describe, expect, it, vi} from 'vitest';

vi.mock('./types/status', () => ({getApplicationStatus: async () => ({measure: ''})}));
vi.mock('./api', () => ({hasBackend: () => false, ipcInvoke: async () => ({})}));
vi.mock('./setup', () => ({finishSetup: () => undefined, isSetupFinished: () => true}));
const os = {name: 'Windows 11'};
vi.mock('./shared', () => ({getApiStatus: () => ({system: {os}})}));
vi.mock('./tabs', () => ({activateTab: () => null, appTabs: {value: []}, closeOtherTabs: () => undefined, openTab: () => ({id: 0, path: '/'})}));
vi.stubGlobal('window', globalThis);

const {nextPage} = await import('./metrics');
const {MEASURED_PAGES, MEASURED_TABS, MEASUREMENT_PHASES, restoreStorage, saveStorage, sharesBrowserData} = await import('./measure');
const en = (await import('../locales/en.json')).default as {measurement: {phases: Record<string, string>}};

describe('measurement', () => {
    afterEach(() => {
        vi.useRealTimers();
    });

    it('gives up waiting for a page after the limit', async () => {
        vi.useFakeTimers();
        const page = nextPage(1000);
        vi.advanceTimersByTime(1000);
        await expect(page).resolves.toBeNull();
    });

    it('opens tabs that always change the page, so every step draws one', () => {
        const paths = Array.from({length: MEASURED_TABS}, (_, index) => MEASURED_PAGES[(index + 1) % MEASURED_PAGES.length]);
        expect(new Set(MEASURED_PAGES).size).toBe(MEASURED_PAGES.length);
        paths.forEach((path, index) => {
            if (index > 0) expect(path).not.toBe(paths[index - 1]);
        });
        expect(paths[0]).not.toBe(MEASURED_PAGES[MEASURED_PAGES.length - 1]);
    });

    it('names every phase in the notice', () => {
        for (const phases of Object.values(MEASUREMENT_PHASES)) {
            for (const phase of phases) expect(en.measurement.phases[phase]).toBeTruthy();
        }
    });

    it('only shares the browser data with the normal app on macOS', () => {
        os.name = 'Windows 11';
        expect(sharesBrowserData()).toBe(false);
        os.name = 'Linux';
        expect(sharesBrowserData()).toBe(false);
        os.name = 'Mac OS X';
        expect(sharesBrowserData()).toBe(true);
    });

    it('puts the local storage back the way it was', () => {
        const data = new Map<string, string>();
        vi.stubGlobal('localStorage', {
            get length() { return data.size; },
            key: (index: number) => [...data.keys()][index] ?? null,
            getItem: (key: string) => data.get(key) ?? null,
            setItem: (key: string, value: string) => void data.set(key, value),
            removeItem: (key: string) => void data.delete(key),
            clear: () => data.clear()
        });
        data.set('tabs', '[1,2]');
        data.set('setup', 'true');
        const saved = saveStorage();
        data.set('tabs', '[]');
        data.delete('setup');
        data.set('new', 'x');
        restoreStorage(saved);
        expect(Object.fromEntries(data)).toEqual({tabs: '[1,2]', setup: 'true'});
    });
});

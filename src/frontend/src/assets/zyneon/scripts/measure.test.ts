import {afterEach, describe, expect, it, vi} from 'vitest';

vi.mock('./types/status', () => ({getApplicationStatus: async () => ({measure: ''})}));
vi.mock('./api', () => ({hasBackend: () => false, ipcInvoke: async () => ({})}));
vi.mock('./setup', () => ({finishSetup: () => undefined}));
vi.mock('./tabs', () => ({activateTab: () => null, appTabs: {value: []}, closeOtherTabs: () => undefined, openTab: () => ({id: 0, path: '/'})}));
vi.stubGlobal('window', globalThis);

const {nextPage} = await import('./metrics');
const {MEASURED_PAGES, MEASURED_TABS, MEASUREMENT_PHASES} = await import('./measure');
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
});

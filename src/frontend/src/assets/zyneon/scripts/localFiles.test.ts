import {describe, expect, it} from 'vitest';
import {localFileUrl, servedByApp} from './localFiles';

describe('local files', () => {
    it('knows the app scheme on every system and nothing else', () => {
        expect(servedByApp({protocol: 'nex:', hostname: 'localhost'})).toBe(true);
        expect(servedByApp({protocol: 'https:', hostname: 'nex.localhost'})).toBe(true);
        expect(servedByApp({protocol: 'http:', hostname: 'localhost'})).toBe(false);
        expect(servedByApp({protocol: 'https:', hostname: 'zyneonapex.github.io'})).toBe(false);
    });

    it('builds escaped addresses with the version, none outside the app', () => {
        const app = {protocol: 'nex:', hostname: 'localhost'};
        expect(localFileUrl('screenshots', 'my pack', '2026-12-21_10.00.00 #1.png', 42, app)).toBe('/_local/screenshots/my%20pack/2026-12-21_10.00.00%20%231.png?v=42');
        expect(localFileUrl('style', 'fo', 'background', 7, app)).toBe('/_local/style/fo/background?v=7');
        expect(localFileUrl('style', 'fo', 'background', 7, {protocol: 'http:', hostname: 'localhost'})).toBeNull();
    });
});

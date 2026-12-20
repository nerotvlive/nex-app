import {describe, expect, it} from 'vitest';
import {clearDebugLog, debugLog, debugState, formatDebugEntries, formatDebugTime, installDebug, shortUrl, stopDebug} from './debug';

describe('debug', () => {
    it('keeps nothing before it is installed and after it is stopped', () => {
        debugLog('test', 'early');
        expect(debugState.entries).toHaveLength(0);
        installDebug(null);
        debugLog('test', 'kept');
        expect(debugState.entries.some((entry) => entry.message === 'kept')).toBe(true);
        stopDebug();
        expect(debugState.entries).toHaveLength(0);
        debugLog('test', 'late');
        expect(debugState.entries).toHaveLength(0);
    });

    it('drops entries while paused and keeps at most 400', () => {
        installDebug(null);
        clearDebugLog();
        debugState.paused = true;
        debugLog('test', 'dropped');
        expect(debugState.entries).toHaveLength(0);
        debugState.paused = false;
        for (let i = 0; i < 450; i++) {
            debugLog('test', String(i));
        }
        expect(debugState.entries).toHaveLength(400);
        expect(debugState.entries[0].message).toBe('50');
        stopDebug();
    });

    it('formats entries and addresses', () => {
        expect(formatDebugTime(12345.6)).toBe('12.346');
        expect(formatDebugEntries([{id: 1, time: 1500, source: 'ipc', message: 'x 3 ms', level: 'warn'}])).toBe('1.500 [ipc] WARN x 3 ms');
        expect(shortUrl('https://api.modrinth.com/v2/project/abc?x=1')).toBe('api.modrinth.com/v2/project/abc');
    });
});

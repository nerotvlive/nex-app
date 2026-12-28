import {describe, expect, it} from 'vitest';
import {isBrowserHistoryKey} from './navigationGuard';

/** @param key the key @param modifiers the pressed modifiers @returns a key event */
const press = (key: string, modifiers: Partial<{altKey: boolean, ctrlKey: boolean, metaKey: boolean, shiftKey: boolean}> = {}) =>
    ({key, altKey: false, ctrlKey: false, metaKey: false, shiftKey: false, ...modifiers});

describe('navigation guard', () => {
    it('knows the history shortcuts of the browser per system', () => {
        expect(isBrowserHistoryKey(press('ArrowLeft', {altKey: true}), false)).toBe(true);
        expect(isBrowserHistoryKey(press('ArrowRight', {altKey: true}), false)).toBe(true);
        expect(isBrowserHistoryKey(press('ArrowLeft'), false)).toBe(false);
        expect(isBrowserHistoryKey(press('ArrowLeft', {altKey: true, ctrlKey: true}), false)).toBe(false);
        expect(isBrowserHistoryKey(press('[', {metaKey: true}), true)).toBe(true);
        expect(isBrowserHistoryKey(press('[', {metaKey: true}), false)).toBe(false);
        expect(isBrowserHistoryKey(press('BrowserBack'), false)).toBe(true);
        expect(isBrowserHistoryKey(press('BrowserForward'), true)).toBe(true);
    });
});

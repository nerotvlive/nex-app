import {describe, expect, it} from 'vitest';
import {pendingCount, splitList} from './zyndexManager';
import {textColorOn} from './search/sources';

describe('zyndex manager', () => {
    it('splits lists at commas and line breaks', () => {
        expect(splitList(' a, b ,,\nc\n')).toEqual(['a', 'b', 'c']);
        expect(splitList('')).toEqual([]);
    });

    it('counts the changes that wait for the publish', () => {
        expect(pendingCount({pending: {index: true, changed: ['a', 'b'], removed: ['c'], uploads: [], pictures: 0}})).toBe(4);
        expect(pendingCount({pending: {index: false, changed: [], removed: [], uploads: [], pictures: 0}})).toBe(0);
    });

    it('picks a readable text color for a badge', () => {
        expect(textColorOn('#ffffff')).toBe('#000000');
        expect(textColorOn('#1e3a8a')).toBe('#ffffff');
    });
});

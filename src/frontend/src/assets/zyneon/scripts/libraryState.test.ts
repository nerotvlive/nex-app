import {describe, expect, it} from 'vitest';
import {contentsTabOf, instanceSection, keepSectionFor, moveContentsTab, resetSection, setContentsTab} from './libraryState';

describe('library state', () => {
    it('remembers the contents tab per instance, about by default', () => {
        expect(contentsTabOf('a')).toBe('about');
        setContentsTab('a', 'mods');
        setContentsTab('b', 'worlds');
        expect(contentsTabOf('a')).toBe('mods');
        expect(contentsTabOf('b')).toBe('worlds');
        expect(contentsTabOf('c')).toBe('about');
        moveContentsTab('a', 'a2');
        expect(contentsTabOf('a')).toBe('about');
        expect(contentsTabOf('a2')).toBe('mods');
        setContentsTab('b', 'about');
        expect(contentsTabOf('b')).toBe('about');
    });

    it('shows the contents again when another instance is chosen, unless the part was kept for it', () => {
        expect(instanceSection.value).toBe('contents');
        instanceSection.value = 'settings';
        resetSection('x');
        expect(instanceSection.value).toBe('contents');
        keepSectionFor('y');
        instanceSection.value = 'logs';
        resetSection('y');
        expect(instanceSection.value).toBe('logs');
        resetSection('y');
        expect(instanceSection.value).toBe('contents');
    });
});

import {describe, expect, it} from 'vitest';
import {contentsTabOf, instanceSection, keepSectionFor, moveContentsTab, parseSettingsTab, resetSection, setContentsTab, settingsTab} from './libraryState';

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

    it('goes back to the first tab of the settings with the section, a kept part keeps it', () => {
        settingsTab.value = 'game';
        keepSectionFor('z');
        resetSection('z');
        expect(settingsTab.value).toBe('game');
        resetSection('w');
        expect(settingsTab.value).toBe('instance');
        expect(parseSettingsTab('design')).toBe('design');
        expect(parseSettingsTab('nope')).toBeNull();
    });
});

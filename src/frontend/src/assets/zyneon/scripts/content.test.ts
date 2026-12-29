import {describe, expect, it} from 'vitest';
import {contentKindOf, filterContent, formatSize, installKindOf, type ContentFile} from './content';

/**
 * @param name the name
 * @param extra other values
 * @returns a content file for tests
 */
const file = (name: string, extra: Partial<ContentFile> = {}): ContentFile => ({
    file: `${name}.jar`, name, enabled: true, folder: false, size: 1, modified: 0, sha1: null, version: null,
    authors: [], description: null, localIcon: false, match: null, sources: [], update: null, ...extra,
});

describe('content', () => {
    it('formats sizes like the library', () => {
        expect(formatSize(512)).toBe('512 B');
        expect(formatSize(129.7 * 1024)).toBe('129.7 KB');
        expect(formatSize(80.9 * 1024 * 1024)).toBe('80.9 MB');
    });

    it('filters by name, file, version and authors', () => {
        const files = [file('Sodium', {authors: ['jellysquid']}), file('Iris', {version: '1.8.1'})];
        expect(filterContent(files, '').length).toBe(2);
        expect(filterContent(files, 'JELLY').map((f) => f.name)).toEqual(['Sodium']);
        expect(filterContent(files, '1.8').map((f) => f.name)).toEqual(['Iris']);
        expect(filterContent(files, 'iris.jar').map((f) => f.name)).toEqual(['Iris']);
    });

    it('installs worlds as worlds and modpacks not as content', () => {
        expect(installKindOf('world')).toBe('worlds');
        expect(contentKindOf('world')).toBeNull();
        expect(installKindOf('mod')).toBe('mods');
        expect(installKindOf('shader')).toBe('shaders');
        expect(installKindOf('modpack')).toBeNull();
    });
});

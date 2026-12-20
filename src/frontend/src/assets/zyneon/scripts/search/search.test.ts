import {describe, expect, it} from 'vitest';
import {
    compareVersions, interleave, mergeGroups, mergeHits, normalizeKey, prettifyLabel, pruneSelection, resolveSelection, sameProject,
} from './searchMerge';
import {buildModrinthFacets, buildModrinthGroups, mapModrinthHit} from './modrinthSearchService';
import {applyPostFilter, buildCurseforgeFilter, buildCurseforgeGroups, curseforgeSortField, mapCurseforgeHit} from './curseforgeSearchService';
import {parseSearchParams, selectionFromTags} from './searchParams';
import type {FilterGroup, SearchHit} from './searchResult';

const hit = (title: string, slug: string, authors: string[], source: 'modrinth' | 'curseforge', downloads = 10): SearchHit => ({
    key: `${source}:${slug}`, title, slug, authors, summary: '', iconUrl: null, downloads, updated: '2026-01-01', created: '2025-01-01',
    sources: [{id: source, projectId: slug, url: `https://example.com/${slug}`}],
});

describe('searchMerge', () => {
    it('normalizes names and unifies aliases', () => {
        expect(normalizeKey('Kitchen-Sink')).toBe('kitchensink');
        expect(normalizeKey('Adventure and RPG')).toBe('adventure');
        expect(prettifyLabel('kitchen-sink')).toBe('Kitchen-Sink');
    });

    it('compares versions numerically', () => {
        expect(compareVersions('1.20.1', '1.9')).toBeGreaterThan(0);
        expect(compareVersions('1.20', '1.20.0')).toBe(0);
    });

    it('merges cards by key and keeps releases out of the unstable card', () => {
        const merged: FilterGroup[] = mergeGroups([
            [{id: 'categories', title: 'C', options: [{key: 'magic', label: 'Magic', values: {modrinth: 'magic'}}]},
                {id: 'versionsStable', title: 'S', options: [{key: '1.20.1', label: '1.20.1', values: {modrinth: '1.20.1'}}]}],
            [{id: 'categories', title: 'C', options: [{key: 'magic', label: 'Magic', values: {curseforge: '12'}}]},
                {id: 'versionsUnstable', title: 'U', options: [{key: '1.20.1', label: '1.20.1', values: {curseforge: '1.20.1'}},
                    {key: '24w01a', label: '24w01a', values: {curseforge: '24w01a'}}]}],
        ]);
        expect(merged.map((g: FilterGroup) => g.id)).toEqual(['versionsStable', 'versionsUnstable', 'categories']);
        expect(merged[2].options[0].values).toEqual({modrinth: 'magic', curseforge: '12'});
        expect(merged[1].options.map((o) => o.key)).toEqual(['24w01a']);
    });

    it('resolves a selection per source and skips sources without a match', () => {
        const groups: FilterGroup[] = [{id: 'categories', title: 'C', options: [
            {key: 'magic', label: 'Magic', values: {modrinth: 'magic', curseforge: '12'}},
            {key: 'cursed', label: 'Cursed', values: {modrinth: 'cursed'}}]}];
        expect(resolveSelection(groups, {categories: ['magic', 'cursed']}, 'curseforge')).toEqual({categories: ['12']});
        expect(resolveSelection(groups, {categories: ['cursed']}, 'curseforge')).toBeNull();
        expect(resolveSelection(groups, {}, 'curseforge')).toEqual({});
    });

    it('prunes what is no longer offered', () => {
        const groups: FilterGroup[] = [{id: 'loaders', title: 'L', options: [{key: 'fabric', label: 'Fabric', values: {}}]}];
        expect(pruneSelection({loaders: ['fabric', 'forge'], gone: ['x']}, groups)).toEqual({loaders: ['fabric']});
        const same = {loaders: ['fabric']};
        expect(pruneSelection(same, groups)).toBe(same);
    });

    it('joins the same project of two sources and sums the downloads', () => {
        const a: SearchHit = hit('Just Enough Items', 'jei', ['mezz'], 'modrinth', 100);
        const b: SearchHit = hit('Just Enough Items (JEI)', 'jei', ['mezz'], 'curseforge', 50);
        expect(sameProject(a, b)).toBe(false);
        const c: SearchHit = hit('Just Enough Items', 'just-enough-items', ['Mezz'], 'curseforge', 50);
        expect(sameProject(a, c)).toBe(true);
        const merged: SearchHit[] = mergeHits([a], [c, hit('Other', 'other', ['x'], 'curseforge')]);
        expect(merged).toHaveLength(2);
        expect(merged[0].sources.map((s) => s.id)).toEqual(['modrinth', 'curseforge']);
        expect(merged[0].downloads).toBe(150);
        expect(a.sources).toHaveLength(1);
    });

    it('does not join different projects with the same name and unrelated authors', () => {
        expect(sameProject(hit('Wings', 'a', ['one'], 'modrinth'), hit('Wings', 'b', ['two'], 'curseforge'))).toBe(false);
    });

    it('interleaves lists', () => {
        expect(interleave([[1, 2, 3], [10, 20]])).toEqual([1, 10, 2, 20, 3]);
    });
});

describe('modrinth mapping', () => {
    it('builds cards per kind', () => {
        const groups: FilterGroup[] = buildModrinthGroups('shader',
            [{name: 'fantasy', project_type: 'shader', header: 'categories'}, {name: 'adventure', project_type: 'mod', header: 'categories'},
                {name: 'low', project_type: 'shader', header: 'performance impact'}],
            [{name: 'fabric', supported_project_types: ['mod']}],
            [{version: '1.21', version_type: 'release', date: ''}, {version: '24w01a', version_type: 'snapshot', date: 'd'}]);
        expect(groups.map((g: FilterGroup) => g.id)).toEqual(['categories', 'performance', 'versionsStable', 'versionsUnstable']);
        expect(groups[0].options.map((o) => o.label)).toEqual(['Fantasy']);
    });

    it('offers only supported loaders and the environment for mods', () => {
        const groups: FilterGroup[] = buildModrinthGroups('mod', [],
            [{name: 'fabric', supported_project_types: ['mod']}, {name: 'bukkit', supported_project_types: ['mod']}, {name: 'neoforge', supported_project_types: ['mod']}],
            []);
        expect(groups.find((g) => g.id === 'loaders')!.options.map((o) => o.label)).toEqual(['Fabric', 'NeoForge']);
        expect(groups.find((g) => g.id === 'environments')!.options.map((o) => o.key)).toEqual(['client', 'server']);
        expect(buildModrinthGroups('world', [], [], [])).toEqual([]);
    });

    it('builds facets: alternatives inside a card, all cards together', () => {
        expect(buildModrinthFacets('mod', {
            categories: ['magic', 'adventure'], loaders: ['fabric'], versionsStable: ['1.20.1'], versionsUnstable: ['24w01a'], environments: ['client'],
        })).toEqual([
            ['project_type:mod'], ['versions:1.20.1', 'versions:24w01a'], ['categories:magic', 'categories:adventure'], ['categories:fabric'],
            ['client_side:required', 'client_side:optional'],
        ]);
    });

    it('maps a hit', () => {
        const mapped: SearchHit = mapModrinthHit({
            project_id: 'AABB', project_type: 'mod', slug: 'sodium', author: 'jellysquid3', title: 'Sodium', description: 'Fast',
            icon_url: null, downloads: 5, date_modified: 'm', date_created: 'c',
        });
        expect(mapped.sources[0]).toEqual({id: 'modrinth', projectId: 'AABB', url: 'https://modrinth.com/mod/sodium'});
        expect(mapped.authors).toEqual(['jellysquid3']);
    });
});

describe('curseforge mapping', () => {
    it('builds cards', () => {
        const groups: FilterGroup[] = buildCurseforgeGroups('mod', [{id: 409, name: 'Technology'}],
            [{version: '1.20.1', date: ''}, {version: '24w01a', date: ''}]);
        expect(groups.map((g: FilterGroup) => g.id)).toEqual(['categories', 'loaders', 'versionsStable', 'versionsUnstable']);
        expect(groups[1].options.map((o) => o.values.curseforge)).toEqual(['4', '1', '6', '5']);
        expect(buildCurseforgeGroups('shader', [], []).length).toBe(0);
    });

    it('sends the loader to CurseForge only together with a version', () => {
        expect(buildCurseforgeFilter({loaders: ['4'], versionsStable: ['1.20.1']})).toEqual({
            payload: {gameVersions: ['1.20.1'], modLoaders: [4]}, post: {loaders: [], versions: []},
        });
        expect(buildCurseforgeFilter({loaders: ['4'], categories: ['409']})).toEqual({
            payload: {categoryIds: [409]}, post: {loaders: [4], versions: []},
        });
        const many: string[] = ['1.1', '1.2', '1.3', '1.4', '1.5'];
        const filter = buildCurseforgeFilter({versionsStable: many});
        expect((filter.payload.gameVersions as string[]).length).toBe(4);
        expect(filter.post.versions).toEqual(many);
    });

    it('filters the answer here', () => {
        const projects = [
            {id: 1, modLoaders: [4], gameVersions: ['1.20.1']}, {id: 2, modLoaders: [1], gameVersions: ['1.19']},
        ] as never[];
        expect(applyPostFilter(projects, {loaders: [4], versions: []}).length).toBe(1);
        expect(applyPostFilter(projects, {loaders: [], versions: ['1.19']}).length).toBe(1);
        expect(applyPostFilter(projects, {loaders: [], versions: []}).length).toBe(2);
    });

    it('maps sorts and hits', () => {
        expect(curseforgeSortField('relevance', true)).toBe(1);
        expect(curseforgeSortField('relevance', false)).toBe(2);
        expect(curseforgeSortField('downloads', false)).toBe(6);
        const mapped: SearchHit = mapCurseforgeHit({
            id: 7, name: 'JEI', slug: 'jei', summary: 's', downloadCount: 9, dateCreated: 'c', dateModified: 'm',
            websiteUrl: 'https://www.curseforge.com/minecraft/mc-mods/jei', logo: {thumbnailUrl: 't', url: 'u'}, authors: ['mezz'], gameVersions: [], modLoaders: [],
        });
        expect(mapped.iconUrl).toBe('t');
        expect(mapped.sources[0].projectId).toBe('7');
    });
});

describe('searchParams', () => {
    it('starts with modpacks if the link names no category', () => {
        expect(parseSearchParams('')).toEqual({kind: 'modpack', query: null, sort: null, tags: []});
        expect(parseSearchParams('?category=nonsense').kind).toBe('modpack');
    });

    it('reads category, query, order and tags', () => {
        expect(parseSearchParams('?category=Shaders&query=complementary%20reimagined&order=Downloads&tags=Fabric, 1.20.1,,magic')).toEqual({
            kind: 'shader', query: 'complementary reimagined', sort: 'downloads', tags: ['fabric', '1.20.1', 'magic'],
        });
        expect(parseSearchParams('?category=mod&order=weird').sort).toBeNull();
    });

    it('finds the cards of the tags and ignores unknown ones', () => {
        const groups: FilterGroup[] = [
            {id: 'versionsStable', title: 'S', options: [{key: '1.20.1', label: '1.20.1', values: {}}]},
            {id: 'loaders', title: 'L', options: [{key: 'fabric', label: 'Fabric', values: {}}]},
            {id: 'categories', title: 'C', options: [{key: 'adventure', label: 'Adventure', values: {}}]},
        ];
        expect(selectionFromTags(groups, ['fabric', '1.20.1', 'Adventure and RPG', 'unknown', 'fabric'])).toEqual({
            loaders: ['fabric'], versionsStable: ['1.20.1'], categories: ['adventure'],
        });
    });
});

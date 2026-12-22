import {describe, expect, it} from 'vitest';
import {buildNexGroups, isNexAddress, searchNexIndex, type NexIndex, type NexIndexEntry} from './nexSearchService';
import {mapNexProject, mapNexVersions} from './resourceDetails';
import type {SourceQuery} from './searchService';

const entry = (id: string, extra: Partial<NexIndexEntry> = {}): NexIndexEntry => ({
    id, slug: id, title: id, summary: '', owner: 'Zyneon', type: 'MOD_PACK', project: `projects/${id}.json`,
    gameVersions: ['26.4'], modLoaders: ['FABRIC'], environment: 'CLIENT_ONLY', hidden: false, updated: '2026-01-01', ...extra,
});

const index: NexIndex = {
    formatVersion: 2, id: 'nex', title: 'NEX', resources: [
        entry('essentialplus', {title: 'Essential+', summary: 'FPS and features', updated: '2026-03-01'}),
        entry('exploration', {title: 'Essential+ Exploration', gameVersions: ['26.3'], modLoaders: ['NEOFORGE']}),
        entry('secret', {title: 'Secret Pack', hidden: true}),
        entry('a-mod', {title: 'A Mod', type: 'MOD'}),
    ],
};

const query = (text: string, extra: Partial<SourceQuery> = {}): SourceQuery => ({
    kind: 'modpack', text, sort: 'relevance', groups: buildNexGroups(index, 'modpack'), selection: {}, offset: 0, limit: 20, ...extra,
});

describe('nex search', () => {
    it('finds hidden projects only by their exact address', () => {
        expect(isNexAddress(index, index.resources[2], 'nex/secret')).toBe(true);
        expect(isNexAddress(index, index.resources[2], 'NEX/secret')).toBe(false);
        expect(isNexAddress(index, index.resources[2], 'nex/Secret')).toBe(false);
        expect(searchNexIndex(index, query('secret')).hits).toHaveLength(0);
        expect(searchNexIndex(index, query('')).hits.map((hit) => hit.key)).toEqual(['nex:essentialplus', 'nex:exploration']);
        expect(searchNexIndex(index, query('nex/secret')).hits.map((hit) => hit.key)).toEqual(['nex:secret']);
    });

    it('filters by text, loader and version and pages the results', () => {
        expect(searchNexIndex(index, query('explor')).hits.map((hit) => hit.key)).toEqual(['nex:exploration']);
        expect(searchNexIndex(index, query('', {selection: {loaders: ['neoforge']}})).hits.map((hit) => hit.key)).toEqual(['nex:exploration']);
        expect(searchNexIndex(index, query('', {selection: {versionsStable: ['26.4']}})).hits.map((hit) => hit.key)).toEqual(['nex:essentialplus']);
        expect(searchNexIndex(index, query('', {selection: {categories: ['magic']}})).hits).toHaveLength(0);
        const first = searchNexIndex(index, query('', {limit: 1}));
        expect(first.hasMore).toBe(true);
        expect(searchNexIndex(index, query('', {limit: 1, offset: first.nextOffset})).hits.map((hit) => hit.key)).toEqual(['nex:exploration']);
    });

    it('builds the cards of the visible projects of a kind', () => {
        const groups = buildNexGroups(index, 'modpack');
        expect(groups.find((g) => g.id === 'loaders')?.options.map((o) => o.key)).toEqual(['fabric', 'neoforge']);
        expect(groups.find((g) => g.id === 'versionsStable')?.options.map((o) => o.key)).toEqual(['26.4', '26.3']);
        expect(groups.find((g) => g.id === 'environments')?.options.map((o) => o.key)).toEqual(['client']);
    });

    it('maps project files to details and versions', () => {
        const project = {
            id: 'essentialplus', title: 'Essential+', owner: 'Zyneon', contributors: ['Apex', 'Zyneon'], style: {iconUrl: 'https://x/i.webp', backgroundUrl: 'https://x/b.webp'},
            versions: [{id: '2.7.0-26.4.1-fabric', version: '2.7.0', published: '2026-02-01', gameVersions: ['26.4.1'], modLoaders: ['FABRIC']}],
            betaVersions: [{id: '2.8.0-26.5-fabric', version: '2.8.0', published: '2026-03-01', gameVersions: ['26.5'], modLoaders: ['FABRIC']}],
        };
        const details = mapNexProject(project);
        expect(details.authors).toEqual(['Zyneon', 'Apex']);
        expect(details.iconUrl).toBe('https://x/i.webp');
        expect(details.gallery.map((p) => p.url)).toEqual(['https://x/b.webp']);
        expect(details.loaders).toEqual(['Fabric']);
        expect(mapNexVersions(project).map((v) => [v.id, v.type])).toEqual([['2.8.0-26.5-fabric', 'beta'], ['2.7.0-26.4.1-fabric', 'release']]);
    });
});

import {describe, expect, it, vi} from 'vitest';
import {effectScope, ref} from 'vue';
import type {SearchHit, SourceId} from './searchResult';
import type {SearchSource, SourcePage, SourceQuery} from './searchService';

const stubs = vi.hoisted(() => {
    const store = new Map<string, string>();
    const globals = globalThis as Record<string, unknown>;
    globals.localStorage = {
        getItem: (key: string) => store.get(key) ?? null,
        setItem: (key: string, value: string) => void store.set(key, value),
        removeItem: (key: string) => void store.delete(key),
    };
    globals.location = {search: ''};
    globals.window ??= globalThis;
    return {sources: [] as SearchSource[]};
});

vi.mock('./sources', () => ({SEARCH_SOURCES: stubs.sources}));

const {PAGE_HITS, useSearch} = await import('./useSearch');

/** A request a fake source got. */
interface Asked {
    source: SourceId;
    offset: number;
    limit: number;
}

/**
 * @param id    the source
 * @param total how many projects it has
 * @param asked where its requests are written to
 * @param delay how long an answer takes per offset, in milliseconds
 * @returns a source that pages through numbered projects and tells its total
 */
const fakeSource = (id: SourceId, total: number, asked: Asked[], delay: (offset: number) => number = () => 0): SearchSource => ({
    id, name: id, color: '#000', textColor: '#fff',
    supports: () => true,
    loadFilters: async () => [],
    search: async (query: SourceQuery): Promise<SourcePage> => {
        asked.push({source: id, offset: query.offset, limit: query.limit});
        await new Promise((resolve) => setTimeout(resolve, delay(query.offset)));
        const end = Math.min(total, query.offset + query.limit);
        const hits: SearchHit[] = [];
        for (let i = query.offset; i < end; i++) {
            hits.push({key: `${id}:${i}`, title: `${id} project ${i}`, slug: `${id}-${i}`, authors: [`${id}-author-${i}`], summary: '',
                iconUrl: null, downloads: 0, updated: '', created: '', sources: [{id, projectId: `${id}-${i}`, url: ''}]});
        }
        return {hits, nextOffset: end, hasMore: end < total, total};
    },
});

/**
 * @param sources the sources of the search
 * @returns a started search in pages, once its first page is there
 */
const start = async (...sources: SearchSource[]) => {
    stubs.sources.splice(0, stubs.sources.length, ...sources);
    const scope = effectScope();
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined);
    const state = scope.run(() => useSearch(ref('pages')))!;
    warn.mockRestore();
    state.activate();
    await vi.waitFor(() => expect(state.pageHits.value.length).toBeGreaterThan(0));
    return state;
};

/** @param hits the hits of a page @returns their keys */
const keys = (hits: SearchHit[]): string[] => hits.map((hit) => hit.key).sort();

describe('useSearch in pages', () => {
    it('shares a page between the sources and pages each one by its share', async () => {
        const asked: Asked[] = [];
        const state = await start(fakeSource('modrinth', 30, asked), fakeSource('curseforge', 5, asked));
        const share = PAGE_HITS / 2;
        expect(state.pageHits.value).toHaveLength(share + 5);
        expect(state.pageTotal.value).toBe(Math.ceil(30 / share));

        asked.length = 0;
        await state.loadPage(3);
        expect(asked).toEqual([{source: 'modrinth', offset: 2 * share, limit: 30 - 2 * share}]);
        expect(state.pageNumber.value).toBe(3);
        expect(keys(state.pageHits.value)).toEqual(Array.from({length: 30 - 2 * share}, (_, i) => `modrinth:${2 * share + i}`).sort());
    });

    it('gives the whole page to the source that is left when another one fails', async () => {
        const asked: Asked[] = [];
        const broken: SearchSource = {...fakeSource('curseforge', 50, asked), search: async () => { throw new Error('offline'); }};
        const state = await start(fakeSource('modrinth', 100, asked), broken);
        expect(state.errors.curseforge).toBe('offline');
        expect(state.pageHits.value).toHaveLength(PAGE_HITS);
        expect(state.pageTotal.value).toBe(Math.ceil(100 / PAGE_HITS));
        await state.loadPage(2);
        expect(state.pageHits.value[0].key.startsWith('modrinth:')).toBe(true);
        expect(state.loading.value).toBe(false);
    });

    it('drops the late answer of a page that was left already', async () => {
        const asked: Asked[] = [];
        const state = await start(fakeSource('modrinth', 200, asked, (offset) => offset === PAGE_HITS ? 80 : 0));
        const slow = state.loadPage(2);
        await state.loadPage(3);
        await slow;
        expect(state.pageNumber.value).toBe(3);
        expect(state.pageHits.value[0].key).toBe(`modrinth:${2 * PAGE_HITS}`);
        expect(state.loading.value).toBe(false);
    });

    it('ignores pages behind the last one', async () => {
        const asked: Asked[] = [];
        const state = await start(fakeSource('modrinth', 30, asked));
        expect(state.pageTotal.value).toBe(2);
        asked.length = 0;
        await state.loadPage(3);
        await state.loadPage(0);
        expect(asked).toEqual([]);
        expect(state.pageNumber.value).toBe(1);
    });
});

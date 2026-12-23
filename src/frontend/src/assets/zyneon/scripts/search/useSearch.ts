import {computed, onBeforeUnmount, reactive, ref, watch, type ComputedRef, type Ref} from 'vue';
import {interleave, mergeGroups, mergeHits, pruneSelection} from './searchMerge';
import type {FilterGroup, ProjectKind, SearchHit, Selection, SortKey, SourceId} from './searchResult';
import type {SearchSource, SourcePage} from './searchService';
import {parseSearchParams, selectionFromTags, type SearchParams} from './searchParams';
import {SEARCH_SOURCES} from './sources';
import {SORT_KEY, storedSort, storedSources, storeSources, type PagingMode} from './searchSettings';

/** How long after the last key the search starts. */
const DEBOUNCE = 700;

/** How many results are loaded from each source at once. */
const PAGE_SIZE = 24;

/** How many results a page shows at most when the results are shown in pages. */
export const PAGE_HITS = 24;

/** The cards of the sources, kept per source and kind so switching back is instant. */
const filterCache = new Map<string, Promise<FilterGroup[]>>();

/**
 * @param source a source
 * @param kind a kind of project
 * @returns the cards of the source, loaded only once; a failure isn't kept
 */
const loadFilters = (source: SearchSource, kind: ProjectKind): Promise<FilterGroup[]> => {
    const key = `${source.id}:${kind}`;
    let cached: Promise<FilterGroup[]> | undefined = filterCache.get(key);
    if (!cached) {
        cached = source.loadFilters(kind).catch((reason: unknown) => {
            filterCache.delete(key);
            throw reason;
        });
        filterCache.set(key, cached);
    }
    return cached;
};

/**
 * @param error what a source failed with
 * @returns a short text for the page
 */
const describe = (error: unknown): string => error instanceof Error ? error.message : String(error);

/** What `useSearch` gives to the page. */
export interface SearchState {
    kind: Ref<ProjectKind>;
    query: Ref<string>;
    sort: Ref<SortKey>;
    enabled: Partial<Record<SourceId, boolean>>;
    groups: Ref<FilterGroup[]>;
    selection: Ref<Selection>;
    hits: Ref<SearchHit[]>;
    loading: Ref<boolean>;
    loadingFilters: Ref<boolean>;
    hasMore: ComputedRef<boolean>;
    errors: Partial<Record<SourceId, string | null>>;
    activeSources: ComputedRef<SearchSource[]>;
    activate: () => void;
    applyPreset: (preset: SearchParams) => void;
    setEnabled: (id: SourceId, value: boolean) => void;
    toggleOption: (groupId: string, key: string) => void;
    clearSelection: () => void;
    searchNow: () => void;
    loadMore: () => Promise<void>;
    /** The results of the shown page while the results are shown in pages. */
    pageHits: Ref<SearchHit[]>;
    /** The shown page, counted from 1. */
    pageNumber: Ref<number>;
    /** How many pages the query has in all. */
    pageTotal: Ref<number>;
    /** Loads and shows a page, counted from 1. */
    loadPage: (number: number) => Promise<void>;
}

/**
 * The state of one search: kind, text, sort, the sources that are switched on, the cards of filters of them, what is
 * selected and the merged results. Nothing is loaded before `activate` is called.
 * <p>
 * Results come endlessly (`hits`, `loadMore`) or in pages (`pageHits`, `loadPage`). A page takes the same share of
 * every source that has results, `(page - 1) * share` from the start, so any page can be loaded directly and the
 * number of pages is known from the totals of the sources.
 *
 * @param pagingMode endless scrolling or pages
 * @returns the state and its actions
 */
export const useSearch = (pagingMode: Ref<PagingMode> = ref<PagingMode>('scroll')): SearchState => {
    const preset = parseSearchParams(location.search);
    const kind = ref<ProjectKind>(preset.kind);
    const query = ref(preset.query ?? '');
    const sort = ref<SortKey>(preset.sort ?? storedSort());
    const enabled = reactive<Partial<Record<SourceId, boolean>>>(storedSources());
    const groups = ref<FilterGroup[]>([]);
    const selection = ref<Selection>({});
    const hits = ref<SearchHit[]>([]);
    const loading = ref(false);
    const loadingFilters = ref(false);
    const errors = reactive<Partial<Record<SourceId, string | null>>>({});
    const paging = reactive<Partial<Record<SourceId, { offset: number; hasMore: boolean }>>>({});
    const page = (id: SourceId): { offset: number; hasMore: boolean } => {
        let entry = paging[id];
        if (!entry) {
            paging[id] = {offset: 0, hasMore: false};
            entry = paging[id]!;
        }
        return entry;
    };

    const pageHits = ref<SearchHit[]>([]);
    const pageNumber = ref(1);
    const pageTotal = ref(1);
    /** The sources that have results for the query and how many each one has, from the first page. */
    let pageSources: { source: SearchSource; total: number }[] = [];
    /** How many results each source gives to a page. */
    let pageShare: number = PAGE_HITS;

    let activated = false;
    let generation = 0;
    let filterGeneration = 0;
    let timer: number | undefined;
    let pendingTags: string[] = preset.tags;

    const activeSources: ComputedRef<SearchSource[]> = computed(() =>
        SEARCH_SOURCES.filter((source: SearchSource) => enabled[source.id] !== false && source.supports(kind.value)));
    const hasMore: ComputedRef<boolean> = computed(() => activeSources.value.some((source: SearchSource) => paging[source.id]?.hasMore === true));

    /** Loads the next page of every source that has one and adds it to the hits. */
    const fetchPage = async (current: number): Promise<void> => {
        const sources: SearchSource[] = activeSources.value.filter((source: SearchSource) => paging[source.id]?.hasMore === true);
        if (sources.length === 0) {
            return;
        }
        loading.value = true;
        const sortKey: SortKey = sort.value;
        const settled: PromiseSettledResult<SourcePage>[] = await Promise.allSettled(sources.map((source: SearchSource) =>
            source.search({
                kind: kind.value,
                text: query.value,
                sort: sortKey,
                groups: groups.value,
                selection: selection.value,
                offset: page(source.id).offset,
                limit: PAGE_SIZE,
            })));
        if (current !== generation) {
            return;
        }
        const pages: SearchHit[][] = [];
        settled.forEach((result: PromiseSettledResult<SourcePage>, index: number) => {
            const id: SourceId = sources[index].id;
            if (result.status === 'fulfilled') {
                errors[id] = null;
                page(id).offset = result.value.nextOffset;
                page(id).hasMore = result.value.hasMore;
                pages.push(result.value.hits);
            } else {
                errors[id] = describe(result.reason);
                page(id).hasMore = false;
            }
        });
        hits.value = mergeHits(hits.value, sorted(pages, sortKey));
        loading.value = false;
    };

    /**
     * @param pages the hits of the sources
     * @param sortKey the sort
     * @returns the hits mixed and, unless sorted by relevance, sorted
     */
    const sorted = (pages: SearchHit[][], sortKey: SortKey): SearchHit[] => {
        const batch: SearchHit[] = interleave(pages);
        if (sortKey === 'relevance') {
            return batch;
        }
        const field: 'downloads' | 'updated' | 'created' = sortKey === 'downloads' ? 'downloads' : sortKey === 'updated' ? 'updated' : 'created';
        return batch.sort((a: SearchHit, b: SearchHit) => field === 'downloads' ? b.downloads - a.downloads : b[field].localeCompare(a[field]));
    };

    /**
     * Loads a page. The first page asks every active source and learns how many results each one has; the share of a
     * source per page follows from how many sources have results. Later pages ask only those sources for their share.
     *
     * @param number the page, counted from 1
     * @param current the generation of the search, a late answer of an older one is dropped
     */
    const fetchNumberedPage = async (number: number, current: number): Promise<void> => {
        const sortKey: SortKey = sort.value;
        const first: boolean = number === 1;
        const offset: number = first ? 0 : (number - 1) * pageShare;
        const reaching: { source: SearchSource; total: number }[] = first
            ? activeSources.value.map((source: SearchSource) => ({source, total: Number.MAX_SAFE_INTEGER}))
            : pageSources.filter((entry) => offset < entry.total);
        const sources: SearchSource[] = reaching.map((entry) => entry.source);
        if (sources.length === 0) {
            pageHits.value = [];
            pageTotal.value = 1;
            pageNumber.value = 1;
            return;
        }
        loading.value = true;
        const limit: number = first ? PAGE_HITS : pageShare;
        const settled: PromiseSettledResult<SourcePage>[] = await Promise.allSettled(reaching.map((entry) =>
            entry.source.search({kind: kind.value, text: query.value, sort: sortKey, groups: groups.value, selection: selection.value, offset, limit: Math.min(limit, entry.total - offset)})));
        if (current !== generation) {
            return;
        }
        const pages: SearchHit[][] = [];
        const found: { source: SearchSource; total: number }[] = [];
        settled.forEach((result: PromiseSettledResult<SourcePage>, index: number) => {
            const source: SearchSource = sources[index];
            if (result.status === 'fulfilled') {
                errors[source.id] = null;
                const total: number = result.value.total ?? (result.value.hasMore ? result.value.nextOffset + limit : offset + result.value.hits.length);
                if (total > 0) found.push({source, total});
                pages.push(result.value.hits);
            } else {
                errors[source.id] = describe(result.reason);
                pages.push([]);
            }
        });
        for (const entry of pageSources) {
            if (!sources.includes(entry.source)) errors[entry.source.id] = null;
        }
        if (first) {
            pageSources = found;
            pageShare = Math.max(1, Math.ceil(PAGE_HITS / Math.max(1, found.length)));
        }
        const share: number = pageShare;
        const own: SearchHit[][] = first ? pages.map((list: SearchHit[]) => list.slice(0, share)) : pages;
        pageHits.value = mergeHits([], sorted(own, sortKey));
        pageNumber.value = number;
        pageTotal.value = Math.max(1, ...pageSources.map((entry) => Math.ceil(entry.total / share)));
        loading.value = false;
    };

    const loadPage = async (number: number): Promise<void> => {
        if (!activated || number < 1 || (number > pageTotal.value && number !== 1)) {
            return;
        }
        await fetchNumberedPage(number, ++generation);
    };

    /** Starts the search over with the current text, sort and selection. */
    const reload = async (): Promise<void> => {
        if (!activated) {
            return;
        }
        window.clearTimeout(timer);
        const current: number = ++generation;
        hits.value = [];
        pageHits.value = [];
        pageTotal.value = 1;
        pageNumber.value = 1;
        loading.value = false;
        if (pagingMode.value === 'pages') {
            await fetchNumberedPage(1, current);
            return;
        }
        for (const source of SEARCH_SOURCES) {
            page(source.id).offset = 0;
            page(source.id).hasMore = activeSources.value.includes(source);
            errors[source.id] = null;
        }
        await fetchPage(current);
    };

    /** Loads the cards of the active sources for the kind and then starts the search over. */
    const rebuild = async (): Promise<void> => {
        if (!activated) {
            return;
        }
        const current: number = ++filterGeneration;
        const wanted: ProjectKind = kind.value;
        loadingFilters.value = true;
        const sources: SearchSource[] = activeSources.value;
        const settled: PromiseSettledResult<FilterGroup[]>[] = await Promise.allSettled(sources.map((source: SearchSource) => loadFilters(source, wanted)));
        if (current !== filterGeneration) {
            return;
        }
        const lists: FilterGroup[][] = [];
        settled.forEach((result: PromiseSettledResult<FilterGroup[]>, index: number) => {
            if (result.status === 'fulfilled') {
                lists.push(result.value);
            } else {
                errors[sources[index].id] = describe(result.reason);
            }
        });
        groups.value = mergeGroups(lists);
        if (pendingTags.length > 0) {
            selection.value = selectionFromTags(groups.value, pendingTags);
            pendingTags = [];
        }
        selection.value = pruneSelection(selection.value, groups.value);
        loadingFilters.value = false;
        await reload();
    };

    const activate = (): void => {
        if (activated) {
            return;
        }
        activated = true;
        void rebuild();
    };

    /**
     * Applies what a link presets while the search is already shown: kind, text, sort and options.
     *
     * @param next the preset
     */
    const applyPreset = (next: SearchParams): void => {
        pendingTags = next.tags;
        query.value = next.query ?? '';
        if (next.sort) sort.value = next.sort;
        if (kind.value !== next.kind) {
            kind.value = next.kind;
            return;
        }
        if (pendingTags.length > 0 && groups.value.length > 0) {
            selection.value = selectionFromTags(groups.value, pendingTags);
            pendingTags = [];
        }
    };

    const setEnabled = (id: SourceId, value: boolean): void => {
        enabled[id] = value;
        storeSources(enabled);
    };

    const toggleOption = (groupId: string, key: string): void => {
        const current: string[] = selection.value[groupId] ?? [];
        const next: string[] = current.includes(key) ? current.filter((k: string) => k !== key) : [...current, key];
        const copy: Selection = {...selection.value};
        if (next.length === 0) {
            delete copy[groupId];
        } else {
            copy[groupId] = next;
        }
        selection.value = copy;
    };

    const clearSelection = (): void => {
        selection.value = {};
    };

    const searchNow = (): void => {
        void reload();
    };

    const loadMore = async (): Promise<void> => {
        if (!activated || loading.value || !hasMore.value) {
            return;
        }
        await fetchPage(generation);
    };

    watch(kind, () => {
        selection.value = {};
        void rebuild();
    });
    watch(() => SEARCH_SOURCES.map((source: SearchSource) => `${source.id}:${enabled[source.id] !== false}`).join(), () => void rebuild());
    watch(selection, () => void reload());
    watch(pagingMode, () => void reload());
    watch(sort, (value: SortKey) => {
        localStorage.setItem(SORT_KEY, value);
        void reload();
    });
    watch(query, () => {
        window.clearTimeout(timer);
        timer = window.setTimeout(() => void reload(), DEBOUNCE);
    });
    onBeforeUnmount(() => {
        window.clearTimeout(timer);
        generation++;
        filterGeneration++;
    });

    return {
        kind, query, sort, enabled, groups, selection, hits, loading, loadingFilters, hasMore, errors, activeSources,
        activate, applyPreset, setEnabled, toggleOption, clearSelection, searchNow, loadMore,
        pageHits, pageNumber, pageTotal, loadPage,
    };
};

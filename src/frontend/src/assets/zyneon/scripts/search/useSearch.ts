import {computed, onBeforeUnmount, reactive, ref, watch, type ComputedRef, type Ref} from 'vue';
import {interleave, mergeGroups, mergeHits, pruneSelection} from './searchMerge';
import type {FilterGroup, ProjectKind, SearchHit, Selection, SortKey, SourceId} from './searchResult';
import type {SearchSource, SourcePage} from './searchService';
import {parseSearchParams, selectionFromTags} from './searchParams';
import {SEARCH_SOURCES} from './sources';

/** Where the choice of the sources is stored. */
const SOURCES_KEY = 'nexapp.neo.settings.search.sources';

/** Where the sort is stored. */
const SORT_KEY = 'nexapp.neo.settings.search.sort';

/** How long after the last key the search starts. */
const DEBOUNCE = 400;

/** How many results are loaded from each source at once. */
const PAGE_SIZE = 24;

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
 * @returns which sources are switched on, everything on if nothing (valid) was stored
 */
const loadEnabled = (): Record<SourceId, boolean> => {
    const enabled: Record<SourceId, boolean> = {curseforge: true, modrinth: true};
    try {
        const stored: unknown = JSON.parse(localStorage.getItem(SOURCES_KEY) ?? 'null');
        if (stored && typeof stored === 'object') {
            for (const id of Object.keys(enabled) as SourceId[]) {
                const value: unknown = (stored as Record<string, unknown>)[id];
                if (typeof value === 'boolean') {
                    enabled[id] = value;
                }
            }
        }
    } catch {
        return enabled;
    }
    return enabled;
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
    enabled: Record<SourceId, boolean>;
    groups: Ref<FilterGroup[]>;
    selection: Ref<Selection>;
    hits: Ref<SearchHit[]>;
    loading: Ref<boolean>;
    loadingFilters: Ref<boolean>;
    hasMore: ComputedRef<boolean>;
    errors: Record<SourceId, string | null>;
    activeSources: ComputedRef<SearchSource[]>;
    activate: () => void;
    setEnabled: (id: SourceId, value: boolean) => void;
    toggleOption: (groupId: string, key: string) => void;
    clearSelection: () => void;
    searchNow: () => void;
    loadMore: () => Promise<void>;
}

/**
 * The state of one search: kind, text, sort, the sources that are switched on, the cards of filters of them, what is
 * selected and the merged results. Nothing is loaded before `activate` is called.
 *
 * @returns the state and its actions
 */
export const useSearch = (): SearchState => {
    const preset = parseSearchParams(location.search);
    const kind = ref<ProjectKind>(preset.kind);
    const query = ref(preset.query ?? '');
    const storedSort: string | null = localStorage.getItem(SORT_KEY);
    const sort = ref<SortKey>(preset.sort ?? (storedSort === 'downloads' || storedSort === 'updated' || storedSort === 'newest' ? storedSort : 'relevance'));
    const enabled = reactive<Record<SourceId, boolean>>(loadEnabled());
    const groups = ref<FilterGroup[]>([]);
    const selection = ref<Selection>({});
    const hits = ref<SearchHit[]>([]);
    const loading = ref(false);
    const loadingFilters = ref(false);
    const errors = reactive<Record<SourceId, string | null>>({curseforge: null, modrinth: null});
    const paging = reactive<Record<SourceId, { offset: number; hasMore: boolean }>>({
        curseforge: {offset: 0, hasMore: false},
        modrinth: {offset: 0, hasMore: false},
    });

    let activated = false;
    let generation = 0;
    let filterGeneration = 0;
    let timer: number | undefined;
    let pendingTags: string[] = preset.tags;

    const activeSources: ComputedRef<SearchSource[]> = computed(() =>
        SEARCH_SOURCES.filter((source: SearchSource) => enabled[source.id] && source.supports(kind.value)));
    const hasMore: ComputedRef<boolean> = computed(() => activeSources.value.some((source: SearchSource) => paging[source.id].hasMore));

    /** Loads the next page of every source that has one and adds it to the hits. */
    const fetchPage = async (current: number): Promise<void> => {
        const sources: SearchSource[] = activeSources.value.filter((source: SearchSource) => paging[source.id].hasMore);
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
                offset: paging[source.id].offset,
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
                paging[id].offset = result.value.nextOffset;
                paging[id].hasMore = result.value.hasMore;
                pages.push(result.value.hits);
            } else {
                errors[id] = describe(result.reason);
                paging[id].hasMore = false;
            }
        });
        let batch: SearchHit[] = interleave(pages);
        if (sortKey !== 'relevance') {
            const field: 'downloads' | 'updated' | 'created' = sortKey === 'downloads' ? 'downloads' : sortKey === 'updated' ? 'updated' : 'created';
            batch = batch.sort((a: SearchHit, b: SearchHit) => field === 'downloads' ? b.downloads - a.downloads : b[field].localeCompare(a[field]));
        }
        hits.value = mergeHits(hits.value, batch);
        loading.value = false;
    };

    /** Starts the search over with the current text, sort and selection. */
    const reload = async (): Promise<void> => {
        if (!activated) {
            return;
        }
        window.clearTimeout(timer);
        const current: number = ++generation;
        hits.value = [];
        loading.value = false;
        for (const source of SEARCH_SOURCES) {
            paging[source.id].offset = 0;
            paging[source.id].hasMore = activeSources.value.includes(source);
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

    const setEnabled = (id: SourceId, value: boolean): void => {
        enabled[id] = value;
        localStorage.setItem(SOURCES_KEY, JSON.stringify(enabled));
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
    watch(() => SEARCH_SOURCES.map((source: SearchSource) => enabled[source.id]).join(), () => void rebuild());
    watch(selection, () => void reload());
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
        activate, setEnabled, toggleOption, clearSelection, searchNow, loadMore,
    };
};

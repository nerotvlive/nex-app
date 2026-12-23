import {PROJECT_KINDS, SORT_KEYS, type ProjectKind, type SortKey, type SourceId} from './searchResult';

/** Where the choice of the sources is stored. */
export const SOURCES_KEY = 'nexapp.neo.settings.search.sources';

/** Where the sort is stored. */
export const SORT_KEY = 'nexapp.neo.settings.search.sort';

/** Where the layout of the results (list or grid) is stored. */
export const VIEW_KEY = 'nexapp.neo.settings.search.viewType';

/** Where the way more results are loaded (endless scrolling or pages) is stored. */
export const PAGING_KEY = 'nexapp.neo.settings.search.paging';

/** Where the category a search starts with is stored, if a link names none. */
export const KIND_KEY = 'nexapp.neo.settings.search.kind';

/** The category a search starts with if neither a link nor the settings name one. */
export const DEFAULT_KIND: ProjectKind = 'modpack';

/** How the results are shown. */
export type ViewType = 'list' | 'grid';

/** How more results are loaded: endlessly while scrolling, or page by page. */
export type PagingMode = 'scroll' | 'pages';

/** The ways more results can be loaded, in the order the settings show them. */
export const PAGING_MODES: readonly PagingMode[] = ['scroll', 'pages'];

/**
 * @param key a key of the local storage
 * @returns its value, `null` if it is missing or there is no storage
 */
const read = (key: string): string | null => {
    try {
        return globalThis.localStorage?.getItem(key) ?? null;
    } catch {
        return null;
    }
};

/**
 * @param value a stored or linked value
 * @returns the layout it names, `null` if it names none
 */
export const parseViewType = (value: string | null): ViewType | null => value === 'grid' || value === 'list' ? value : null;

/**
 * @returns the category a search starts with if a link names none
 */
export const storedKind = (): ProjectKind => PROJECT_KINDS.find((kind: ProjectKind) => kind === read(KIND_KEY)) ?? DEFAULT_KIND;

/**
 * @returns the sort a search starts with if a link names none
 */
export const storedSort = (): SortKey => SORT_KEYS.find((key: SortKey) => key === read(SORT_KEY)) ?? 'relevance';

/**
 * @returns how more results are loaded, endless scrolling by default
 */
export const storedPaging = (): PagingMode => read(PAGING_KEY) === 'pages' ? 'pages' : 'scroll';

/**
 * @returns the layout of the results
 */
export const storedViewType = (): ViewType => parseViewType(read(VIEW_KEY)) ?? 'list';

/**
 * @returns which sources are switched on; a source that isn't named is on
 */
export const storedSources = (): Partial<Record<SourceId, boolean>> => {
    const enabled: Partial<Record<SourceId, boolean>> = {};
    try {
        const stored: unknown = JSON.parse(read(SOURCES_KEY) ?? 'null');
        if (stored && typeof stored === 'object') {
            for (const [id, value] of Object.entries(stored as Record<string, unknown>)) {
                if (typeof value === 'boolean') {
                    enabled[id as SourceId] = value;
                }
            }
        }
    } catch {
        return enabled;
    }
    return enabled;
};

/**
 * @param enabled which sources are switched on
 */
export const storeSources = (enabled: Partial<Record<SourceId, boolean>>): void => {
    localStorage.setItem(SOURCES_KEY, JSON.stringify(enabled));
};

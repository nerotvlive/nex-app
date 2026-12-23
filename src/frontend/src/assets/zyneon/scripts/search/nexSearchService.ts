import {ipcInvoke} from '../api';
import {loaderLabel, SUPPORTED_LOADERS} from './modrinthSearchService';
import {compareVersions, isReleaseVersion, resolveSelection} from './searchMerge';
import {emptyPage, type SearchSource, type SourcePage, type SourceQuery} from './searchService';
import type {FilterGroup, FilterOption, ProjectKind, SearchHit, Selection, SourceId} from './searchResult';

/** The pictures of a project in a Zyndex 2 index. */
export interface NexStyle {
    iconUrl?: string;
    logoUrl?: string;
    thumbnailUrl?: string;
    backgroundUrl?: string;
}

/** A project as `index.json` of a Zyndex 2 index lists it. */
export interface NexIndexEntry {
    id: string;
    slug?: string;
    title: string;
    summary?: string;
    owner?: string;
    type: string;
    additionalTags?: string[];
    style?: NexStyle;
    environment?: string;
    hidden?: boolean;
    project: string;
    gameVersions?: string[];
    modLoaders?: string[];
    latestVersion?: string;
    updated?: string;
}

/** The `index.json` of a Zyndex 2 index. */
export interface NexIndex {
    formatVersion: number;
    id: string;
    slug?: string;
    title: string;
    owner?: string;
    updated?: string;
    resources: NexIndexEntry[];
}

/** The kinds of projects of the app by the types of Zyndex. */
const KINDS: Record<string, ProjectKind> = {
    MOD_PACK: 'modpack',
    MOD: 'mod',
    RESOURCE_PACK: 'resourcepack',
    SHADER_PACK: 'shader',
    WORLD: 'world',
};

/** The kinds NEX projects can be installed as for now. */
const INSTALLABLE: readonly ProjectKind[] = ['modpack'];

/**
 * @param entry a project of the index
 * @returns its kind, `null` for types the app doesn't know
 */
export const nexKind = (entry: Pick<NexIndexEntry, 'type'>): ProjectKind | null => KINDS[entry.type] ?? null;

/**
 * @param environment the environment as Zyndex writes it
 * @returns the sides the project runs on
 */
const sides = (environment: string | undefined): string[] => {
    if (environment === 'CLIENT_ONLY') {
        return ['client'];
    }
    if (environment === 'SERVER_ONLY') {
        return ['server'];
    }
    return ['client', 'server'];
};

/**
 * Builds the cards of the projects of one kind in the index: loaders, sides and Minecraft versions.
 *
 * @param index the index
 * @param kind the kind of project
 * @param source the source the index belongs to
 * @returns the cards, without empty ones
 */
export const buildNexGroups = (index: NexIndex, kind: ProjectKind, source: SourceId = 'nex'): FilterGroup[] => {
    const entries: NexIndexEntry[] = index.resources.filter((entry: NexIndexEntry) => nexKind(entry) === kind && !entry.hidden);
    const loaders = new Set<string>();
    const environments = new Set<string>();
    const versions = new Set<string>();
    for (const entry of entries) {
        (entry.modLoaders ?? []).forEach((loader: string) => loaders.add(loader.toLowerCase()));
        sides(entry.environment).forEach((side: string) => environments.add(side));
        (entry.gameVersions ?? []).forEach((version: string) => versions.add(version));
    }
    const groups: FilterGroup[] = [];
    const loaderOptions: FilterOption[] = SUPPORTED_LOADERS.filter((loader: string) => loaders.has(loader))
        .map((loader: string): FilterOption => ({key: loader, label: loaderLabel(loader), values: {[source]: loader}}));
    if (loaderOptions.length > 0) {
        groups.push({id: 'loaders', title: 'Loaders', options: loaderOptions});
    }
    if (environments.size > 0) {
        groups.push({id: 'environments', title: 'Environment', options: ['client', 'server'].filter((side: string) => environments.has(side))
                .map((side: string): FilterOption => ({key: side, label: side === 'client' ? 'Client' : 'Server', values: {[source]: side}}))});
    }
    const sorted: string[] = [...versions].sort((a: string, b: string) => compareVersions(b, a));
    const stable: FilterOption[] = sorted.filter(isReleaseVersion).map((v: string): FilterOption => ({key: v, label: v, values: {[source]: v}}));
    const unstable: FilterOption[] = sorted.filter((v: string) => !isReleaseVersion(v)).map((v: string): FilterOption => ({key: v, label: v, values: {[source]: v}}));
    if (stable.length > 0) {
        groups.push({id: 'versionsStable', title: 'Game versions', options: stable});
    }
    if (unstable.length > 0) {
        groups.push({id: 'versionsUnstable', title: 'Unstable versions', options: unstable});
    }
    return groups;
};

/**
 * @param index the index
 * @param entry a project of the index
 * @param text what the user typed
 * @returns `true` if the text is the address of the project: the id or slug of the index, a slash and the id or slug of
 * the project, with the exact case; hidden projects are only found this way
 */
export const isNexAddress = (index: Pick<NexIndex, 'id' | 'slug'>, entry: Pick<NexIndexEntry, 'id' | 'slug'>, text: string): boolean => {
    const slash: number = text.indexOf('/');
    if (slash < 0) {
        return false;
    }
    const indexName: string = text.substring(0, slash);
    const projectName: string = text.substring(slash + 1);
    return (indexName === index.id || (!!index.slug && indexName === index.slug))
        && (projectName === entry.id || (!!entry.slug && projectName === entry.slug));
};

/**
 * @param entry a project of the index
 * @param words the words the user typed, in lower case
 * @returns how well the project matches, 0 if it doesn't
 */
const score = (entry: NexIndexEntry, words: string[]): number => {
    let total = 0;
    const title: string = entry.title.toLowerCase();
    const rest: string = [entry.summary ?? '', entry.slug ?? '', entry.id, entry.owner ?? '', ...(entry.additionalTags ?? [])].join(' ').toLowerCase();
    for (const word of words) {
        if (title.includes(word)) {
            total += title.startsWith(word) ? 3 : 2;
        } else if (rest.includes(word)) {
            total += 1;
        } else {
            return 0;
        }
    }
    return total;
};

/**
 * @param entry a project of the index
 * @param values the chosen filters, see `resolveSelection`
 * @returns `true` if the project fits every card
 */
const fits = (entry: NexIndexEntry, values: Selection): boolean => {
    for (const [id, list] of Object.entries(values)) {
        if (id === 'versionsStable' || id === 'versionsUnstable') {
            continue;
        }
        if (id === 'loaders' && !(entry.modLoaders ?? []).some((loader: string) => list.includes(loader.toLowerCase()))) {
            return false;
        }
        if (id === 'environments' && !sides(entry.environment).some((side: string) => list.includes(side))) {
            return false;
        }
        if (id !== 'loaders' && id !== 'environments') {
            return false;
        }
    }
    const versions: string[] = [...(values.versionsStable ?? []), ...(values.versionsUnstable ?? [])];
    return versions.length === 0 || (entry.gameVersions ?? []).some((version: string) => versions.includes(version));
};

/**
 * Searches the projects of an index.
 *
 * @param index the index
 * @param query the request
 * @param source the source the index belongs to
 * @returns the page
 */
export const searchNexIndex = (index: NexIndex, query: SourceQuery, source: SourceId = 'nex'): SourcePage => {
    const values: Selection | null = resolveSelection(query.groups, query.selection, source);
    if (!values) {
        return emptyPage(query.offset);
    }
    const text: string = query.text.trim();
    const words: string[] = text.toLowerCase().split(/\s+/).filter((word: string) => word !== '');
    const entries = index.resources.map((entry: NexIndexEntry, position: number) => ({entry, position}))
        .filter(({entry}) => nexKind(entry) === query.kind);
    const direct = entries.filter(({entry}) => isNexAddress(index, entry, text));
    const found = entries.filter(({entry}) => !entry.hidden && fits(entry, values))
        .map((item) => ({...item, score: words.length === 0 ? 1 : score(item.entry, words)}))
        .filter((item) => item.score > 0 && !direct.some((d) => d.entry === item.entry));
    found.sort((a, b) => {
        if (query.sort === 'updated' || query.sort === 'newest') {
            return (b.entry.updated ?? '').localeCompare(a.entry.updated ?? '') || a.position - b.position;
        }
        return query.sort === 'relevance' ? b.score - a.score || a.position - b.position : a.position - b.position;
    });
    const all: NexIndexEntry[] = [...direct.map(({entry}) => entry), ...found.map(({entry}) => entry)];
    const page: NexIndexEntry[] = all.slice(query.offset, query.offset + query.limit);
    const nextOffset: number = query.offset + page.length;
    return {hits: page.map((entry: NexIndexEntry) => mapNexHit(entry, source)), nextOffset, hasMore: nextOffset < all.length, total: all.length};
};

/**
 * @param entry a project of the index
 * @param source the source the index belongs to
 * @returns the hit of the search
 */
export const mapNexHit = (entry: NexIndexEntry, source: SourceId = 'nex'): SearchHit => ({
    key: `${source}:${entry.id}`,
    title: entry.title,
    slug: entry.slug ?? entry.id,
    authors: entry.owner ? [entry.owner] : [],
    summary: entry.summary ?? '',
    iconUrl: entry.style?.iconUrl || null,
    downloads: 0,
    updated: entry.updated ?? '',
    created: '',
    sources: [{id: source, projectId: entry.id, url: ''}],
});

/** The indexes while they load or once they were loaded, by source, so the filters and the pages share one request. */
const loadedIndexes = new Map<SourceId, { at: number; index: Promise<NexIndex> }>();

/** How long a loaded index is used again, in milliseconds; the backend keeps its own copy as well. */
const INDEX_TIME: number = 60 * 1000;

/**
 * @param source `nex` or the id of an added index
 * @returns the index, loaded at most once a minute
 */
export const loadNexIndex = (source: SourceId = 'nex'): Promise<NexIndex> => {
    const known = loadedIndexes.get(source);
    if (known && Date.now() - known.at <= INDEX_TIME) {
        return known.index;
    }
    const index: Promise<NexIndex> = ipcInvoke<NexIndex>('nex.index', {source});
    index.catch((): void => {
        if (loadedIndexes.get(source)?.index === index) {
            loadedIndexes.delete(source);
        }
    });
    loadedIndexes.set(source, {at: Date.now(), index});
    return index;
};

/**
 * @param source a source
 * @returns `true` for NEX and the indexes the user added, which are Zyndex 2 indexes
 */
export const isZyndexSource = (source: string): boolean => source === 'nex' || source.startsWith('zyndex-');

/**
 * Creates the search source of a Zyndex 2 index.
 *
 * @param id `nex` or the id of an added index
 * @param name the name the search shows
 * @param color the color of the badge
 * @param textColor the color of the text on the badge
 * @returns the source
 */
export const createZyndexSource = (id: SourceId, name: string, color: string, textColor: string): SearchSource => ({
    id,
    name,
    color,
    textColor,
    supports: (kind: ProjectKind): boolean => INSTALLABLE.includes(kind),
    async loadFilters(kind: ProjectKind): Promise<FilterGroup[]> {
        return INSTALLABLE.includes(kind) ? buildNexGroups(await loadNexIndex(id), kind, id) : [];
    },
    async search(query: SourceQuery): Promise<SourcePage> {
        if (!INSTALLABLE.includes(query.kind)) {
            return emptyPage(query.offset);
        }
        return searchNexIndex(await loadNexIndex(id), query, id);
    },
});

/** The source NEX, the pack index of the NEX App. */
export const nexSource: SearchSource = createZyndexSource('nex', 'NEX', 'var(--zyn-accent)', '#ffffff');

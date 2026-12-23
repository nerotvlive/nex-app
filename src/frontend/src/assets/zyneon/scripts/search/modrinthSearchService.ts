import {normalizeKey, prettifyLabel, resolveSelection} from './searchMerge';
import {emptyPage, type SearchSource, type SourcePage, type SourceQuery} from './searchService';
import type {FilterGroup, FilterOption, ProjectKind, SearchHit, Selection, SortKey} from './searchResult';

/** The API of Modrinth. */
const API = 'https://api.modrinth.com/v2';

/** The loaders the app supports. */
export const SUPPORTED_LOADERS: readonly string[] = ['fabric', 'forge', 'neoforge', 'quilt'];

/** How Modrinth calls the kinds of projects, `null` for kinds it doesn't have. */
const PROJECT_TYPES: Record<ProjectKind, string | null> = {
    mod: 'mod',
    modpack: 'modpack',
    resourcepack: 'resourcepack',
    shader: 'shader',
    world: null,
};

/** The sorts of Modrinth. */
const INDEXES: Record<SortKey, string> = {
    relevance: 'relevance',
    downloads: 'downloads',
    updated: 'updated',
    newest: 'newest',
};

/** The ids of the cards for the headers of the categories of Modrinth. */
const HEADER_GROUPS: Record<string, string> = {
    categories: 'categories',
    features: 'features',
    resolutions: 'resolutions',
    'performance impact': 'performance',
};

/** What Modrinth sends about a category. */
export interface ModrinthCategory {
    name: string;
    project_type: string;
    header: string;
}

/** What Modrinth sends about a loader. */
export interface ModrinthLoader {
    name: string;
    supported_project_types: string[];
}

/** What Modrinth sends about a Minecraft version. */
export interface ModrinthVersion {
    version: string;
    version_type: string;
    date: string;
}

/** What Modrinth sends about a project in the results. */
export interface ModrinthHit {
    project_id: string;
    project_type: string;
    slug: string;
    author: string;
    title: string;
    description: string;
    icon_url: string | null;
    downloads: number;
    date_modified: string;
    date_created: string;
}

/**
 * Builds the cards of Modrinth.
 *
 * @param kind the kind of project
 * @param categories the categories
 * @param loaders the loaders
 * @param versions the Minecraft versions
 * @returns the cards, without empty ones
 */
export const buildModrinthGroups = (kind: ProjectKind, categories: ModrinthCategory[], loaders: ModrinthLoader[], versions: ModrinthVersion[]): FilterGroup[] => {
    const type: string | null = PROJECT_TYPES[kind];
    if (!type) {
        return [];
    }
    const groups = new Map<string, FilterGroup>();
    const add = (id: string, title: string, option: FilterOption): void => {
        let group: FilterGroup | undefined = groups.get(id);
        if (!group) {
            group = {id, title, options: []};
            groups.set(id, group);
        }
        group.options.push(option);
    };
    for (const category of categories) {
        if (category.project_type !== type) {
            continue;
        }
        const id: string = HEADER_GROUPS[category.header] ?? category.header.replace(/[^a-z0-9]+/gi, '');
        add(id, prettifyLabel(category.header), {
            key: normalizeKey(category.name),
            label: prettifyLabel(category.name),
            values: {modrinth: category.name},
        });
    }
    if (kind === 'mod' || kind === 'modpack') {
        for (const loader of loaders) {
            if (SUPPORTED_LOADERS.includes(loader.name) && loader.supported_project_types.includes(type)) {
                add('loaders', 'Loaders', {key: loader.name, label: loaderLabel(loader.name), values: {modrinth: loader.name}});
            }
        }
        add('environments', 'Environment', {key: 'client', label: 'Client', values: {modrinth: 'client'}});
        add('environments', 'Environment', {key: 'server', label: 'Server', values: {modrinth: 'server'}});
    }
    for (const version of versions) {
        const release: boolean = version.version_type === 'release';
        add(release ? 'versionsStable' : 'versionsUnstable', release ? 'Game versions' : 'Unstable versions', {
            key: version.version,
            label: version.version,
            values: {modrinth: version.version},
            date: version.date,
        });
    }
    return [...groups.values()];
};

/**
 * @param loader the name of a loader
 * @returns the name as it is written
 */
export const loaderLabel = (loader: string): string => {
    if (loader === 'neoforge') {
        return 'NeoForge';
    }
    return prettifyLabel(loader);
};

/**
 * Builds the facets of a search: the choices of a card are alternatives, the cards all have to apply.
 *
 * @param kind the kind of project
 * @param values the values per card, see `resolveSelection`
 * @returns the facets
 */
export const buildModrinthFacets = (kind: ProjectKind, values: Selection): string[][] => {
    const facets: string[][] = [[`project_type:${PROJECT_TYPES[kind]}`]];
    const versions: string[] = [...(values.versionsStable ?? []), ...(values.versionsUnstable ?? [])];
    if (versions.length > 0) {
        facets.push(versions.map((version: string) => `versions:${version}`));
    }
    for (const [id, list] of Object.entries(values)) {
        if (id === 'versionsStable' || id === 'versionsUnstable') {
            continue;
        }
        if (id === 'environments') {
            facets.push(list.flatMap((side: string) => [`${side}_side:required`, `${side}_side:optional`]));
        } else {
            facets.push(list.map((value: string) => `categories:${value}`));
        }
    }
    return facets;
};

/**
 * @param hit a project in the results of Modrinth
 * @returns the hit of the search
 */
export const mapModrinthHit = (hit: ModrinthHit): SearchHit => ({
    key: `modrinth:${hit.project_id}`,
    title: hit.title,
    slug: hit.slug,
    authors: hit.author ? [hit.author] : [],
    summary: hit.description ?? '',
    iconUrl: hit.icon_url || null,
    downloads: hit.downloads ?? 0,
    updated: hit.date_modified ?? '',
    created: hit.date_created ?? '',
    sources: [{id: 'modrinth', projectId: hit.project_id, url: `https://modrinth.com/${hit.project_type}/${hit.slug}`}],
});

/**
 * Loads a JSON answer of Modrinth.
 *
 * @param path the path below the API
 * @returns the answer
 * @throws Error if Modrinth can't be reached or answers with an error
 */
const getJson = async <T>(path: string): Promise<T> => {
    const response: Response = await fetch(`${API}${path}`);
    if (!response.ok) {
        throw new Error(`Modrinth answered with status ${response.status}`);
    }
    return await response.json() as T;
};

/** The tags are the same for every kind of project and are loaded once. */
const tags: { [name: string]: Promise<unknown> | undefined } = {};

/**
 * @param name the path of a tag list
 * @returns the list, loaded only once
 */
const tag = <T>(name: string): Promise<T> => {
    let loaded: Promise<unknown> | undefined = tags[name];
    if (!loaded) {
        loaded = getJson<T>(name).catch((reason: unknown) => {
            tags[name] = undefined;
            throw reason;
        });
        tags[name] = loaded;
    }
    return loaded as Promise<T>;
};

/** The source Modrinth. */
export const modrinthSource: SearchSource = {
    id: 'modrinth',
    name: 'Modrinth',
    color: '#1bd96a',
    textColor: '#04200f',
    supports: (kind: ProjectKind): boolean => PROJECT_TYPES[kind] !== null,
    async loadFilters(kind: ProjectKind): Promise<FilterGroup[]> {
        const [categories, loaders, versions] = await Promise.all([
            tag<ModrinthCategory[]>('/tag/category'),
            tag<ModrinthLoader[]>('/tag/loader'),
            tag<ModrinthVersion[]>('/tag/game_version'),
        ]);
        return buildModrinthGroups(kind, categories, loaders, versions);
    },
    async search(query: SourceQuery): Promise<SourcePage> {
        const values: Selection | null = resolveSelection(query.groups, query.selection, 'modrinth');
        if (!values || PROJECT_TYPES[query.kind] === null) {
            return emptyPage(query.offset);
        }
        const params = new URLSearchParams({
            query: query.text.trim(),
            facets: JSON.stringify(buildModrinthFacets(query.kind, values)),
            index: INDEXES[query.sort],
            offset: String(query.offset),
            limit: String(query.limit),
        });
        const answer = await getJson<{ hits: ModrinthHit[]; total_hits: number }>(`/search?${params.toString()}`);
        const nextOffset: number = query.offset + answer.hits.length;
        return {hits: answer.hits.map(mapModrinthHit), nextOffset, hasMore: answer.hits.length > 0 && nextOffset < answer.total_hits, total: answer.total_hits};
    },
};

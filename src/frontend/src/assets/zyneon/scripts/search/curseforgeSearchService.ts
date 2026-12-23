import {ipcInvoke} from '../api';
import {isReleaseVersion, normalizeKey, resolveSelection} from './searchMerge';
import {emptyPage, type SearchSource, type SourcePage, type SourceQuery} from './searchService';
import type {FilterGroup, ProjectKind, SearchHit, Selection, SortKey} from './searchResult';
import {loaderLabel, SUPPORTED_LOADERS} from './modrinthSearchService';

/** The class ids of CurseForge for the kinds of projects. */
export const CURSEFORGE_CLASSES: Record<ProjectKind, number> = {
    mod: 6,
    modpack: 4471,
    resourcepack: 12,
    shader: 6552,
    world: 17,
};

/** The ids of CurseForge for the loaders the app supports. */
export const CURSEFORGE_LOADERS: Record<string, number> = {forge: 1, fabric: 4, quilt: 5, neoforge: 6};

/** How many versions CurseForge filters by at most in one request; more are filtered here. */
export const MAX_VERSION_FILTER = 4;

/** The most results of one sort that can be loaded. */
const RESULT_WINDOW = 10_000;

/** How many pages are loaded additionally if filtering here left an empty page. */
const MAX_EXTRA_PAGES = 3;

/** What the backend sends about a project. */
export interface CurseforgeProject {
    id: number;
    name: string;
    slug: string;
    summary: string;
    downloadCount: number;
    dateCreated: string;
    dateModified: string;
    websiteUrl: string;
    logo: { thumbnailUrl: string; url: string };
    authors: string[];
    gameVersions: string[];
    modLoaders: number[];
}

/** What the backend sends about a category. */
export interface CurseforgeCategory {
    id: number;
    name: string;
}

/** What the backend sends about a Minecraft version. */
export interface CurseforgeVersion {
    version: string;
    date: string;
}

/**
 * Builds the cards of CurseForge.
 *
 * @param kind the kind of project
 * @param categories the categories of the kind
 * @param versions the Minecraft versions
 * @returns the cards, without empty ones
 */
export const buildCurseforgeGroups = (kind: ProjectKind, categories: CurseforgeCategory[], versions: CurseforgeVersion[]): FilterGroup[] => {
    const groups: FilterGroup[] = [{
        id: 'categories',
        title: 'Categories',
        options: categories.map((category: CurseforgeCategory) => ({
            key: normalizeKey(category.name),
            label: category.name,
            values: {curseforge: String(category.id)},
        })),
    }];
    if (kind === 'mod' || kind === 'modpack') {
        groups.push({
            id: 'loaders',
            title: 'Loaders',
            options: SUPPORTED_LOADERS.map((loader: string) => ({
                key: loader,
                label: loaderLabel(loader),
                values: {curseforge: String(CURSEFORGE_LOADERS[loader])},
            })),
        });
    }
    groups.push({
        id: 'versionsStable',
        title: 'Game versions',
        options: versions.filter((v: CurseforgeVersion) => isReleaseVersion(v.version))
            .map((v: CurseforgeVersion) => ({key: v.version, label: v.version, values: {curseforge: v.version}, date: v.date})),
    }, {
        id: 'versionsUnstable',
        title: 'Unstable versions',
        options: versions.filter((v: CurseforgeVersion) => !isReleaseVersion(v.version))
            .map((v: CurseforgeVersion) => ({key: v.version, label: v.version, values: {curseforge: v.version}, date: v.date})),
    });
    return groups.filter((group: FilterGroup) => group.options.length > 0);
};

/**
 * @param sort the sort of the page
 * @param hasText `true` if there is a search text
 * @returns the sort field of CurseForge
 */
export const curseforgeSortField = (sort: SortKey, hasText: boolean): number => {
    switch (sort) {
        case 'downloads':
            return 6;
        case 'updated':
            return 3;
        case 'newest':
            return 11;
        default:
            return hasText ? 1 : 2;
    }
};

/**
 * @param project a project of the backend
 * @returns the hit of the search
 */
export const mapCurseforgeHit = (project: CurseforgeProject): SearchHit => ({
    key: `curseforge:${project.id}`,
    title: project.name,
    slug: project.slug,
    authors: project.authors ?? [],
    summary: project.summary ?? '',
    iconUrl: project.logo?.thumbnailUrl || project.logo?.url || null,
    downloads: project.downloadCount ?? 0,
    updated: project.dateModified ?? '',
    created: project.dateCreated ?? '',
    sources: [{id: 'curseforge', projectId: String(project.id), url: project.websiteUrl}],
});

/** What is filtered here because CurseForge can't do it. */
export interface CurseforgePostFilter {
    /** Loaders of which a project has one, empty for no filter. */
    loaders: number[];
    /** Versions of which a project has one, empty for no filter. */
    versions: string[];
}

/**
 * Splits the selection into what CurseForge filters and what is filtered here: CurseForge only filters by loader
 * together with a version, and by a few versions at most.
 *
 * @param values the values per card, see `resolveSelection`
 * @returns the payload for the backend without paging, and the filter to apply to the answer
 */
export const buildCurseforgeFilter = (values: Selection): { payload: Record<string, unknown>; post: CurseforgePostFilter } => {
    const versions: string[] = [...(values.versionsStable ?? []), ...(values.versionsUnstable ?? [])];
    const loaders: number[] = (values.loaders ?? []).map(Number);
    const payload: Record<string, unknown> = {};
    const post: CurseforgePostFilter = {loaders: [], versions: []};
    if (values.categories) {
        payload.categoryIds = values.categories.map(Number);
    }
    if (versions.length > 0) {
        payload.gameVersions = versions.slice(0, MAX_VERSION_FILTER);
        if (versions.length > MAX_VERSION_FILTER) {
            post.versions = versions;
        }
    }
    if (loaders.length > 0) {
        if (versions.length > 0) {
            payload.modLoaders = loaders;
        } else {
            post.loaders = loaders;
        }
    }
    return {payload, post};
};

/**
 * @param projects projects of the backend
 * @param post what to filter
 * @returns the projects that have one of the loaders and one of the versions
 */
export const applyPostFilter = (projects: CurseforgeProject[], post: CurseforgePostFilter): CurseforgeProject[] =>
    projects.filter((project: CurseforgeProject) =>
        (post.loaders.length === 0 || post.loaders.some((loader: number) => project.modLoaders?.includes(loader)))
        && (post.versions.length === 0 || post.versions.some((version: string) => project.gameVersions?.includes(version))));

/** The source CurseForge. The backend calls the API, the key stays there. */
export const curseforgeSource: SearchSource = {
    id: 'curseforge',
    name: 'CurseForge',
    color: '#f16436',
    textColor: '#2b0d03',
    supports: (): boolean => true,
    async loadFilters(kind: ProjectKind): Promise<FilterGroup[]> {
        const classId: number = CURSEFORGE_CLASSES[kind];
        const [categories, versions] = await Promise.all([
            ipcInvoke<CurseforgeCategory[]>('curseforge.categories', {classId}),
            ipcInvoke<CurseforgeVersion[]>('curseforge.versions'),
        ]);
        return buildCurseforgeGroups(kind, categories, versions);
    },
    async search(query: SourceQuery): Promise<SourcePage> {
        const values: Selection | null = resolveSelection(query.groups, query.selection, 'curseforge');
        if (!values) {
            return emptyPage(query.offset);
        }
        const {payload, post} = buildCurseforgeFilter(values);
        const text: string = query.text.trim();
        let offset: number = query.offset;
        let hasMore = true;
        let hits: SearchHit[] = [];
        let total: number | undefined;
        for (let round = 0; round <= MAX_EXTRA_PAGES && hasMore && hits.length === 0; round++) {
            const answer = await ipcInvoke<{ data: CurseforgeProject[]; pagination: { totalCount: number } }>('curseforge.search', {
                ...payload,
                searchFilter: text,
                classId: CURSEFORGE_CLASSES[query.kind],
                sortField: curseforgeSortField(query.sort, text.length > 0),
                descending: true,
                index: offset,
                pageSize: query.limit,
            });
            offset += query.limit;
            hasMore = offset < Math.min(answer.pagination.totalCount, RESULT_WINDOW) && offset + query.limit <= RESULT_WINDOW;
            hits = applyPostFilter(answer.data, post).map(mapCurseforgeHit);
            total = Math.min(answer.pagination.totalCount, RESULT_WINDOW);
        }
        return {hits, nextOffset: offset, hasMore, total};
    },
};

import {ipcInvoke} from '../api';
import {CURSEFORGE_CLASSES, CURSEFORGE_LOADERS} from './curseforgeSearchService';
import {loaderLabel} from './modrinthSearchService';
import {isZyndexSource, type NexStyle} from './nexSearchService';
import {compareVersions, isReleaseVersion, prettifyLabel} from './searchMerge';
import type {ProjectKind, SourceId, SourceRef} from './searchResult';

/** The API of Modrinth. */
const MODRINTH_API = 'https://api.modrinth.com/v2';

/** The kinds of links a project can have. */
export type ResourceLinkKind = 'website' | 'source' | 'issues' | 'wiki' | 'discord' | 'donation';

/** A link of a project. */
export interface ResourceLink {
    /** What the link leads to. */
    kind: ResourceLinkKind;
    /** The address. */
    url: string;
}

/** A picture of a project. */
export interface ResourcePicture {
    /** The address of the picture, a preview where the source has one. */
    url: string;
    /** The address of the picture in full size. */
    full: string;
    /** The title, may be empty. */
    title: string;
}

/** A project of a source with everything the page of a project shows. */
export interface ResourceDetails {
    /** The source the project was loaded from. */
    source: SourceId;
    /** The id of the project at the source. */
    id: string;
    /** The name. */
    title: string;
    /** The short description. */
    summary: string;
    /** The long description as Markdown or HTML, empty if there is none. */
    body: string;
    /** The icon, `null` without one. */
    iconUrl: string | null;
    /** The downloads. */
    downloads: number;
    /** The followers, `null` if the source doesn't count them. */
    followers: number | null;
    /** When the project was last updated, as ISO text, empty if unknown. */
    updated: string;
    /** When the project was created, as ISO text, empty if unknown. */
    created: string;
    /** The authors, the owner first. */
    authors: string[];
    /** The categories, as they are written. */
    categories: string[];
    /** The Minecraft versions, the newest releases first. */
    gameVersions: string[];
    /** The mod loaders. */
    loaders: string[];
    /** The pictures of the gallery. */
    gallery: ResourcePicture[];
    /** The links. */
    links: ResourceLink[];
    /** The page of the project at the source. */
    url: string;
}

/** The names of the CurseForge loader ids the app knows. */
const CURSEFORGE_LOADER_NAMES: Record<number, string> = Object.fromEntries(
    Object.entries(CURSEFORGE_LOADERS).map(([name, id]: [string, number]): [number, string] => [id, loaderLabel(name)]));

/** How many authors a project shows before the rest is counted, some Modrinth packs list dozens of members. */
export const SHOWN_AUTHORS = 3;

/**
 * @param authors the authors of a project
 * @returns the first {@link SHOWN_AUTHORS} joined with commas and how many are left out
 */
export const shortAuthors = (authors: string[]): { shown: string, more: number } => ({
    shown: authors.slice(0, SHOWN_AUTHORS).join(", "),
    more: Math.max(0, authors.length - SHOWN_AUTHORS)
});

/**
 * @param versions Minecraft versions in any order, without duplicates
 * @returns the releases with the newest first, then the other versions by name
 */
export const sortGameVersions = (versions: string[]): string[] => {
    const unique: string[] = [...new Set(versions)];
    const releases: string[] = unique.filter((v: string) => isReleaseVersion(v)).sort((a: string, b: string) => compareVersions(b, a));
    const others: string[] = unique.filter((v: string) => !isReleaseVersion(v)).sort((a: string, b: string) => b.localeCompare(a));
    return [...releases, ...others];
};

/** What Modrinth sends about a project. */
export interface ModrinthProject {
    id: string;
    slug: string;
    project_type: string;
    title: string;
    description: string;
    body: string;
    icon_url: string | null;
    downloads: number;
    followers: number;
    updated: string;
    published: string;
    categories: string[];
    additional_categories: string[];
    game_versions: string[];
    loaders: string[];
    gallery: { url: string; raw_url?: string | null; title: string | null }[] | null;
    issues_url: string | null;
    source_url: string | null;
    wiki_url: string | null;
    discord_url: string | null;
    donation_urls: { url: string }[] | null;
}

/** What Modrinth sends about a member of the team of a project. */
export interface ModrinthMember {
    role: string;
    user: { username: string };
}

/**
 * @param project a project of Modrinth
 * @param members the team of the project, may be empty
 * @returns the details to show
 */
export const mapModrinthProject = (project: ModrinthProject, members: ModrinthMember[]): ResourceDetails => {
    const links: ResourceLink[] = [];
    const add = (kind: ResourceLinkKind, url: string | null | undefined): void => {
        if (url) {
            links.push({kind, url});
        }
    };
    add('source', project.source_url);
    add('issues', project.issues_url);
    add('wiki', project.wiki_url);
    add('discord', project.discord_url);
    for (const donation of project.donation_urls ?? []) {
        add('donation', donation.url);
    }
    const owners: ModrinthMember[] = members.filter((m: ModrinthMember) => m.role === 'Owner');
    const others: ModrinthMember[] = members.filter((m: ModrinthMember) => m.role !== 'Owner');
    return {
        source: 'modrinth',
        id: project.id,
        title: project.title,
        summary: project.description ?? '',
        body: project.body ?? '',
        iconUrl: project.icon_url || null,
        downloads: project.downloads ?? 0,
        followers: project.followers ?? null,
        updated: project.updated ?? '',
        created: project.published ?? '',
        authors: [...owners, ...others].map((m: ModrinthMember) => m.user.username),
        categories: [...new Set([...(project.categories ?? []), ...(project.additional_categories ?? [])])].map(prettifyLabel),
        gameVersions: sortGameVersions(project.game_versions ?? []),
        loaders: (project.loaders ?? []).map(loaderLabel),
        gallery: (project.gallery ?? []).map((g): ResourcePicture => ({url: g.url, full: g.raw_url || g.url, title: g.title ?? ''})),
        links,
        url: `https://modrinth.com/${project.project_type}/${project.slug}`,
    };
};

/** What the backend sends about a CurseForge project. */
export interface CurseforgeDetailsProject {
    id: number;
    name: string;
    summary: string;
    description: string;
    downloadCount: number;
    dateCreated: string;
    dateModified: string;
    logo: { thumbnailUrl: string; url: string };
    authors: string[];
    categories: { id: number; name: string }[];
    gameVersions: string[];
    modLoaders: number[];
    screenshots: { title: string; url: string; thumbnailUrl?: string }[];
    links: { websiteUrl: string; wikiUrl: string; issuesUrl: string; sourceUrl: string };
}

/**
 * @param project a project of the backend
 * @returns the details to show
 */
export const mapCurseforgeProject = (project: CurseforgeDetailsProject): ResourceDetails => {
    const links: ResourceLink[] = [];
    const add = (kind: ResourceLinkKind, url: string | undefined): void => {
        if (url) {
            links.push({kind, url});
        }
    };
    add('source', project.links?.sourceUrl);
    add('issues', project.links?.issuesUrl);
    add('wiki', project.links?.wikiUrl);
    return {
        source: 'curseforge',
        id: String(project.id),
        title: project.name,
        summary: project.summary ?? '',
        body: project.description ?? '',
        iconUrl: project.logo?.url || project.logo?.thumbnailUrl || null,
        downloads: project.downloadCount ?? 0,
        followers: null,
        updated: project.dateModified ?? '',
        created: project.dateCreated ?? '',
        authors: project.authors ?? [],
        categories: (project.categories ?? []).map((c) => c.name),
        gameVersions: sortGameVersions(project.gameVersions ?? []),
        loaders: (project.modLoaders ?? []).map((id: number) => CURSEFORGE_LOADER_NAMES[id]).filter((name: string | undefined): name is string => name !== undefined),
        gallery: (project.screenshots ?? []).map((s): ResourcePicture => ({url: s.thumbnailUrl || s.url, full: s.url, title: s.title ?? ''})),
        links,
        url: project.links?.websiteUrl ?? '',
    };
};

/** A version as a project file of a Zyndex 2 index has it. */
export interface NexProjectVersion {
    id: string;
    version: string;
    published?: string;
    changelog?: string;
    gameVersions?: string[];
    modLoaders?: string[];
    fileName?: string;
    fileSize?: number;
}

/** A project file of a Zyndex 2 index. */
export interface NexProject {
    id: string;
    slug?: string;
    title: string;
    summary?: string;
    description?: string;
    owner?: string;
    contributors?: string[];
    additionalTags?: string[];
    style?: NexStyle;
    versions?: NexProjectVersion[];
    betaVersions?: NexProjectVersion[];
    alphaVersions?: NexProjectVersion[];
}

/**
 * @param project a project file
 * @returns all versions with their type, the newest first
 */
const nexVersions = (project: NexProject): { type: ResourceVersionType; version: NexProjectVersion }[] => [
    ...(project.versions ?? []).map((version: NexProjectVersion) => ({type: 'release' as const, version})),
    ...(project.betaVersions ?? []).map((version: NexProjectVersion) => ({type: 'beta' as const, version})),
    ...(project.alphaVersions ?? []).map((version: NexProjectVersion) => ({type: 'alpha' as const, version})),
].sort((a, b) => (b.version.published ?? '').localeCompare(a.version.published ?? ''));

/**
 * @param project a project file of a Zyndex 2 index
 * @param source the source of the index
 * @returns the details to show
 */
export const mapNexProject = (project: NexProject, source: SourceId = 'nex'): ResourceDetails => {
    const versions = nexVersions(project);
    const style: NexStyle = project.style ?? {};
    const gallery: ResourcePicture[] = [...new Set([style.backgroundUrl, style.thumbnailUrl].filter((url): url is string => !!url))]
        .map((url: string): ResourcePicture => ({url, full: url, title: ''}));
    return {
        source,
        id: project.id,
        title: project.title,
        summary: project.summary ?? '',
        body: project.description ?? '',
        iconUrl: style.iconUrl || null,
        downloads: 0,
        followers: null,
        updated: versions[0]?.version.published ?? '',
        created: versions[versions.length - 1]?.version.published ?? '',
        authors: [...new Set([project.owner, ...(project.contributors ?? [])].filter((name): name is string => !!name))],
        categories: project.additionalTags ?? [],
        gameVersions: sortGameVersions(versions.flatMap(({version}) => version.gameVersions ?? [])),
        loaders: [...new Set(versions.flatMap(({version}) => (version.modLoaders ?? []).map((loader: string) => loaderLabel(loader.toLowerCase()))))],
        gallery,
        links: [],
        url: '',
    };
};

/**
 * Loads a JSON answer of Modrinth.
 *
 * @param path the path below the API
 * @returns the answer
 * @throws Error if Modrinth can't be reached or answers with an error
 */
const getModrinth = async <T>(path: string): Promise<T> => {
    const response: Response = await fetch(`${MODRINTH_API}${path}`);
    if (!response.ok) {
        throw new Error(`Modrinth answered with status ${response.status}`);
    }
    return await response.json() as T;
};

/** What the page of a project can show at once, before the details are loaded. */
export type ResourcePreview = Pick<ResourceDetails, 'title' | 'summary' | 'iconUrl' | 'downloads' | 'authors' | 'updated' | 'url'>;

/** How long loaded details are kept, in milliseconds. */
const CACHE_TIME: number = 10 * 60 * 1000;

/** Loaded details by source and id, with the time they were loaded. */
const loaded = new Map<string, { at: number; details: ResourceDetails }>();

/** Loads that are still running, by source and id, so a project is never loaded twice at the same time. */
const running = new Map<string, Promise<ResourceDetails>>();

/** Previews by source and id, as the search gave them. */
const previews = new Map<string, ResourcePreview>();

/**
 * @param source a source
 * @param id the id of a project at the source
 * @returns the key of the project in the caches
 */
const cacheKey = (source: SourceId, id: string): string => `${source}:${id}`;

/**
 * Remembers what the search knows about a project, so its page can show it before the details are loaded.
 *
 * @param source the source of the project
 * @param id the id of the project at the source
 * @param preview what the search knows
 */
export const rememberPreview = (source: SourceId, id: string, preview: ResourcePreview): void => {
    previews.set(cacheKey(source, id), preview);
};

/**
 * @param source the source of a project
 * @param id the id of the project at the source
 * @returns what the search knew about the project, `null` if it was not found by a search
 */
export const resourcePreview = (source: SourceId, id: string): ResourcePreview | null => previews.get(cacheKey(source, id)) ?? null;

/**
 * @param source the source of a project
 * @param id the id of the project at the source
 * @returns the details if they were loaded a short while ago, else `null`
 */
export const cachedResource = (source: SourceId, id: string): ResourceDetails | null => {
    const entry = loaded.get(cacheKey(source, id));
    return entry && Date.now() - entry.at < CACHE_TIME ? entry.details : null;
};

/**
 * Loads a project with everything its page shows. Details that were loaded a short while ago are used again.
 *
 * @param source the source of the project
 * @param id the id (Modrinth: id or slug) of the project at the source
 * @returns the details
 * @throws Error if the project can't be loaded
 */
export const loadResource = async (source: SourceId, id: string): Promise<ResourceDetails> => {
    const cached: ResourceDetails | null = cachedResource(source, id);
    if (cached) {
        return cached;
    }
    const key: string = cacheKey(source, id);
    let load: Promise<ResourceDetails> | undefined = running.get(key);
    if (!load) {
        load = fetchResource(source, id).then((details: ResourceDetails): ResourceDetails => {
            loaded.set(key, {at: Date.now(), details});
            return details;
        }).finally((): void => {
            running.delete(key);
        });
        running.set(key, load);
    }
    return await load;
};

/**
 * Loads a project from its source.
 *
 * @param source the source of the project
 * @param id the id of the project at the source
 * @returns the details
 * @throws Error if the project can't be loaded
 */
const fetchResource = async (source: SourceId, id: string): Promise<ResourceDetails> => {
    if (source === 'modrinth') {
        const key: string = encodeURIComponent(id);
        const [project, members] = await Promise.all([
            getModrinth<ModrinthProject>(`/project/${key}`),
            getModrinth<ModrinthMember[]>(`/project/${key}/members`).catch((): ModrinthMember[] => []),
        ]);
        return mapModrinthProject(project, members);
    }
    if (isZyndexSource(source)) {
        return mapNexProject(await ipcInvoke<NexProject>('nex.project', {source, id}), source);
    }
    return mapCurseforgeProject(await ipcInvoke<CurseforgeDetailsProject>('curseforge.project', {id: Number(id)}));
};

/** How many projects are prefetched at the same time at most. */
const MAX_PREFETCHES: number = 2;

/** How many prefetches are running. */
let prefetching: number = 0;

/** The project to prefetch next once a running prefetch ends, only the latest wish is kept. */
let nextPrefetch: { source: SourceId; id: string } | null = null;

/**
 * Starts loading a project in the background, so its page can show it at once. At most two prefetches run at a time;
 * further wishes replace each other, so moving over many rows never piles up requests. Failures are ignored, the page
 * tries again.
 *
 * @param source the source of the project
 * @param id the id of the project at the source
 */
export const prefetchResource = (source: SourceId, id: string): void => {
    const key: string = cacheKey(source, id);
    if (cachedResource(source, id) || running.has(key)) {
        return;
    }
    if (prefetching >= MAX_PREFETCHES) {
        nextPrefetch = {source, id};
        return;
    }
    prefetching++;
    loadResource(source, id).catch((): void => undefined).finally((): void => {
        prefetching--;
        const next = nextPrefetch;
        nextPrefetch = null;
        if (next) {
            prefetchResource(next.source, next.id);
        }
    });
};

/** Where the page of a project was opened from, so it can install into the right place. */
export interface ResourceContext {
    /** The kind of the project. */
    kind?: ProjectKind;
    /** The instance to install into, `null` for none. */
    instance?: string | null;
}

/**
 * @param sources the sources that have a project, the first one is shown
 * @param context what the page installs into
 * @returns the address of the page of the project, it names the project at every source so the page can switch
 */
export const resourcePath = (sources: SourceRef[], context: ResourceContext = {}): string => {
    const query: URLSearchParams = new URLSearchParams();
    query.set('source', sources[0]?.id ?? '');
    for (const ref of sources) {
        query.set(ref.id, ref.projectId);
    }
    if (context.kind) {
        query.set('kind', context.kind);
    }
    if (context.instance) {
        query.set('instance', context.instance);
    }
    return `/resource?${query.toString()}`;
};

/** How stable a version is. */
export type ResourceVersionType = 'release' | 'beta' | 'alpha';

/** How a version needs another project. */
export type ResourceDependencyType = 'required' | 'optional' | 'incompatible' | 'embedded';

/** Another project a version needs, can use or doesn't work with. */
export interface ResourceDependency {
    /** The id of the other project at the same source. */
    project: string;
    /** How the version needs it. */
    type: ResourceDependencyType;
}

/** A version (a file) of a project. */
export interface ResourceVersion {
    /** The id of the version at the source. */
    id: string;
    /** The name. */
    name: string;
    /** The version number, empty if the source has none apart from the name. */
    number: string;
    /** How stable it is. */
    type: ResourceVersionType;
    /** When it was published, as ISO text. */
    date: string;
    /** The downloads. */
    downloads: number;
    /** The Minecraft versions, the newest first. */
    gameVersions: string[];
    /** The mod loaders. */
    loaders: string[];
    /** The other projects it needs, can use or doesn't work with. */
    dependencies: ResourceDependency[];
}

/** The versions of a project that are loaded so far. */
export interface ResourceVersionPage {
    /** The versions, the newest first. */
    versions: ResourceVersion[];
    /** How many versions the project has. */
    total: number;
}

/** What Modrinth sends about a version. */
export interface ModrinthProjectVersion {
    id: string;
    name: string;
    version_number: string;
    version_type: string;
    date_published: string;
    downloads: number;
    game_versions: string[];
    loaders: string[];
    dependencies?: { project_id: string | null; version_id: string | null; dependency_type: string }[];
}

/** The dependency types of Modrinth the app shows. */
const MODRINTH_DEPENDENCY_TYPES: Record<string, ResourceDependencyType> = {
    required: 'required',
    optional: 'optional',
    incompatible: 'incompatible',
    embedded: 'embedded',
};

/** The relation types of CurseForge the app shows; tools (4) are left out. */
const CURSEFORGE_DEPENDENCY_TYPES: Record<number, ResourceDependencyType> = {
    1: 'embedded',
    2: 'optional',
    3: 'required',
    5: 'incompatible',
    6: 'embedded',
};

/**
 * @param type the type as a source writes it
 * @returns the type, `release` if it is unknown
 */
const versionType = (type: string): ResourceVersionType => type === 'beta' || type === 'alpha' ? type : 'release';

/**
 * @param version a version of Modrinth
 * @returns the version to show
 */
export const mapModrinthVersion = (version: ModrinthProjectVersion): ResourceVersion => ({
    id: version.id,
    name: version.name || version.version_number,
    number: version.name && version.name !== version.version_number ? version.version_number : '',
    type: versionType(version.version_type),
    date: version.date_published ?? '',
    downloads: version.downloads ?? 0,
    gameVersions: sortGameVersions(version.game_versions ?? []),
    loaders: (version.loaders ?? []).filter((loader: string) => loader !== 'minecraft').map(loaderLabel),
    dependencies: (version.dependencies ?? []).flatMap((dependency): ResourceDependency[] => {
        const type: ResourceDependencyType | undefined = MODRINTH_DEPENDENCY_TYPES[dependency.dependency_type];
        return dependency.project_id && type ? [{project: dependency.project_id, type}] : [];
    }),
});

/** What the backend sends about a CurseForge file. */
export interface CurseforgeFile {
    id: number;
    displayName: string;
    fileName: string;
    releaseType: number;
    fileDate: string;
    downloadCount: number;
    gameVersions: string[];
    dependencies?: { modId: number; relationType: number }[];
}

/** The loader names CurseForge mixes into the game versions of a file, in lower case. */
const CURSEFORGE_FILE_LOADERS: Set<string> = new Set(Object.keys(CURSEFORGE_LOADERS));

/** Matches Minecraft versions such as `1.20.1`, `1.21` or `1.21-Snapshot`. */
const MINECRAFT_VERSION: RegExp = /^\d+\.\d+(\.\d+)?(-[\w.]+)?$/;

/**
 * @param file a file of CurseForge
 * @returns the version to show; CurseForge mixes Minecraft versions, loaders and sides in one list, sides are dropped
 */
export const mapCurseforgeFile = (file: CurseforgeFile): ResourceVersion => {
    const names: string[] = file.gameVersions ?? [];
    return {
        id: String(file.id),
        name: file.displayName || file.fileName,
        number: file.displayName && file.displayName !== file.fileName ? file.fileName : '',
        type: file.releaseType === 3 ? 'alpha' : file.releaseType === 2 ? 'beta' : 'release',
        date: file.fileDate ?? '',
        downloads: file.downloadCount ?? 0,
        gameVersions: sortGameVersions(names.filter((name: string) => MINECRAFT_VERSION.test(name))),
        loaders: names.filter((name: string) => CURSEFORGE_FILE_LOADERS.has(name.toLowerCase())).map((name: string) => loaderLabel(name.toLowerCase())),
        dependencies: (file.dependencies ?? []).flatMap((dependency): ResourceDependency[] => {
            const type: ResourceDependencyType | undefined = CURSEFORGE_DEPENDENCY_TYPES[dependency.relationType];
            return dependency.modId > 0 && type ? [{project: String(dependency.modId), type}] : [];
        }),
    };
};

/**
 * @param project a project file of NEX
 * @returns its versions to show, the newest first
 */
export const mapNexVersions = (project: NexProject): ResourceVersion[] => nexVersions(project).map(({type, version}): ResourceVersion => ({
    id: version.id,
    name: version.version || version.id,
    number: '',
    type,
    date: version.published ?? '',
    downloads: 0,
    gameVersions: sortGameVersions(version.gameVersions ?? []),
    loaders: (version.modLoaders ?? []).map((loader: string) => loaderLabel(loader.toLowerCase())),
    dependencies: [],
}));

/** Versions loaded so far, by source and id. */
const versionPages = new Map<string, { at: number; page: ResourceVersionPage }>();

/**
 * @param source the source of a project
 * @param id the id of the project at the source
 * @returns the versions loaded a short while ago, `null` if there are none
 */
export const cachedVersions = (source: SourceId, id: string): ResourceVersionPage | null => {
    const entry = versionPages.get(cacheKey(source, id));
    return entry && Date.now() - entry.at < CACHE_TIME ? entry.page : null;
};

/**
 * Loads the versions of a project. Modrinth and NEX send all at once, CurseForge in pages of 50; asking again with `more`
 * adds the next page.
 *
 * @param source the source of the project
 * @param id the id of the project at the source
 * @param more `true` to add the next page to the versions loaded so far
 * @returns all versions loaded so far
 * @throws Error if the versions can't be loaded
 */
export const loadVersions = async (source: SourceId, id: string, more: boolean = false): Promise<ResourceVersionPage> => {
    const key: string = cacheKey(source, id);
    const known: ResourceVersionPage | null = cachedVersions(source, id);
    if (known && !more) {
        return known;
    }
    let page: ResourceVersionPage;
    if (source === 'modrinth') {
        const versions: ModrinthProjectVersion[] = await getModrinth<ModrinthProjectVersion[]>(`/project/${encodeURIComponent(id)}/version?include_changelog=false`);
        page = {versions: versions.map(mapModrinthVersion), total: versions.length};
    } else if (isZyndexSource(source)) {
        const versions: ResourceVersion[] = mapNexVersions(await ipcInvoke<NexProject>('nex.project', {source, id}));
        page = {versions, total: versions.length};
    } else {
        const index: number = more && known ? known.versions.length : 0;
        const answer = await ipcInvoke<{ files: CurseforgeFile[]; totalCount: number }>('curseforge.files', {id: Number(id), index});
        const loadedVersions: ResourceVersion[] = answer.files.map(mapCurseforgeFile);
        page = {versions: index > 0 && known ? [...known.versions, ...loadedVersions] : loadedVersions, total: answer.totalCount};
    }
    versionPages.set(key, {at: Date.now(), page});
    return page;
};

/** What the dependencies tab shows of another project. */
export interface DependencyProject {
    /** The id at the source. */
    id: string;
    /** The name. */
    title: string;
    /** The short description. */
    summary: string;
    /** The icon, `null` without one. */
    iconUrl: string | null;
    /** The kind, `null` if the app doesn't know it. */
    kind: ProjectKind | null;
}

/** The kinds of Modrinth project types. */
const MODRINTH_KINDS: Record<string, ProjectKind> = {mod: 'mod', modpack: 'modpack', resourcepack: 'resourcepack', shader: 'shader'};

/** Projects of dependencies loaded so far, by source and id. */
const dependencyProjects = new Map<string, DependencyProject>();

/** How many projects are asked for at once. */
const DEPENDENCY_CHUNK = 50;

/**
 * @param url an address of a picture
 * @returns it if it is https, else `null`
 */
const httpsOnly = (url: string | null | undefined): string | null => url && url.startsWith('https://') ? url : null;

/**
 * Loads the names and icons of the projects a version depends on. Modrinth and CurseForge are asked for many projects
 * at once; projects loaded before come from memory.
 *
 * @param source the source of the projects, `modrinth` or `curseforge`
 * @param ids the ids of the projects at the source
 * @returns the projects that were found, by id
 * @throws Error if the source can't be reached
 */
export const loadDependencyProjects = async (source: SourceId, ids: string[]): Promise<Map<string, DependencyProject>> => {
    const missing: string[] = [...new Set(ids)].filter((id: string) => !dependencyProjects.has(cacheKey(source, id)));
    for (let start = 0; start < missing.length; start += DEPENDENCY_CHUNK) {
        const chunk: string[] = missing.slice(start, start + DEPENDENCY_CHUNK);
        if (source === 'modrinth') {
            const projects = await getModrinth<{ id: string; title: string; description: string; icon_url: string | null; project_type: string }[]>(
                `/projects?ids=${encodeURIComponent(JSON.stringify(chunk))}`);
            for (const project of projects) {
                dependencyProjects.set(cacheKey(source, project.id), {
                    id: project.id,
                    title: project.title,
                    summary: project.description ?? '',
                    iconUrl: httpsOnly(project.icon_url),
                    kind: MODRINTH_KINDS[project.project_type] ?? null,
                });
            }
        } else if (source === 'curseforge') {
            const projects = await ipcInvoke<{ id: number; name: string; summary: string; logo: string; classId: number }[]>('curseforge.mods', {ids: chunk.map(Number)});
            for (const project of projects) {
                const kind: ProjectKind | undefined = (Object.keys(CURSEFORGE_CLASSES) as ProjectKind[]).find((entry: ProjectKind) => CURSEFORGE_CLASSES[entry] === project.classId);
                dependencyProjects.set(cacheKey(source, String(project.id)), {
                    id: String(project.id),
                    title: project.name,
                    summary: project.summary ?? '',
                    iconUrl: httpsOnly(project.logo),
                    kind: kind ?? null,
                });
            }
        }
    }
    const found = new Map<string, DependencyProject>();
    for (const id of ids) {
        const project: DependencyProject | undefined = dependencyProjects.get(cacheKey(source, id));
        if (project) found.set(id, project);
    }
    return found;
};

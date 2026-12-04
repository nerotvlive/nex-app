/** The kinds of projects the search knows. */
export type ProjectType =
    | 'mod'
    | 'modpack'
    | 'resourcepack'
    | 'shader'
    | 'datapack'
    | 'plugin';

/** A category projects can be filtered by. */
export interface CategoryTag {
    icon: string;
    name: string;
    project_type: ProjectType;
    header: string;
}

/** A mod loader projects can be filtered by. */
export interface LoaderTag {
    name: string;
    icon: string;
    supported_project_types: string[];
}

/** A Minecraft version projects can be filtered by. */
export interface GameVersion {
    version: string;
    version_type: 'release' | 'snapshot' | 'alpha' | 'beta';
    date: string;
    major: boolean;
}

/** A project in the search results, in the form of the Modrinth API. */
export interface SearchResultItem {
    project_id: string;
    project_type: ProjectType;
    slug: string;
    author: string;
    title: string;
    description: string;
    categories: string[];
    versions: string[];
    downloads: number;
    follows: number;
    icon_url: string | null;
    date_created: string;
    date_modified: string;
    latest_version: string;
    license: string;
}

/** The paging information of a CurseForge answer. */
export interface CurseforgePagination {
    index: number;
    pageSize: number;
    resultCount: number;
    totalCount: number;
}

/** An answer of a search, with the fields of Modrinth (`hits`, `offset`) and CurseForge (`data`, `index`). */
export interface SearchResponse {
    hits: SearchResultItem[];
    data: SearchResultItem[];
    offset: number;
    index: number;
    limit: number;
    pageSize: number;
    total_hits: number;
    pagination: CurseforgePagination;
}
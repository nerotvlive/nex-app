/** The kinds of projects the search knows. */
export type ProjectKind = 'mod' | 'modpack' | 'resourcepack' | 'shader' | 'world';

/** All kinds of projects, in the order the menu shows them. */
export const PROJECT_KINDS: readonly ProjectKind[] = ['mod', 'modpack', 'resourcepack', 'shader', 'world'];

/** The sources projects are searched in. */
export type SourceId = 'curseforge' | 'modrinth' | 'nex' | `zyndex-${string}`;

/** How the results are sorted. */
export type SortKey = 'relevance' | 'downloads' | 'updated' | 'newest';

/** All sorts, in the order the menu shows them. */
export const SORT_KEYS: readonly SortKey[] = ['relevance', 'downloads', 'updated', 'newest'];

/**
 * One choice of a filter. The same choice of several sources is one option: `key` is the same, `values` holds what each
 * source calls it.
 */
export interface FilterOption {
    /** The normalized name that joins the options of the sources. */
    key: string;
    /** What the page shows. */
    label: string;
    /** The value to filter by, per source that has this option. */
    values: Partial<Record<SourceId, string>>;
    /** When a version came out, to sort the versions that have no number. */
    date?: string;
}

/** A card of filters, for example the loaders. */
export interface FilterGroup {
    /** The id of the card, also the key of its title in the locale files. */
    id: string;
    /** The title if the locale files don't know the id. */
    title: string;
    /** The choices of the card. */
    options: FilterOption[];
}

/** What is selected: the keys of the chosen options per card. */
export type Selection = Record<string, string[]>;

/** Where a project can be opened. */
export interface SourceRef {
    /** The source. */
    id: SourceId;
    /** The id of the project at the source. */
    projectId: string;
    /** The page of the project at the source. */
    url: string;
}

/** A project in the results. Projects that are on several sources are one hit. */
export interface SearchHit {
    /** A key that is unique among the hits. */
    key: string;
    /** The name. */
    title: string;
    /** The slug at the first source. */
    slug: string;
    /** The authors. */
    authors: string[];
    /** The short description. */
    summary: string;
    /** The icon, `null` without one. */
    iconUrl: string | null;
    /** The downloads, summed up over the sources. */
    downloads: number;
    /** When the project was updated last, as ISO text, empty if unknown. */
    updated: string;
    /** When the project was created, as ISO text, empty if unknown. */
    created: string;
    /** The sources that have the project. */
    sources: SourceRef[];
}

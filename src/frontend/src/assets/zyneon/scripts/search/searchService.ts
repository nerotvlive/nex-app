import type {FilterGroup, ProjectKind, SearchHit, Selection, SortKey, SourceId} from './searchResult';

/** One request for a page of results. */
export interface SourceQuery {
    /** The kind of project. */
    kind: ProjectKind;
    /** The text to search for, may be empty. */
    text: string;
    /** The sort. */
    sort: SortKey;
    /** The cards of filters the selection refers to. */
    groups: FilterGroup[];
    /** The chosen options. */
    selection: Selection;
    /** How many results of this source were loaded already. */
    offset: number;
    /** How many results to load. */
    limit: number;
}

/** A page of results of one source. */
export interface SourcePage {
    /** The projects. */
    hits: SearchHit[];
    /** The offset of the next page. */
    nextOffset: number;
    /** `true` if there is a next page. */
    hasMore: boolean;
    /** How many projects the source has for the query in all, as far as it can be paged; unknown if missing. */
    total?: number;
}

/** A place projects are searched in. */
export interface SearchSource {
    /** The id. */
    id: SourceId;
    /** The name the page shows. */
    name: string;
    /** The color of the badge. */
    color: string;
    /** The color of the text on the badge. */
    textColor: string;
    /**
     * @param kind a kind of project
     * @returns `true` if the source has projects of this kind
     */
    supports(kind: ProjectKind): boolean;
    /**
     * Loads the filters of a kind of project: categories, loaders and versions.
     *
     * @param kind a kind of project
     * @returns the cards of filters
     */
    loadFilters(kind: ProjectKind): Promise<FilterGroup[]>;
    /**
     * Searches projects. A source that can't match the selection answers with an empty page.
     *
     * @param query the request
     * @returns the page
     */
    search(query: SourceQuery): Promise<SourcePage>;
}

/** The page of a source that has nothing to show. */
export const emptyPage = (offset: number): SourcePage => ({hits: [], nextOffset: offset, hasMore: false});

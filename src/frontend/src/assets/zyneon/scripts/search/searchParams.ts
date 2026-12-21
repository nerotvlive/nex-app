import {normalizeKey} from './searchMerge';
import {PROJECT_KINDS, SORT_KEYS, type FilterGroup, type FilterOption, type ProjectKind, type Selection, type SortKey} from './searchResult';

/** The kind of project the search starts with if the link names none. */
export const DEFAULT_KIND: ProjectKind = 'modpack';

/** What a link can preset in the search. */
export interface SearchParams {
    /** The kind of project, `modpack` if the link names none. */
    kind: ProjectKind;
    /** The search text, `null` if the link has none. */
    query: string | null;
    /** The sort, `null` if the link names none. */
    sort: SortKey | null;
    /** The keys of the options to select, for example `fabric`, `1.20.1` or `magic`. */
    tags: string[];
}

/**
 * Reads the kind of project: `mod`, `modpack`, `resourcepack`, `shader` or `world`, also in plural.
 *
 * @param value the value of the link parameter
 * @returns the kind, `null` if the value names none
 */
const parseKind = (value: string | null): ProjectKind | null => {
    const name: string = (value ?? '').trim().toLowerCase().replace(/s$/, '');
    return PROJECT_KINDS.find((kind: ProjectKind) => kind === name) ?? null;
};

/**
 * Reads what a link presets in the search. The parameters are `category` (mod, modpack, resourcepack, shader, world),
 * `query`, `order` (relevance, downloads, updated, newest) and `tags` (option keys separated by commas). Everything
 * that is missing or unknown is left out; without a category the search starts with modpacks.
 *
 * @param search the query part of the link, for example `location.search`
 * @returns the preset
 */
export const parseSearchParams = (search: string): SearchParams => {
    const params = new URLSearchParams(search);
    const order: string = (params.get('order') ?? '').trim().toLowerCase();
    return {
        kind: parseKind(params.get('category')) ?? DEFAULT_KIND,
        query: params.get('query'),
        sort: SORT_KEYS.find((key: SortKey) => key === order) ?? null,
        tags: (params.get('tags') ?? '').split(',').map((tag: string) => tag.trim().toLowerCase()).filter((tag: string) => tag.length > 0),
    };
};

/**
 * Reads the instance a link installs into, the parameter `instance`.
 *
 * @param search the query part of the link, for example `location.search`
 * @returns the id of the instance, `null` if the link names none
 */
export const parseTargetInstance = (search: string): string | null => {
    const id: string = (new URLSearchParams(search).get('instance') ?? '').trim();
    return id.length > 0 ? id : null;
};

/**
 * Finds the cards the tags belong to. Tags that no card has an option for are left out.
 *
 * @param groups the cards of the filters
 * @param tags the keys of the options to select
 * @returns the selection
 */
export const selectionFromTags = (groups: FilterGroup[], tags: string[]): Selection => {
    const selection: Selection = {};
    for (const tag of tags) {
        for (const group of groups) {
            const option: FilterOption | undefined = group.options.find((o: FilterOption) => o.key === tag || o.key === normalizeKey(tag));
            if (option) {
                const keys: string[] = selection[group.id] ?? [];
                if (!keys.includes(option.key)) {
                    selection[group.id] = [...keys, option.key];
                }
                break;
            }
        }
    }
    return selection;
};

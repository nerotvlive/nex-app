import type {FilterGroup, FilterOption, SearchHit, Selection, SourceId} from './searchResult';

/** The order the cards are shown in, cards that aren't listed come after them. */
const GROUP_ORDER: readonly string[] = [
    'versionsStable', 'versionsUnstable', 'loaders', 'environments', 'categories', 'features', 'resolutions', 'performance'
];

/** Names that mean the same category at different sources. */
const ALIASES: Record<string, string> = {
    adventureandrpg: 'adventure',
    armortoolsandweapons: 'equipment',
    serverutility: 'utility',
    cosmetics: 'cosmetic',
    worldgeneration: 'worldgen',
    mapandinformation: 'information',
    mobs: 'mobs',
    performance: 'optimization',
    fpsboost: 'optimization',
};

/**
 * @param label the name of an option at a source
 * @returns the name without case, spaces and punctuation, with differing names of the sources unified
 */
export const normalizeKey = (label: string): string => {
    const plain = label.toLowerCase().replace(/[^a-z0-9]/g, '');
    return ALIASES[plain] ?? plain;
};

/**
 * @param name a name as a source writes it, for example `kitchen-sink`
 * @returns the name with a capital at the start of every word
 */
export const prettifyLabel = (name: string): string =>
    name.split(/([-\s])/).map((part: string): string => part.charAt(0).toUpperCase() + part.slice(1)).join('');

/** `true` for the number of a release such as `1.20.1`. */
export const isReleaseVersion = (version: string): boolean => /^\d+\.\d+(\.\d+)?$/.test(version);

/**
 * Compares two version numbers by their numeric parts.
 *
 * @param a a version
 * @param b another version
 * @returns a positive number if `a` is newer
 */
export const compareVersions = (a: string, b: string): number => {
    const left: number[] = a.split('.').map((part: string): number => Number.parseInt(part, 10) || 0);
    const right: number[] = b.split('.').map((part: string): number => Number.parseInt(part, 10) || 0);
    for (let i = 0; i < Math.max(left.length, right.length); i++) {
        const difference: number = (left[i] ?? 0) - (right[i] ?? 0);
        if (difference !== 0) {
            return difference;
        }
    }
    return 0;
};

/**
 * Sorts the options of a card: versions with the newest first, everything else by name.
 *
 * @param group the card
 * @returns the options in order
 */
const sortOptions = (group: FilterGroup): FilterOption[] => {
    const options: FilterOption[] = [...group.options];
    if (group.id === 'versionsStable') {
        return options.sort((a, b) => compareVersions(b.key, a.key));
    }
    if (group.id === 'versionsUnstable') {
        return options.sort((a, b) => (b.date ?? '').localeCompare(a.date ?? '') || b.label.localeCompare(a.label));
    }
    if (group.id === 'resolutions') {
        return options.sort((a, b) => (Number.parseInt(a.label, 10) || 0) - (Number.parseInt(b.label, 10) || 0));
    }
    return options.sort((a, b) => a.label.localeCompare(b.label));
};

/**
 * Joins the cards of several sources. Options with the same key become one option that knows the value of each source.
 * A version that one source calls a release is no unstable version.
 *
 * @param lists the cards of each source
 * @returns the cards in the order of the page
 */
export const mergeGroups = (lists: FilterGroup[][]): FilterGroup[] => {
    const merged = new Map<string, FilterGroup>();
    for (const list of lists) {
        for (const group of list) {
            let target: FilterGroup | undefined = merged.get(group.id);
            if (!target) {
                target = {id: group.id, title: group.title, options: []};
                merged.set(group.id, target);
            }
            for (const option of group.options) {
                const existing: FilterOption | undefined = target.options.find((o: FilterOption) => o.key === option.key);
                if (existing) {
                    existing.values = {...existing.values, ...option.values};
                    existing.date = existing.date ?? option.date;
                } else {
                    target.options.push({...option, values: {...option.values}});
                }
            }
        }
    }
    const stable: FilterGroup | undefined = merged.get('versionsStable');
    const unstable: FilterGroup | undefined = merged.get('versionsUnstable');
    if (stable && unstable) {
        unstable.options = unstable.options.filter((o: FilterOption) => !stable.options.some((s: FilterOption) => s.key === o.key));
    }
    const groups: FilterGroup[] = [...merged.values()]
        .map((group: FilterGroup): FilterGroup => ({...group, options: sortOptions(group)}))
        .filter((group: FilterGroup): boolean => group.options.length > 0);
    const rank = (id: string): number => {
        const index: number = GROUP_ORDER.indexOf(id);
        return index < 0 ? GROUP_ORDER.length : index;
    };
    return groups.sort((a, b) => rank(a.id) - rank(b.id));
};

/**
 * Removes everything from a selection that the cards don't offer (any more).
 *
 * @param selection the selection
 * @param groups the cards
 * @returns the selection, or the same object if nothing had to go
 */
export const pruneSelection = (selection: Selection, groups: FilterGroup[]): Selection => {
    let changed = false;
    const pruned: Selection = {};
    for (const [id, keys] of Object.entries(selection)) {
        const group: FilterGroup | undefined = groups.find((g: FilterGroup) => g.id === id);
        const kept: string[] = keys.filter((key: string) => group?.options.some((o: FilterOption) => o.key === key));
        if (kept.length !== keys.length) {
            changed = true;
        }
        if (kept.length > 0) {
            pruned[id] = kept;
        }
    }
    return changed ? pruned : selection;
};

/**
 * Translates the selection into the values of one source. Inside a card the choices are alternatives, between cards
 * all have to apply.
 *
 * @param groups the cards
 * @param selection the selection
 * @param source the source
 * @returns the values per card, `null` if a card has choices but the source has none of them: nothing of the source
 * can match then
 */
export const resolveSelection = (groups: FilterGroup[], selection: Selection, source: SourceId): Selection | null => {
    const resolved: Selection = {};
    for (const [id, keys] of Object.entries(selection)) {
        if (keys.length === 0) {
            continue;
        }
        const group: FilterGroup | undefined = groups.find((g: FilterGroup) => g.id === id);
        const values: string[] = [];
        for (const key of keys) {
            const value: string | undefined = group?.options.find((o: FilterOption) => o.key === key)?.values[source];
            if (value !== undefined) {
                values.push(value);
            }
        }
        if (values.length === 0) {
            return null;
        }
        resolved[id] = values;
    }
    return resolved;
};

/**
 * @param text a title or an author
 * @returns the text without case and punctuation
 */
const plain = (text: string): string => text.toLowerCase().replace(/[^a-z0-9]/g, '');

/**
 * @param a a hit
 * @param b another hit
 * @returns `true` if both are the same project on different sources: same name and the same slug or an author in common
 */
export const sameProject = (a: SearchHit, b: SearchHit): boolean => {
    if (plain(a.title) === '' || plain(a.title) !== plain(b.title)) {
        return false;
    }
    if (plain(a.slug) === plain(b.slug)) {
        return true;
    }
    const authors: Set<string> = new Set(a.authors.map(plain));
    return b.authors.some((author: string) => authors.has(plain(author)));
};

/**
 * Adds hits to a list. A hit that is the same project as one of the list is joined into it.
 *
 * @param current the hits so far, not changed
 * @param incoming the new hits
 * @returns the hits with the new ones
 */
export const mergeHits = (current: SearchHit[], incoming: SearchHit[]): SearchHit[] => {
    const result: SearchHit[] = current.map((hit: SearchHit): SearchHit => ({...hit, sources: [...hit.sources]}));
    for (const hit of incoming) {
        const same: SearchHit | undefined = result.find((existing: SearchHit) => sameProject(existing, hit));
        if (!same) {
            result.push({...hit, sources: [...hit.sources]});
            continue;
        }
        for (const source of hit.sources) {
            if (!same.sources.some((s) => s.id === source.id)) {
                same.sources.push(source);
                same.downloads += hit.downloads;
            }
        }
        same.iconUrl = same.iconUrl ?? hit.iconUrl;
        same.summary = same.summary || hit.summary;
        same.updated = same.updated > hit.updated ? same.updated : hit.updated;
        same.created = same.created && same.created < hit.created ? same.created : (hit.created || same.created);
        for (const author of hit.authors) {
            if (!same.authors.some((a: string) => plain(a) === plain(author))) {
                same.authors.push(author);
            }
        }
    }
    return result;
};

/**
 * Takes the first of every list, then the second of every list, and so on.
 *
 * @param lists the lists
 * @returns all entries
 */
export const interleave = <T>(lists: T[][]): T[] => {
    const result: T[] = [];
    const longest: number = Math.max(0, ...lists.map((list: T[]) => list.length));
    for (let i = 0; i < longest; i++) {
        for (const list of lists) {
            if (i < list.length) {
                result.push(list[i]);
            }
        }
    }
    return result;
};

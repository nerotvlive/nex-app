import {ref, shallowReactive} from 'vue';
import {ipcInvoke} from '../api';
import {curseforgeSource} from './curseforgeSearchService';
import {modrinthSource} from './modrinthSearchService';
import {createZyndexSource, nexSource} from './nexSearchService';
import type {SearchSource} from './searchService';

/** The sources that are always there, in the order the page shows them. */
const BUILT_IN: readonly SearchSource[] = [nexSource, curseforgeSource, modrinthSource];

/** The sources of the search, in the order the page shows them: the built-in ones, then the indexes the user added. */
export const SEARCH_SOURCES: SearchSource[] = shallowReactive<SearchSource[]>([...BUILT_IN]);

/** A Zyndex 2 index the user added as search source. */
export interface AddedSource {
    /** The id, `zyndex-` and eight hex digits. */
    id: `zyndex-${string}`;
    /** The name the search shows. */
    name: string;
    /** The color of the badge as `#rrggbb`. */
    color: string;
    /** The address of its `index.json`. */
    url: string;
}

/** The indexes the user added, as the backend keeps them. */
export const addedSources = ref<AddedSource[]>([]);

/**
 * @param color a color as `#rrggbb`
 * @returns black or white, whichever reads better on the color
 */
export const textColorOn = (color: string): string => {
    const value: number = Number.parseInt(color.slice(1), 16);
    const light: number = 0.299 * ((value >> 16) & 255) + 0.587 * ((value >> 8) & 255) + 0.114 * (value & 255);
    return light > 150 ? '#000000' : '#ffffff';
};

/**
 * Takes a list of added indexes over into the sources of the search.
 *
 * @param list the added indexes
 */
const apply = (list: AddedSource[]): void => {
    addedSources.value = list;
    SEARCH_SOURCES.splice(BUILT_IN.length, SEARCH_SOURCES.length - BUILT_IN.length,
        ...list.map((source: AddedSource) => createZyndexSource(source.id, source.name, source.color, textColorOn(source.color))));
};

/**
 * Loads the indexes the user added; without the backend (in the browser) there are none.
 */
export const loadAddedSources = async (): Promise<void> => {
    try {
        apply(await ipcInvoke<AddedSource[]>('nex.sources'));
    } catch {
        apply([]);
    }
};

/**
 * Adds a Zyndex 2 index as search source; the backend loads it once first.
 *
 * @param name the name, empty for the title of the index
 * @param color the color as `#rrggbb`
 * @param url the address of its `index.json`
 * @returns the new source
 */
export const addSearchSource = async (name: string, color: string, url: string): Promise<AddedSource> => {
    const added: AddedSource = await ipcInvoke<AddedSource>('nex.addSource', {name: name.trim(), color, url: url.trim()});
    apply([...addedSources.value, added]);
    return added;
};

/**
 * @param id an added source
 * @param name the new name
 * @param color the new color as `#rrggbb`
 */
export const changeSearchSource = async (id: string, name: string, color: string): Promise<void> => {
    const changed: AddedSource = await ipcInvoke<AddedSource>('nex.changeSource', {id, name: name.trim(), color});
    apply(addedSources.value.map((source: AddedSource) => source.id === id ? changed : source));
};

/**
 * @param id an added source
 */
export const removeSearchSource = async (id: string): Promise<void> => {
    await ipcInvoke<boolean>('nex.removeSource', {id});
    apply(addedSources.value.filter((source: AddedSource) => source.id !== id));
};

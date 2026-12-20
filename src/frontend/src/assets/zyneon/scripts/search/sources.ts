import {curseforgeSource} from './curseforgeSearchService';
import {modrinthSource} from './modrinthSearchService';
import type {SearchSource} from './searchService';

/** The sources of the search, in the order the page shows them. */
export const SEARCH_SOURCES: readonly SearchSource[] = [curseforgeSource, modrinthSource];

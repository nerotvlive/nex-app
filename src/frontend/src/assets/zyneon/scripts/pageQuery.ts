import {inject, nextTick, watch} from "vue";
import {useRoute, useRouter, type LocationQuery} from "vue-router";
import {activeTabId, PAGE_STATE_PARAMS, TAB_PAGE} from "./tabs.ts";

/** The state of a page as parameters of its address, `undefined` for a parameter that isn't set. */
export type PageState = Record<string, string | undefined>;

/** What {@link usePageQuery} needs to know about a page. */
export interface PageQueryOptions {
    /** The path of the page, for example `/library`, its parameters are listed in `PAGE_STATE_PARAMS`. */
    path: string;
    /** @returns the state that is shown now */
    read: () => PageState;
    /**
     * Shows a state from the address. Only the parameters that are set are given, the page keeps the rest as it is.
     *
     * @param state the state of the address
     */
    apply: (state: PageState) => void;
}

/** What {@link usePageQuery} gives back to the page. */
export interface PageQuery {
    /**
     * Runs a change of the state that the user didn't choose (a fallback, a deleted instance), so the address is
     * replaced and the history of the tab gets no new entry.
     *
     * @param work the change
     */
    quietly: (work: () => void) => void;
}

/**
 * @param state a state
 * @returns the state without the parameters that aren't set, as text for a comparison
 */
const stateText = (state: PageState): string =>
    JSON.stringify(Object.entries(state).filter(([, value]) => value !== undefined).sort(([a], [b]) => a.localeCompare(b)));

/**
 * @param query the query of an address
 * @param keys  the parameters of the state
 * @returns the state the address holds
 */
const stateOf = (query: LocationQuery, keys: readonly string[]): PageState => {
    const state: PageState = {};
    for (const key of keys) {
        const value = query[key];
        const text = Array.isArray(value) ? value[0] : value;
        if (typeof text === "string") state[key] = text;
    }
    return state;
};

/**
 * Keeps the state of a page (the shown instance, the open section) in its address, so the back and forward history of
 * a tab steps through it and a tab opens with it again after a restart. A change of the user adds a page to the
 * history (`router.push`), a page that was opened without the state gets it added (`router.replace`). A step back or
 * forward gives the state of that address to `apply`. The page is kept per tab while other tabs are shown, so it only
 * follows the address while its own tab is the shown one.
 *
 * @param options the page
 * @returns ways to change the state without a new history entry
 */
export function usePageQuery(options: PageQueryOptions): PageQuery {
    const route = useRoute();
    const router = useRouter();
    const match = /^tab-(\d+):/.exec(inject(TAB_PAGE, null) ?? "");
    const ownTab: number | null = match ? Number(match[1]) : null;
    const keys: readonly string[] = PAGE_STATE_PARAMS[options.path] ?? [];
    const shown = (): boolean => route.path === options.path && (ownTab === null || activeTabId.value === ownTab);
    let replace = false;
    let scheduled = false;

    const write = () => {
        scheduled = false;
        const mode = replace;
        replace = false;
        if (!shown()) return;
        const state = options.read();
        if (stateText(state) === stateText(stateOf(route.query, keys))) return;
        const query: LocationQuery = {...route.query};
        for (const key of keys) delete query[key];
        for (const [key, value] of Object.entries(state)) if (value !== undefined) query[key] = value;
        const target = {path: route.path, query, hash: route.hash};
        void (mode ? router.replace(target) : router.push(target));
    };

    const schedule = (quiet: boolean) => {
        replace ||= quiet;
        if (scheduled) return;
        scheduled = true;
        void nextTick(write);
    };

    watch(() => route.fullPath, () => {
        if (!shown()) return;
        const state = stateOf(route.query, keys);
        if (Object.keys(state).length > 0) options.apply(state);
        schedule(true);
    }, {immediate: true});

    watch(() => stateText(options.read()), () => {
        if (shown()) schedule(false);
    }, {flush: "post"});

    return {
        quietly: (work: () => void) => {
            work();
            schedule(true);
        }
    };
}

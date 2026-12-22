import type {LocationQuery, RouteLocationNormalizedLoaded, Router} from "vue-router";

/**
 * Parameters the window puts into the address of its page. The backend loads the page again if one is missing
 * (`WebviewWindow`, page load event), so every navigation keeps them.
 */
export const WINDOW_PARAMS = ["borderless", "mode"];

/** Parameters that set up the frame of a window once; kept like the window parameters. */
export const FRAME_PARAMS = ["forceTitlebar", "hideTitlebar", "hideNavigation"];

/** Every parameter that stays in the address on every navigation; all others belong to one page. */
export const KEPT_PARAMS = [...WINDOW_PARAMS, ...FRAME_PARAMS];

/**
 * Reads parameters of the shown page and removes them from the address, so they are applied once and don't stick to
 * the tab or later navigations.
 *
 * @param router the router
 * @param route  the shown route
 * @param keys   the parameters the page handles
 * @returns the values of the parameters that were set, as text; empty if none of them was there
 */
export const takeQuery = (router: Router, route: RouteLocationNormalizedLoaded, keys: string[]): Record<string, string> => {
    const taken: Record<string, string> = {};
    for (const key of keys) {
        const value = route.query[key];
        if (typeof value === "string") {
            taken[key] = value;
        } else if (Array.isArray(value) && typeof value[0] === "string") {
            taken[key] = value[0];
        }
    }
    const present = keys.filter(key => route.query[key] !== undefined);
    if (present.length > 0) {
        const query: LocationQuery = {...route.query};
        for (const key of present) {
            delete query[key];
        }
        void router.replace({path: route.path, query, hash: route.hash});
    }
    return taken;
};

import {KEPT_PARAMS} from '../query';
import { createRouter, createWebHistory } from 'vue-router'
import type { RouteLocationNormalized, RouteRecordRaw } from 'vue-router'
import {DEFAULT_NEW_TAB_PAGE, newTabPage, rememberPage, startPage} from '../tabs';
import {isSetupFinished} from '../setup';
import Error404 from "../../../../pages/errors/Error404.vue";
import ErrorPage from "../../../../pages/errors/ErrorPage.vue";
import {WindowControls} from "../windowControls.ts";
import {ZyneonSettings} from "../settings.ts";

// The pages are loaded when they are opened first, so the start only loads what it shows (Three.js only comes with the skin pages).
const DashboardPage = () => import("../../../../pages/DashboardPage.vue");
const DiscoverPage = () => import("../../../../pages/DiscoverPage.vue");
const SkinLibraryPage = () => import("../../../../pages/SkinLibraryPage.vue");
const InstanceLibraryPage = () => import("../../../../pages/InstanceLibraryPage.vue");
const SettingsPage = () => import("../../../../pages/SettingsPage.vue");
const ToolsSettings = () => import("../../../../components/shared/settings/ToolsSettings.vue");
const ErrorGame = () => import("../../../../pages/errors/ErrorGame.vue");
const SetupPage = () => import("../../../../pages/SetupPage.vue");
const SkinEditor = () => import("../../../../components/skineditor/SkinEditor.vue");
const DownloadsPage = () => import("../../../../pages/DownloadsPage.vue");
const SearchPage = () => import("../../../../pages/SearchPage.vue");
const ResourcePage = () => import("../../../../pages/ResourcePage.vue");

const routes: Array<RouteRecordRaw> = [
    {
        path: '/',
        alias: '/start',
        name: 'index',
        meta: { title: 'Start' },
        component: SetupPage
    },
    {
        path: '/setup',
        name: 'setup',
        meta: { title: 'Setup' },
        component: SetupPage
    },
    {
        path: '/intro',
        redirect: '/setup'
    },
    {
        path: '/dashboard',
        name: 'Dashboard',
        meta: { title: 'Dashboard' },
        component: DashboardPage
    },
    {
        path: '/discover',
        name: 'Discover',
        meta: { title: 'Discover' },
        component: DiscoverPage
    },
    {
        path: '/library',
        name: 'Library',
        meta: { title: 'Library' },
        component: InstanceLibraryPage
    },
    {
        path: '/tools',
        name: 'Tools',
        meta: { title: 'Tools' },
        component: ToolsSettings
    },
    {
        path: '/skins',
        name: 'Skins',
        meta: { title: 'Skins' },
        component: SkinLibraryPage
    },
    {
        path: '/skineditor',
        name: 'Skin Editor',
        meta: { title: 'Skin Editor' },
        component: SkinEditor
    },
    {
        path: '/resource',
        name: 'Resource',
        meta: { title: 'Resource' },
        component: ResourcePage
    },
    {
        path: '/search',
        name: 'Search',
        meta: { title: 'Search' },
        component: SearchPage
    },
    {
        path: '/downloads',
        alias: '/download',
        name: 'Downloads',
        meta: { title: 'Downloads' },
        component: DownloadsPage
    },
    {
        path: '/settings',
        name: 'Settings',
        meta: { title: 'Settings' },
        component: SettingsPage
    },
    {
        path: '/error',
        name: 'Unknown Error',
        meta: { title: 'Unknown Error' },
        component: ErrorPage
    },
    {
        path: '/errorgame',
        name: 'LEGACY DEFENDER',
        meta: { title: 'LEGACY DEFENDER' },
        component: ErrorGame
    },
    {
        path: '/:pathMatch(.*)*',
        name: 'Error: 404',
        meta: { title: 'Error 404' },
        component: Error404
    }
]

/**
 * The page NEX App opens with: the start page chosen in the settings (see `startPage` in tabs.ts), if it exists.
 */
function resolvedStartPage(router: ReturnType<typeof createRouter>): string {
    const page = startPage();
    if (router.resolve(page).name !== 'Error: 404') return page;
    const fallback = newTabPage();
    return router.resolve(fallback).name === 'Error: 404' ? DEFAULT_NEW_TAB_PAGE : fallback;
}

/**
 * @param to a route
 * @returns the route as path with its query, without the parameters of the window
 */
function pageOf(to: RouteLocationNormalized): string {
    const query = new URLSearchParams();
    for (const [key, value] of Object.entries(to.query)) {
        if (KEPT_PARAMS.includes(key)) continue;
        for (const entry of Array.isArray(value) ? value : [value]) {
            if (entry !== null && entry !== undefined) query.append(key, entry);
        }
    }
    const text = query.toString();
    return text ? to.path + '?' + text : to.path;
}

/**
 * Creates the router of the main window. It keeps the window and frame parameters (`KEPT_PARAMS`) when navigating, every
 * other parameter belongs to one page and is dropped on the next navigation (pages remove the ones they handled with
 * `takeQuery`). `/` sends the user to the setup until it is finished, afterwards to the chosen start page; every
 * other page is remembered for the start page choice "last page".
 */
export function createPrimaryRouter() {
    const router = createRouter({
        history: createWebHistory(),
        routes
    });

    router.beforeEach((to, from) => {
        const missing = KEPT_PARAMS.filter(key => from.query[key] !== undefined && to.query[key] === undefined);
        if (missing.length > 0) {
            return {
                ...to,
                query: { ...to.query, ...Object.fromEntries(missing.map(key => [key, from.query[key]])) }
            }
        }
    });

    router.beforeEach((to) => {
        if (to.name !== 'index') return;
        if (isSetupFinished()) {
            const start = router.resolve(resolvedStartPage(router));
            return {path: start.path, query: {...start.query, ...to.query}, hash: start.hash, replace: true};
        }
        return {path: '/setup', query: to.query, replace: true};
    });

    router.afterEach((to) => {
        if (to.name !== 'Error: 404' && !to.path.startsWith('/error')) rememberPage(pageOf(to));
        const defaultTitle = 'NEX App';
        const title = to.meta.title as string | undefined;
        document.title = title ? `${title} (primary) - ${defaultTitle}` : defaultTitle;

        if(ZyneonSettings.isMenuExpanded) {
            if (window.hideNotifications) {
                window.hideNotifications();
            }
        }

        WindowControls.pageLoadEvent();
    })

    return router;
}
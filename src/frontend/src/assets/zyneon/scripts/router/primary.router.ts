import { createRouter, createWebHistory } from 'vue-router'
import type { RouteRecordRaw } from 'vue-router'
import DashboardPage from "../../../../pages/DashboardPage.vue";
import DiscoverPage from "../../../../pages/DiscoverPage.vue";
import SkinLibraryPage from "../../../../pages/SkinLibraryPage.vue";
import InstanceLibraryPage from "../../../../pages/InstanceLibraryPage.vue";
import SettingsPage from "../../../../pages/SettingsPage.vue";
import ToolsSettings from "../../../../components/shared/settings/ToolsSettings.vue";
import Error404 from "../../../../pages/errors/Error404.vue";
import ErrorPage from "../../../../pages/errors/ErrorPage.vue";
import {WindowControls} from "../windowControls.ts";
import ErrorGame from "../../../../pages/errors/ErrorGame.vue";
import StartPage from "../../../../pages/StartPage.vue";
import DesktopIntro from "../../../../components/shared/DesktopIntro.vue";
import {ZyneonSettings} from "../settings.ts";
import SkinEditor from "../../../../components/skineditor/SkinEditor.vue";
import DownloadsPage from "../../../../pages/DownloadsPage.vue";
import SearchPage from "../../../../pages/SearchPage.vue";
import ResourcePage from "../../../../pages/ResourcePage.vue";

const routes: Array<RouteRecordRaw> = [
    {
        path: '/',
        alias: '/start',
        name: 'index',
        meta: { title: 'Start' },
        component: StartPage
    },
    {
        path: '/intro',
        name: 'intro',
        meta: { title: 'Intro' },
        component: DesktopIntro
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

const SETUP_FINISHED_KEY = "nexapp.neo.settings.setup.finished";
const START_PAGE_KEY = "nexapp.neo.settings.general.startpage";
const DEFAULT_START_PAGE = "/dashboard";

/**
 * Parameters the window puts into the address of its page. The backend loads the page again if one is missing
 * (`WebviewWindow`, page load event), so every navigation keeps them, also one to an address with a query of its own.
 */
const WINDOW_PARAMS = ['borderless', 'mode'];

/**
 * The page NEX App opens with: the start page chosen in the settings, if it exists.
 */
function startPage(router: ReturnType<typeof createRouter>): string {
    const page = localStorage.getItem(START_PAGE_KEY);
    if (!page || page === '/' || page.startsWith('/intro')) return DEFAULT_START_PAGE;
    return router.resolve(page).name === 'Error: 404' ? DEFAULT_START_PAGE : page;
}

/**
 * Creates the router of the main window. It keeps the query parameters of the window when navigating, and the start
 * page sends the user to the intro until the setup is finished, afterwards to the chosen start page.
 */
export function createPrimaryRouter() {
    const router = createRouter({
        history: createWebHistory(),
        routes
    });

    router.beforeEach((to, from) => {
        if (Object.keys(from.query).length > 0 && Object.keys(to.query).length === 0) {
            return {
                ...to,
                query: { ...from.query, ...to.query }
            }
        }
        const missing = WINDOW_PARAMS.filter(key => from.query[key] !== undefined && to.query[key] === undefined);
        if (missing.length > 0) {
            return {
                ...to,
                query: { ...to.query, ...Object.fromEntries(missing.map(key => [key, from.query[key]])) }
            }
        }
    });

    router.beforeEach((to) => {
        if (to.path !== '/') return;
        if (localStorage.getItem(SETUP_FINISHED_KEY) === "true") {
            if (!localStorage.getItem(START_PAGE_KEY)) localStorage.setItem(START_PAGE_KEY, DEFAULT_START_PAGE);
            return {path: startPage(router), query: to.query, replace: true};
        }
        if (to.query.intro !== 'skip' && to.query.skip !== 'true') {
            return {path: '/intro', query: to.query, replace: true};
        }
    });

    router.afterEach((to) => {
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
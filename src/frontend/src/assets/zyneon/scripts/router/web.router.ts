import { createRouter, createWebHistory } from 'vue-router'
import type { RouteRecordRaw } from 'vue-router'
import DashboardPage from "../../../../pages/DashboardPage.vue";
import SettingsPage from "../../../../pages/SettingsPage.vue";
import Error404 from "../../../../pages/errors/Error404.vue";
import StartPage from "../../../../pages/StartPage.vue";
import {ZyneonSettings} from "../settings.ts";
import InstallSettings from "../../../../components/shared/settings/InstallSettings.vue";
import SkinLibraryPage from "../../../../pages/SkinLibraryPage.vue";

const routes: Array<RouteRecordRaw> = [
    {
        path: '/download',
        alias: '/downloads',
        name: 'download',
        meta: { title: 'Download' },
        component: InstallSettings
    },
    {
        path: '/',
        name: 'index',
        meta: { title: 'Start' },
        component: StartPage
    },
    {
        path: '/dashboard',
        alias: '/start',
        name: 'Dashboard',
        meta: { title: 'Dashboard' },
        component: DashboardPage
    },
    {
        path: '/skins',
        alias: '/skineditor',
        name: 'Skin Library',
        meta: { title: 'Skin Library' },
        component: SkinLibraryPage
    },
    {
        path: '/settings',
        name: 'Settings',
        meta: { title: 'Settings' },
        component: SettingsPage
    },
    {
        path: '/:pathMatch(.*)*',
        name: 'Error: 404',
        meta: { title: 'Error 404' },
        component: Error404
    }
]

/** Creates the router of the web version with the pages that are available there. */
export function createWebRouter() {
    const router = createRouter({
        history: createWebHistory(),
        routes
    });

    router.afterEach((to) => {
        const defaultTitle = 'NEX App';
        const title = to.meta.title as string | undefined;
        document.title = title ? `${title} - ${defaultTitle} Web` : defaultTitle;

        if(ZyneonSettings.isMenuExpanded) {
            if (window.hideNotifications) {
                window.hideNotifications();
            }
            if (window.hideFriends) {
                window.hideFriends();
            }
        }
    })

    return router;
}
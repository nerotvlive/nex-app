import { createRouter, createWebHistory } from 'vue-router'
import type { RouteRecordRaw } from 'vue-router'
import DesktopDashboard from "../../../../pages/DesktopDashboard.vue";
import DesktopSettings from "../../../../pages/DesktopSettings.vue";
import Error404 from "../../../../pages/errors/Error404.vue";
import DesktopIndex from "../../../../pages/DesktopIndex.vue";
import {ZyneonSettings} from "../settings.ts";
import InstallSettings from "../../../../components/shared/settings/InstallSettings.vue";
import DesktopSkins from "../../../../pages/DesktopSkins.vue";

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
        component: DesktopIndex
    },
    {
        path: '/dashboard',
        alias: '/start',
        name: 'Dashboard',
        meta: { title: 'Dashboard' },
        component: DesktopDashboard
    },
    {
        path: '/skins',
        alias: '/skineditor',
        name: 'Skin Library',
        meta: { title: 'Skin Library' },
        component: DesktopSkins
    },
    {
        path: '/settings',
        name: 'Settings',
        meta: { title: 'Settings' },
        component: DesktopSettings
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
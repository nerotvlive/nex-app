import { createRouter, createWebHistory } from 'vue-router'
import type { RouteRecordRaw } from 'vue-router'
import Error404 from "../../../../pages/errors/Error404.vue";
import {ZyneonSettings} from "../settings.ts";

// The pages are loaded when they are opened first, so the start only loads what it shows (Three.js only comes with the skin pages).
const DashboardPage = () => import("../../../../pages/DashboardPage.vue");
const SettingsPage = () => import("../../../../pages/SettingsPage.vue");
const InstallSettings = () => import("../../../../components/shared/settings/InstallSettings.vue");
const SkinEditor = () => import("../../../../components/skineditor/SkinEditor.vue");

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
        redirect: '/dashboard'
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
        name: 'Skin Editor',
        meta: { title: 'Skin Editor' },
        component: SkinEditor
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
        }
    })

    return router;
}
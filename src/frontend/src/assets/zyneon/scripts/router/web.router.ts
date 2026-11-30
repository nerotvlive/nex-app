import { createRouter, createWebHistory } from 'vue-router'
import type { RouteRecordRaw } from 'vue-router'
import DesktopDashboard from "../../../../pages/DesktopDashboard.vue";
import DesktopSettings from "../../../../pages/DesktopSettings.vue";
import Error404 from "../../../../pages/errors/Error404.vue";
import DesktopIndex from "../../../../pages/DesktopIndex.vue";
import DesktopIntro from "../../../../components/shared/DesktopIntro.vue";
import LoadingScreen from "../../../../components/shared/desktopelements/LoadingScreen.vue";
import {ZyneonSettings} from "../settings.ts";
import SkinEditor from "../../../../components/skineditor/SkinEditor.vue";
import DownloadPage from "../../../../components/shared/web/DownloadPage.vue";

const routes: Array<RouteRecordRaw> = [
    {
        path: '/download',
        alias: '/downloads',
        name: 'download',
        meta: { title: 'Download' },
        component: DownloadPage
    },
    {
        path: '/loader',
        name: 'loader',
        meta: { title: 'Loading...' },
        component: LoadingScreen
    },
    {
        path: '/',
        alias: '/start',
        name: 'index',
        meta: { title: 'Start' },
        component: DesktopIndex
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
        component: DesktopDashboard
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
        component: DesktopSettings
    },
    {
        path: '/:pathMatch(.*)*',
        name: 'Error: 404',
        meta: { title: 'Error 404' },
        component: Error404
    }
]

export function createWebRouter() {
    const router = createRouter({
        history: createWebHistory(),
        routes
    });

    router.afterEach((to) => {
        const defaultTitle = 'NEX App';
        const title = to.meta.title as string | undefined;
        document.title = title ? `${title} - Web ${defaultTitle}` : defaultTitle;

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
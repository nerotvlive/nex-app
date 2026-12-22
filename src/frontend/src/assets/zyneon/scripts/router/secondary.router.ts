import { createRouter, createWebHistory } from 'vue-router'
import type { RouteRecordRaw } from 'vue-router'
import ErrorPage from "../../../../pages/errors/ErrorPage.vue";
import SettingsPage from "../../../../pages/SettingsPage.vue";
import InstanceLibraryPage from "../../../../pages/InstanceLibraryPage.vue";
import ToolsSettings from "../../../../components/shared/settings/ToolsSettings.vue";
import {WindowControls} from "../windowControls.ts";
import ErrorGame from "../../../../pages/errors/ErrorGame.vue";
import Error404 from "../../../../pages/errors/Error404.vue";
import Error501 from "../../../../pages/errors/Error501.vue";
import SkinLibraryPage from "../../../../pages/SkinLibraryPage.vue";
import SkinEditor from "../../../../components/skineditor/SkinEditor.vue";
import DownloadsPage from "../../../../pages/DownloadsPage.vue";
import ZyndexManagerPage from "../../../../pages/ZyndexManagerPage.vue";

const routes: Array<RouteRecordRaw> = [
    {
        path: '/',
        name: 'Root',
        meta: { title: 'Root' },
        component: ErrorPage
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
        path: '/zyndex',
        name: 'Zyndex Manager',
        meta: { title: 'Zyndex Manager' },
        component: ZyndexManagerPage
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
        path: '/501',
        name: 'Error: 501',
        meta: { title: 'Error 501' },
        component: Error501
    },
    {
        path: '/:pathMatch(.*)*',
        name: 'Error: 404',
        meta: { title: 'Error 404' },
        component: Error404
    }
]

/** Creates the router of secondary windows, for example the skin editor window. */
export function createSecondaryRouter() {
    const router = createRouter({
        history: createWebHistory(),
        routes
    });

    router.afterEach((to) => {
        const defaultTitle = 'NEX App';
        const title = to.meta.title as string | undefined;
        document.title = title ? `${title} (secondary) - ${defaultTitle}` : defaultTitle;
        WindowControls.pageLoadEvent();
    })

    return router;
}
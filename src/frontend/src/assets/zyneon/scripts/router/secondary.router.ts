import { createRouter, createWebHistory } from 'vue-router'
import type { RouteRecordRaw } from 'vue-router'
import ErrorPage from "../../../../pages/errors/ErrorPage.vue";
import {WindowControls} from "../windowControls.ts";
import Error404 from "../../../../pages/errors/Error404.vue";
import Error501 from "../../../../pages/errors/Error501.vue";

// The pages are loaded when they are opened first, so the start only loads what it shows (Three.js only comes with the skin pages).
const SettingsPage = () => import("../../../../pages/SettingsPage.vue");
const InstanceLibraryPage = () => import("../../../../pages/InstanceLibraryPage.vue");
const ToolsSettings = () => import("../../../../components/shared/settings/ToolsSettings.vue");
const ErrorGame = () => import("../../../../pages/errors/ErrorGame.vue");
const SkinLibraryPage = () => import("../../../../pages/SkinLibraryPage.vue");
const SkinEditor = () => import("../../../../components/skineditor/SkinEditor.vue");
const DownloadsPage = () => import("../../../../pages/DownloadsPage.vue");
const ZyndexManagerPage = () => import("../../../../pages/ZyndexManagerPage.vue");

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
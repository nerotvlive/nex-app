import {onActivated, onDeactivated, onMounted, onUnmounted, ref, watch, watchEffect} from "vue";
import {useI18n} from "vue-i18n";
import {useRoute} from "vue-router";
import {hasBackend, ipcInvoke} from "./api";

/** What may be shown in Discord. */
export interface DiscordOptions {
    /** Shows the page of the app, otherwise only that NEX App is open. */
    showPage: boolean;
    /** Shows the name and version of the played instance, otherwise only "Minecraft". */
    showGame: boolean;
    /** Shows how long the app is open or the game runs. */
    showTime: boolean;
}

/** Whether the Rich Presence is available and what it shares. */
export interface DiscordStatus {
    /** `true` if this build has a Discord application id. */
    available: boolean;
    /** `true` if the presence is switched on. */
    enabled: boolean;
    /** What may be shared, `null` if it isn't available. */
    options: DiscordOptions | null;
}

/** The pages that have their own text in Discord, by path; other pages show "In NEX App". */
const PAGES: Record<string, string> = {
    "/dashboard": "dashboard",
    "/discover": "discover",
    "/search": "search",
    "/resource": "resource",
    "/library": "library",
    "/skins": "skins",
    "/skineditor": "skinEditor",
    "/downloads": "downloads",
    "/settings": "settings",
    "/setup": "setup"
};

/** How long the page waits before it reports a change, quick clicks through pages are merged. */
const REPORT_DELAY = 600;

/** The second line of the presence a page set, for example the name of the shown instance. */
const pageState = ref<string | null>(null);

/**
 * @returns whether the Rich Presence is available and what it shares
 */
export const discordStatus = async (): Promise<DiscordStatus> => {
    if (!hasBackend()) return {available: false, enabled: false, options: null};
    return ipcInvoke<DiscordStatus>("discord.status", {});
};

/**
 * @param enabled `true` to show the activity in Discord
 * @returns the new status
 */
export const setDiscordEnabled = (enabled: boolean): Promise<DiscordStatus> => ipcInvoke<DiscordStatus>("discord.setEnabled", {enabled});

/**
 * @param options what may be shared, missing fields stay as they are
 * @returns the new status
 */
export const setDiscordOptions = (options: Partial<DiscordOptions>): Promise<DiscordStatus> => ipcInvoke<DiscordStatus>("discord.setOptions", options);

/**
 * Shows a text as the second line of the presence while the calling page is shown, for example the name of the
 * instance or of the project. Pages kept alive in tabs set it again when they are shown again.
 *
 * @param text gives the text, `null` for none
 */
export function useDiscordState(text: () => string | null | undefined) {
    let active = true;
    const stop = watchEffect(() => {
        if (active) pageState.value = text() ?? null;
    });
    onActivated(() => {
        active = true;
        pageState.value = text() ?? null;
    });
    const leave = () => {
        active = false;
        pageState.value = null;
    };
    onDeactivated(leave);
    onUnmounted(() => {
        stop();
        leave();
    });
}

/**
 * Reports the page of the window to the Discord Rich Presence: on every change of the page or of its second line, when
 * the window gets the focus (so Discord follows the window used last) and, in the main window, the texts of the game
 * in the language of the app. The window forgets its page when it closes. Call it once in the frame of a window.
 *
 * @param main `true` in the main window, which also sends the texts
 */
export function useDiscordReporting(main: boolean) {
    if (!hasBackend()) return;
    const {t, locale} = useI18n();
    const route = useRoute();
    let timer: ReturnType<typeof setTimeout> | undefined;

    const report = () => {
        clearTimeout(timer);
        const key = PAGES[route.path];
        const details = key ? t("discord.pages." + key) : t("discord.idle");
        void ipcInvoke("discord.page", {details, state: key ? pageState.value : null}).catch(() => undefined);
    };
    const schedule = () => {
        clearTimeout(timer);
        timer = setTimeout(report, REPORT_DELAY);
    };
    const sendTexts = () => {
        // vue-i18n fills {name}, {version} and {loader} itself; passing them back keeps the placeholders for the backend.
        const placeholders = {name: "{name}", version: "{version}", loader: "{loader}"};
        void ipcInvoke("discord.texts", {
            idle: t("discord.idle"),
            playing: t("discord.playing", placeholders),
            playingHidden: t("discord.playingHidden"),
            gameState: t("discord.gameState", placeholders)
        }).catch(() => undefined);
    };
    const leave = () => {
        void ipcInvoke("discord.clearPage", {}).catch(() => undefined);
    };

    watch(() => [route.path, pageState.value, locale.value], schedule);
    if (main) watch(locale, sendTexts);
    onMounted(() => {
        if (main) sendTexts();
        schedule();
        window.addEventListener("focus", report);
        window.addEventListener("beforeunload", leave);
    });
    onUnmounted(() => {
        clearTimeout(timer);
        window.removeEventListener("focus", report);
        window.removeEventListener("beforeunload", leave);
    });
}

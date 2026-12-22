import { ref, watch } from "vue";
import { getApplicationStatus, useApplicationStatus } from "../status.ts";
import { ZyneonSettings } from "../../settings.ts";
import {i18n} from "../../lang";
import {getLogger} from "../../logger.ts";
import {hasBackend, ipcInvoke} from "../../api.ts";

const t = i18n.global.t;

/** A notification. Notifications with an id ending in `-undismissable` are made by the frontend itself. */
export interface NotificationItem {
    header: string;
    text: string;
    footer: string;
    timestamp: string | number;
    type: string;
    dismissable: boolean;
    id: string;
    /** When the backend forgets the notification, in milliseconds. Only set for stored server notifications. */
    expires?: number;
    /** How often an error of the type `log` occurred. */
    count?: number;
    /** For messages of the app: the name of their texts `notifications.<i18n>.*`, shown in the language of the app. */
    i18n?: string;
    /** The values for those texts. */
    params?: Record<string, string>;
}

/** All notifications by category, `scheme` is `dummy` while the backend can't be reached. */
export interface NotificationData {
    announcements: NotificationItem[];
    news: NotificationItem[];
    warnings: NotificationItem[];
    errors: NotificationItem[];
    scheme: string;
}

const dummyNotificationData: NotificationData = {
    announcements: [],
    news: [],
    warnings: [
        {
            header: t("panels.notifications.connecting.title"),
            text: t("panels.notifications.connecting.text"),
            footer: t("panels.notifications.connecting.footer"),
            timestamp: Date.now().toString(),
            type: "offline",
            dismissable: false,
            id: "dummy-connecting-warning-undismissable"
        }
    ],
    errors: [],
    scheme: "dummy"
};

declare global {
    interface Window {
        nexNotificationsChanged?: () => void;
    }
}

/** How often the notifications are loaded from the server, in milliseconds. */
export const NOTIFICATION_REFRESH_INTERVAL = 3 * 60 * 1000;
/** How soon loading is tried again while the backend can't be reached, in milliseconds. */
export const NOTIFICATION_RETRY_INTERVAL = 60 * 1000;

await getApplicationStatus();
const status = useApplicationStatus();
const notificationData = ref<NotificationData>(dummyNotificationData);
let refreshTimer: number | undefined;

function hasWarning(data: NotificationData, id: string): boolean {
    return data.warnings.some((item) => item.id === id);
}

function withLocalWarnings(data: NotificationData): NotificationData {
    const applicationStatus = status.value;
    if(applicationStatus.status !== "error") {
        if(applicationStatus.version.update) {
            data.announcements.push({
                header: t("overlay.updater.title"),
                text: t("overlay.updater.text"),
                footer: "",
                timestamp: Date.now().toString(),
                type: "nexapp-update",
                dismissable: false,
                id: "update-announcement-undismissable." + applicationStatus.version.latest
            });
        }

        if (ZyneonSettings.isDev && !hasWarning(data, "dev-mode-active-warning-undismissable")) {
            data.warnings.push({
                header: t("panels.notifications.devMode.title"),
                text: t("panels.notifications.devMode.text"),
                footer: t("panels.notifications.devMode.footer"),
                timestamp: Date.now().toString(),
                type: "offline",
                dismissable: false,
                id: "dev-mode-active-warning-undismissable"
            });
        }

        if (applicationStatus.version.type !== "stable" && !hasWarning(data, "unstable-nex-app-version-warning-undismissable")) {
            data.warnings.push({
                header: t("panels.notifications.unstableBuild.title"),
                text: t("panels.notifications.unstableBuild.text"),
                footer: `${applicationStatus.version.number}-${applicationStatus.version.type}.${applicationStatus.version.build}`,
                timestamp: applicationStatus.version.build,
                type: "offline",
                dismissable: false,
                id: "unstable-nex-app-version-warning-undismissable"
            });
        }
    } else {
        data = {
            announcements: [],
            news: [],
            warnings: [
                {
                    header: t("panels.notifications.browser.title"),
                    text: t("panels.notifications.browser.text"),
                    footer: t("panels.notifications.browser.footer"),
                    timestamp: "1795997407000",
                    type: "online",
                    dismissable: false,
                    id: "dummy-browser-warning-undismissable"
                }
            ],
            errors: [],
            scheme: "dummy"
        };
    }

    return data;
}

function scheduleRefresh(): void {
    window.clearTimeout(refreshTimer);
    const delay = notificationData.value.scheme === "dummy" ? NOTIFICATION_RETRY_INTERVAL : NOTIFICATION_REFRESH_INTERVAL;
    if (delay <= 0) return;
    refreshTimer = window.setTimeout(() => void refreshNotificationData(), delay);
}

/**
 * Loads the notifications from the server through the backend, which stores them with an expiry stamp.
 */
export async function refreshNotificationData(): Promise<NotificationData> {
    const data = await fetchNotificationData(true);
    if (data.scheme !== "dummy" || notificationData.value.scheme === "dummy") {
        notificationData.value = withLocalWarnings(data);
    }
    scheduleRefresh();
    return notificationData.value;
}

/**
 * @returns the current notifications, loaded first if they weren't yet
 */
export async function getNotificationData(): Promise<NotificationData> {
    if (notificationData.value.scheme === "dummy" && refreshTimer === undefined) {
        return refreshNotificationData();
    }
    return notificationData.value;
}

/**
 * @returns the shared reactive notifications
 */
export function useNotificationData() {
    return notificationData;
}

/**
 * Shows the notifications the backend already has, without contacting the server. The backend calls this through
 * `window.nexNotificationsChanged` when a notification changed, for example when an error was logged.
 */
export async function reloadNotificationData(): Promise<NotificationData> {
    const data = await fetchNotificationData(false);
    if (data.scheme !== "dummy") notificationData.value = withLocalWarnings(data);
    return notificationData.value;
}

let reloadQueued = false;

watch(() => [status.value.version.update, status.value.version.latest], () => {
    if (notificationData.value.scheme !== "dummy") void reloadNotificationData();
});

window.nexNotificationsChanged = () => {
    if (reloadQueued) return;
    reloadQueued = true;
    window.setTimeout(() => {
        reloadQueued = false;
        void reloadNotificationData();
    }, 250);
};

async function fetchNotificationData(fromServer: boolean): Promise<NotificationData> {
    let notificationData_: NotificationData = dummyNotificationData;
    if (!hasBackend()) return notificationData_;
    try {
        notificationData_ = await ipcInvoke<NotificationData>(fromServer ? "notifications.fetch" : "notifications.get");
    } catch (error) {
        getLogger('Notifications').warn("Could not load notification data:", error);
    }
    return notificationData_;
}

/** The categories of notifications. */
export type NotificationCategoryKey = "errors" | "warnings" | "announcements" | "news";

/** The categories in display order. */
export const notificationCategories: NotificationCategoryKey[] = ["errors", "warnings", "announcements", "news"];

const DISMISSED_STORAGE_KEY = "zyn:dismissed-notifications";
const SEEN_STORAGE_KEY = "zyn:seen-notifications";

function loadIds(key: string): Set<string> {
    try {
        const parsed = JSON.parse(localStorage.getItem(key) ?? "[]");
        return Array.isArray(parsed) ? new Set(parsed.map(String)) : new Set();
    } catch {
        return new Set();
    }
}

function saveIds(key: string, ids: Set<string>): void {
    try {
        localStorage.setItem(key, JSON.stringify([...ids]));
    } catch {
        getLogger('Notifications').warn("Could not save notification state");
    }
}

/** The ids of dismissed notifications, kept in localStorage. */
export const dismissedNotificationIds = ref<Set<string>>(loadIds(DISMISSED_STORAGE_KEY));
/** The keys of notifications the user has seen, kept in localStorage. */
export const seenNotificationIds = ref<Set<string>>(loadIds(SEEN_STORAGE_KEY));
/**
 * The keys of notifications that are new since the panel was opened, highlighted until {@link clearFreshNotifications}.
 */
export const freshNotificationIds = ref<Set<string>>(new Set());

/**
 * @returns a key for a notification, its id or header and time if it has none
 */
export function notificationKey(item: NotificationItem): string {
    return item.id || `${item.header}|${item.timestamp}`;
}

/** Hides a dismissable notification for good. */
export function dismissNotification(item: NotificationItem): void {
    if (!item.dismissable || !item.id) return;
    const next = new Set(dismissedNotificationIds.value);
    next.add(item.id);
    dismissedNotificationIds.value = next;
    saveIds(DISMISSED_STORAGE_KEY, next);
}

/**
 * @returns the notifications without dismissed ones and without duplicates of the same id (the last one wins)
 */
export function visibleNotifications(items: NotificationItem[] = []): NotificationItem[] {
    const deduped: NotificationItem[] = [];
    for (const item of items) {
        if (item.id) {
            const existingIndex = deduped.findIndex((existing) => existing.id === item.id);
            if (existingIndex !== -1) deduped.splice(existingIndex, 1);
        }
        deduped.push(item);
    }
    return deduped.filter((item) => !(item.dismissable && item.id && dismissedNotificationIds.value.has(item.id)));
}

/** Marks all visible notifications as seen, those not seen before become fresh. */
export function markNotificationsSeen(data: NotificationData): void {
    const next = new Set(notificationCategories.flatMap((key) => visibleNotifications(data[key]).map(notificationKey)));
    const fresh = [...next].filter((key) => !seenNotificationIds.value.has(key) && !freshNotificationIds.value.has(key));
    if (fresh.length) freshNotificationIds.value = new Set([...freshNotificationIds.value, ...fresh]);
    if (next.size === seenNotificationIds.value.size && [...next].every((key) => seenNotificationIds.value.has(key))) return;
    seenNotificationIds.value = next;
    saveIds(SEEN_STORAGE_KEY, next);
}

/** Removes the highlight of all fresh notifications. */
export function clearFreshNotifications(): void {
    if (freshNotificationIds.value.size) freshNotificationIds.value = new Set();
}

/**
 * @returns `true` if one of the notifications is fresh
 */
export function hasFreshNotifications(items: NotificationItem[]): boolean {
    return items.some((item) => freshNotificationIds.value.has(notificationKey(item)));
}

/**
 * @returns the first category with a notification the user hasn't seen, `null` if all are seen
 */
export function unseenNotificationCategory(data: NotificationData): NotificationCategoryKey | null {
    return notificationCategories.find((key) => visibleNotifications(data[key]).some((item) => !seenNotificationIds.value.has(notificationKey(item)))) ?? null;
}

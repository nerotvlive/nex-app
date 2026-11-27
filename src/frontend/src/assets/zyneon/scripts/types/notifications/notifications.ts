import { ref } from "vue";
import { getApplicationStatus } from "../status.ts";
import { ZyneonSettings } from "../../settings.ts";
import {i18n} from "../../lang";

const t = i18n.global.t;

export interface NotificationItem {
    header: string;
    text: string;
    footer: string;
    timestamp: string;
    type: string;
    dismissable: boolean;
    id: string;
}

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

const applicationStatus = await getApplicationStatus();
const notificationData = ref<NotificationData>(dummyNotificationData);

function hasWarning(id: string): boolean {
    return notificationData.value.warnings.some((item) => item.id === id);
}

export async function getNotificationData(): Promise<NotificationData> {
    if (notificationData.value.scheme === "dummy") {
        notificationData.value = await fetchNotificationData();
    }

    const notificationData_ = notificationData.value;

    if (ZyneonSettings.isDev && !hasWarning("dev-mode-active-warning-undismissable")) {
        notificationData_.warnings.push({
            header: t("panels.notifications.devMode.title"),
            text: t("panels.notifications.devMode.text"),
            footer: t("panels.notifications.devMode.footer"),
            timestamp: Date.now().toString(),
            type: "offline",
            dismissable: false,
            id: "dev-mode-active-warning-undismissable"
        });
    }

    if (applicationStatus.version.type !== "stable" && !hasWarning("unstable-nex-app-version-warning-undismissable")) {
        notificationData_.warnings.push({
            header: t("panels.notifications.unstableBuild.title"),
            text: t("panels.notifications.unstableBuild.text"),
            footer: `${applicationStatus.version.number}-${applicationStatus.version.type}.${applicationStatus.version.build}`,
            timestamp: applicationStatus.version.build,
            type: "offline",
            dismissable: false,
            id: "unstable-nex-app-version-warning-undismissable"
        });
    }

    return notificationData_;
}

async function fetchNotificationData(): Promise<NotificationData> {
    let notificationData_: NotificationData = dummyNotificationData;
    try {
        const response = await fetch("api/notifications/fetch");
        if (!response.ok) throw new Error("Could not establish connection to the metadata server");
        notificationData_ = await response.json();
    } catch (error) {
        console.error("Could not load notification data:", error);
    }
    return notificationData_;
}
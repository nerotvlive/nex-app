import {ref} from "vue";
import {getApplicationStatus} from "../status.ts";
import {ZyneonSettings} from "../../settings.ts";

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

const dummyNotificationData = {
    announcements: [],
    news: [],
    warnings: [
        {
            header: "You aren't connected to the metadata server",
            text: "Please wait while the NEX App is trying to connect to the metadata server. If this takes too long, please try to restart the application.",
            footer: "Connecting...",
            timestamp: "now",
            type: "offline",
            dismissable: false,
            id: "fallback-connecting-dummy-notification"
        }
    ],
    errors: [],
    scheme: "dummy"
};

const applicationStatus = await getApplicationStatus();
const notificationData = ref<NotificationData>(dummyNotificationData);
export async function getNotificationData(): Promise<NotificationData> {
    if(notificationData.value.scheme === 'dummy') {
        notificationData.value = await fetchNotificationData();
    }

    let notificationData_ = notificationData.value;

    if(ZyneonSettings.isDev) {
        notificationData_.warnings.push({
            header: "Dev mode active",
            text: "You are using the dev mode of the NEX Application. This isn't meant for production use - be careful.",
            footer: "Restart the app without the dev/debug flag to disable",
            timestamp: Date.now().toString(),
            type: "offline",
            dismissable: false,
            id: "dev-mode-active-warning-undismissable"
        })
    }

    if(applicationStatus.version.type !== "stable") {
        notificationData_.warnings.push({
            header: "Unstable NEX App build",
            text: "You are using an unstable build of the NEX Application. Please report any issues you encounter and expect bugs and instability.",
            footer: applicationStatus.version.number+"-"+applicationStatus.version.type+"."+applicationStatus.version.build,
            timestamp: applicationStatus.version.build,
            type: "offline",
            dismissable: false,
            id: "unstable-nex-app-version-warning-undismissable"
        })
    }

    return notificationData_;
}


async function fetchNotificationData(): Promise<NotificationData> {
    let notificationData_: NotificationData = dummyNotificationData;
    try {
        const response = await fetch('api/notifications/fetch');
        if (!response.ok) throw new Error('Could not establish connection to the metadata server');
        notificationData_ = await response.json();
    } catch (error) {
        console.error('Could not load notification data:', error);
    }
    return notificationData_;
}
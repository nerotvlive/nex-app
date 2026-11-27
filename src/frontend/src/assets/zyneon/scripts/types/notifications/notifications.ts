import {ref} from "vue";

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

const notificationData = ref<NotificationData>(dummyNotificationData);
export async function getNotificationData(): Promise<NotificationData> {
    if(notificationData.value.scheme === 'dummy') {
        notificationData.value = await fetchNotificationData();
    }
    return notificationData.value;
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
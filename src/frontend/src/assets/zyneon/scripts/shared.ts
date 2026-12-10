import {
    type ApplicationStatus,
    type AuthenticationStatus,
    getApplicationStatus,
    getAuthenticationStatus,
    getNotificationData, type NotificationData, useAuthenticationStatus, useNotificationData
} from "./types";
import {ref} from "vue";

let applicationStatus:ApplicationStatus = await getApplicationStatus();
await getAuthenticationStatus();
await getNotificationData();

declare global {
    interface Window {
        openUrl?: (url: string) => void;
    }
}

/**
 * Opens a link outside the app: in the default browser in an app window, in a new tab in the browser.
 *
 * @param url the link, or a path of the frontend
 */
export const openExternal = (url: string) => {
    if (window.openUrl) {
        window.openUrl(url);
    } else {
        window.open(url, '_blank');
    }
};

/**
 * Loads the status of the app again.
 *
 * @returns the new status
 */
export const requestApiStatus = async (): Promise<ApplicationStatus> => {
    applicationStatus = await getApplicationStatus();
    return applicationStatus;
}

/**
 * @returns the status of the app loaded at start, `version.build` is `web-static` in the web version
 */
export const getApiStatus = (): ApplicationStatus => {
    return applicationStatus;
}

/**
 * Loads the notifications again.
 *
 * @returns the notifications
 */
export const requestNotifications = async (): Promise<NotificationData> => {
    return await getNotificationData();
}

/**
 * @returns the loaded notifications
 */
export const getNotifications = (): NotificationData => {
    return useNotificationData().value;
}

/**
 * Loads the accounts, from the app only if `force` is set or nothing is loaded yet.
 *
 * @param force `true` to always ask the app
 * @returns the authentication status
 */
export const requestAuthStatus = (force: boolean = false): Promise<AuthenticationStatus> => {
    return getAuthenticationStatus(force);
}

/**
 * @returns the current authentication status, reactive inside computed values and templates
 */
export const getAuthStatus = (): AuthenticationStatus => {
    return useAuthenticationStatus().value;
}

/**
 * Opens a new GitHub issue with the version and system information filled in.
 *
 * @param title the title of the issue
 * @param issue the description
 */
export const reportIssue = async (title:string, issue:string) => {
    const version = applicationStatus.version.number;
    const versionBuild = applicationStatus.version.build;
    const versionType = applicationStatus.version.type;
    const versionName = applicationStatus.version.name;

    const os = applicationStatus.system.os.name + " (" + applicationStatus.system.os.version + ")";
    const arch = applicationStatus.system.os.arch;

    const issueTitle = title;
    const issueBody = `##### NEX App information
* **Version Number:** ${version}
* **Version Timestamp:** ${versionBuild}
* **Version Type:** ${versionType}
* **Version Name:** ${versionName}

#### System information
* **Operating System:** ${os}
* **Architecture:** ${arch}

###### Do not change the auto generated system and application info above this line!
---

### Issue description:
${issue}
`;
    const githubUrl = `https://github.com/nerotvlive/nex-app/issues/new?labels=bug&title=${encodeURIComponent(issueTitle)}&body=${encodeURIComponent(issueBody)}`;
    openExternal(githubUrl);
};

const updateDialog_= ref(false);

/**
 * @returns `true` while the update dialog should be shown
 */
export const updateDialog = (): boolean => {
    return updateDialog_.value;
}

/**
 * @param value `true` to show the update dialog, `false` to hide it
 */
export const showUpdateDialog = (value: boolean): void => {
    updateDialog_.value = value;
}

export const isApp:boolean = (navigator as any).userAgent.includes("Zyneon-NEXApp");

export const isWindows:boolean = (navigator as any).userAgent.includes("WINDOWS");
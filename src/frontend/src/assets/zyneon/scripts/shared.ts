import {
    type ApplicationStatus,
    type AuthenticationStatus,
    getApplicationStatus,
    getAuthenticationStatus,
    getNotificationData, type NotificationData, useNotificationData
} from "./types";
import {ref} from "vue";

let applicationStatus:ApplicationStatus = await getApplicationStatus();
let authenticationStatus:AuthenticationStatus = await getAuthenticationStatus();
await getNotificationData();

declare global {
    interface Window {
        openUrl?: (url: string) => void;
    }
}

export const openExternal = (url: string) => {
    if (window.openUrl) {
        window.openUrl(url);
    } else {
        window.open(url, '_blank');
    }
};

export const requestApiStatus = async (): Promise<ApplicationStatus> => {
    applicationStatus = await getApplicationStatus();
    return applicationStatus;
}

export const getApiStatus = (): ApplicationStatus => {
    return applicationStatus;
}

export const requestNotifications = async (): Promise<NotificationData> => {
    return await getNotificationData();
}

export const getNotifications = (): NotificationData => {
    return useNotificationData().value;
}

export const requestAuthStatus = async (force: boolean = false): Promise<AuthenticationStatus> => {
    authenticationStatus = await getAuthenticationStatus(force);
    return authenticationStatus;
}

export const getAuthStatus = (): AuthenticationStatus => {
    return authenticationStatus;
}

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

export const updateDialog = (): boolean => {
    return updateDialog_.value;
}

export const showUpdateDialog = (value: boolean): void => {
    updateDialog_.value = value;
}
const LOCAL_APP = 'http://localhost:8274';
const WEB_ORIGINS = [
    'https://nex-app.zyneonstudios.com',
    'https://nexapp.zyneonstudios.com',
    'https://nex-app.zyneonapex.com',
    'https://nexapp.zyneonapex.com',
    'https://nnad.pages.dev'
];
const CONNECT_KEY = 'nexapp.web.localApp';
const DETECT_TIMEOUT = 1500;

let base = '';
let detection: Promise<void> | null = null;

/**
 * @returns `true` if the page is the official web version, which may connect to a NEX App running on this computer
 */
export function isOfficialWebOrigin(): boolean {
    return WEB_ORIGINS.includes(window.location.origin);
}

/**
 * @returns `true` if the user allowed the web version to look for a NEX App on this computer
 */
export function isLocalAppEnabled(): boolean {
    try {
        return localStorage.getItem(CONNECT_KEY) === 'true';
    } catch {
        return false;
    }
}

/**
 * Allows or forbids the web version to look for a NEX App on this computer. Takes effect after a reload.
 *
 * @param enabled `true` to look for the app
 */
export function setLocalAppEnabled(enabled: boolean) {
    try {
        if (enabled) localStorage.setItem(CONNECT_KEY, 'true');
        else localStorage.removeItem(CONNECT_KEY);
    } catch {
        // ignore, the setting then stays as it is
    }
}

/**
 * @returns `true` if the API calls of this page go to a NEX App on this computer
 */
export function isLocalAppConnected(): boolean {
    return base !== '';
}

/**
 * Looks once for a NEX App on this computer, only on the official web version and only if the user allowed it. The
 * browser may ask the user once whether the page may access the local network.
 */
export function detectApiBase(): Promise<void> {
    detection ??= (async () => {
        if (!isOfficialWebOrigin() || !isLocalAppEnabled()) return;
        const controller = new AbortController();
        const timer = setTimeout(() => controller.abort(), DETECT_TIMEOUT);
        try {
            const response = await fetch(LOCAL_APP + '/api/status', {signal: controller.signal});
            if (response.ok) base = LOCAL_APP;
        } catch {
            // no app running on this computer
        } finally {
            clearTimeout(timer);
        }
    })();
    return detection;
}

/**
 * @param path an API path like `/api/status`
 * @returns the URL to request: the path itself, or the path on the NEX App of this computer if the web version is
 * connected to it
 */
export function apiUrl(path: string): string {
    return base + (path.startsWith('/') ? path : '/' + path);
}

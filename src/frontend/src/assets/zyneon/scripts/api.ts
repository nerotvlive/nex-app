const LOCAL_APP = 'http://localhost:8274';
const WEB_ORIGINS = [
    'https://nex-app.zyneonstudios.com',
    'https://nexapp.zyneonstudios.com',
    'https://nex-app.zyneonapex.com',
    'https://nexapp.zyneonapex.com',
    'https://nnad.pages.dev'
];
const CONNECT_KEY = 'nexapp.web.localApp';
const FOUND_KEY = 'nexapp.web.localApp.found';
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
        rememberFound(enabled);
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

function rememberFound(found: boolean) {
    try {
        if (found) localStorage.setItem(FOUND_KEY, 'true');
        else localStorage.removeItem(FOUND_KEY);
    } catch {
        // ignore, the next start then waits for the app or not
    }
}

function expectsApp(): boolean {
    try {
        return localStorage.getItem(FOUND_KEY) === 'true';
    } catch {
        return false;
    }
}

async function probeLocalApp(): Promise<boolean> {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), DETECT_TIMEOUT);
    try {
        return (await fetch(LOCAL_APP + '/api/status', {signal: controller.signal})).ok;
    } catch {
        return false;
    } finally {
        clearTimeout(timer);
    }
}

/**
 * Looks once for a NEX App on this computer, only on the official web version and only if the user allowed it. The
 * browser may ask the user once whether the page may access the local network.
 * <p>
 * Only waits for the answer if the app was found the last time. Otherwise the page starts as web version right away
 * and reloads as soon as the app answers, so a missing app never delays the start.
 */
export function detectApiBase(): Promise<void> {
    detection ??= (async () => {
        if (!isOfficialWebOrigin() || !isLocalAppEnabled()) return;
        if (expectsApp()) {
            const found = await probeLocalApp();
            if (found) base = LOCAL_APP;
            else rememberFound(false);
            return;
        }
        void probeLocalApp().then(found => {
            if (!found) return;
            rememberFound(true);
            window.location.reload();
        });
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

declare global {
    interface Window {
        nexApiSecret?: () => Promise<unknown>;
    }
}

const SECRET_HEADER = 'X-NEX-Secret';

let secret: Promise<string | null> | null = null;

/**
 * @returns `true` if the page runs in a native window of the app, the only place with a backend. The web version
 * (download page) has none and never talks to a local app.
 */
export function hasBackend(): boolean {
    return typeof window.nexApiSecret === 'function';
}

function apiSecret(): Promise<string | null> {
    secret ??= (async () => {
        try {
            const value = await window.nexApiSecret!();
            return typeof value === 'string' && value ? value : null;
        } catch {
            return null;
        }
    })().then(value => {
        if (!value) secret = null;
        return value;
    });
    return secret;
}

/**
 * @param path an API path like `/api/status`
 * @returns the path with a leading slash, the API is always on the origin of the page
 */
export function apiUrl(path: string): string {
    return path.startsWith('/') ? path : '/' + path;
}

/**
 * Calls the local API of the app. Adds the secret of this launch, which the backend requires on every API request
 * and only hands to native windows. Rejects without a backend, see {@link hasBackend}.
 *
 * @param path an API path like `/api/status`
 * @param init the options of the request
 * @returns the response
 */
export async function apiFetch(path: string, init: RequestInit = {}): Promise<Response> {
    if (!hasBackend()) throw new Error('No backend available');
    const value = await apiSecret();
    if (!value) throw new Error('The secret of the local API is not available');
    const headers = new Headers(init.headers);
    headers.set(SECRET_HEADER, value);
    return fetch(apiUrl(path), {...init, headers, credentials: 'same-origin'});
}

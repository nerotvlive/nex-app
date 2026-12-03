import {apiUrl} from "./api.ts";
import {getApiStatus} from "./shared.ts";

interface Hello {
    id: string;
    token: string;
    bindings: string[];
}

type Command =
    | { type: 'call', function: string, args?: unknown[] }
    | { type: 'navigate' | 'open', path?: string, url?: string }
    | { type: 'close' | 'focus' };

const CONNECT_TIMEOUT = 3000;
const FUNCTION_NAME = /^[A-Za-z_$][A-Za-z0-9_$]*$/;

let session: Hello | null = null;
let connected = false;

/**
 * @returns `true` if this page runs in a browser tab that is connected to the app as remote window
 */
export function isRemoteWindow(): boolean {
    return connected;
}

function globals(): Record<string, unknown> {
    return window as unknown as Record<string, unknown>;
}

async function invoke(name: string, args: unknown[]): Promise<unknown> {
    if (!session) throw new Error('Not connected to NEX App');
    const response = await fetch(apiUrl('/api/window/call'), {
        method: 'POST',
        headers: {'Content-Type': 'application/json', 'X-NEX-App': '1'},
        body: JSON.stringify({id: session.id, token: session.token, name, args})
    });
    const answer = await response.json().catch(() => null) as { status?: string, result?: unknown, message?: string } | null;
    if (!answer || answer.status !== 'ok') throw new Error(answer?.message ?? `Call of ${name} failed (HTTP ${response.status})`);
    return answer.result ?? null;
}

function installBindings(names: string[]) {
    const target = globals();
    for (const name of names) {
        if (!FUNCTION_NAME.test(name) || typeof target[name] === 'function') continue;
        target[name] = (...args: unknown[]) => invoke(name, args);
    }
}

function location(command: { path?: string, url?: string }): string | null {
    if (command.path) return command.path.startsWith('/') ? command.path : '/' + command.path;
    if (command.url && /^https?:\/\//i.test(command.url)) return command.url;
    return null;
}

function run(command: Command) {
    switch (command.type) {
        case 'call': {
            if (!FUNCTION_NAME.test(command.function)) return;
            const target = globals()[command.function];
            if (typeof target === 'function') (target as (...args: unknown[]) => unknown)(...(command.args ?? []));
            return;
        }
        case 'navigate': {
            const target = location(command);
            if (target) window.location.assign(target);
            return;
        }
        case 'open': {
            const target = location(command);
            if (target) window.open(target, '_blank', 'noopener');
            return;
        }
        case 'close':
            window.close();
            return;
        case 'focus':
            window.focus();
    }
}

/**
 * Connects this browser tab to the app as remote window when the page runs in a browser while the app runs on this
 * computer: the development server, or the official web version connected to the app. The tab then gets the window
 * functions of a native window (calls go to the app over HTTP), and the app can call functions of the page, navigate
 * it and open new tabs. Does nothing inside a native window and without a reachable app.
 *
 * @returns `true` if the tab is connected
 */
export function connectRemoteWindow(): Promise<boolean> {
    if (typeof globals().pageLoadEvent === 'function') return Promise.resolve(false);
    if (getApiStatus().version.build === 'web-static' || typeof EventSource === 'undefined') return Promise.resolve(false);
    const params = new URLSearchParams(window.location.search);
    const query = new URLSearchParams({
        mode: params.get('mode') === 'secondary' ? 'secondary' : 'primary',
        path: window.location.pathname
    });
    return new Promise(resolve => {
        const events = new EventSource(apiUrl('/api/window/events?' + query));
        const timer = setTimeout(() => {
            if (connected) return;
            events.close();
            resolve(false);
        }, CONNECT_TIMEOUT);
        events.addEventListener('hello', event => {
            try {
                session = JSON.parse((event as MessageEvent<string>).data) as Hello;
            } catch {
                return;
            }
            installBindings(session.bindings ?? []);
            if (!connected) {
                connected = true;
                clearTimeout(timer);
                resolve(true);
            }
        });
        events.addEventListener('command', event => {
            try {
                run(JSON.parse((event as MessageEvent<string>).data) as Command);
            } catch {
                // ignore malformed commands
            }
        });
    });
}

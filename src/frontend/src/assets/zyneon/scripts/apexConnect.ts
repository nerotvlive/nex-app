import {readonly, ref, type Ref} from "vue";

declare global {
    interface Window {
        apexConnectStatus?: () => Promise<unknown>;
        nexApexConnectChanged?: (state: unknown) => void;
    }
}

/** The connection status of Apex Connect, as the backend reports it. */
export type ApexConnectStatus = 'disabled' | 'no_account' | 'connecting' | 'connected' | 'offline' | 'not_on_allowlist'
    | 'banned' | 'signed_out' | 'minecraft_login_required';

/** The Apex Connect state of the backend. It never contains tokens. */
export interface ApexConnectState {
    /** `false` if no Apex server is configured in this build. */
    enabled: boolean;
    /** The connection status. */
    status: ApexConnectStatus;
    /** The signed in Apex user, `null` while not connected. */
    user: { id: string | null, name: string } | null;
    /** When the next connection attempt starts (ISO time), `null` if none is scheduled. */
    retryAt: string | null;
    /** The reason of a ban, set by a moderator, `null` if there is none. */
    banReason: string | null;
    /** The end of a temporary ban (ISO time), `null` for none or a permanent ban. */
    banExpiresAt: string | null;
}

const STATUSES: ApexConnectStatus[] = ['disabled', 'no_account', 'connecting', 'connected', 'offline', 'not_on_allowlist',
    'banned', 'signed_out', 'minecraft_login_required'];

const DISABLED: ApexConnectState = {enabled: false, status: 'disabled', user: null, retryAt: null, banReason: null, banExpiresAt: null};

const state = ref<ApexConnectState>(DISABLED);
let loading: Promise<void> | null = null;

const text = (value: unknown): string | null => typeof value === 'string' ? value : null;

function apply(value: unknown) {
    if (!value || typeof value !== 'object') return;
    const data = value as Record<string, unknown>;
    const status = STATUSES.includes(data.status as ApexConnectStatus) ? data.status as ApexConnectStatus : 'disabled';
    const user = data.user && typeof data.user === 'object' ? data.user as Record<string, unknown> : null;
    state.value = {
        enabled: data.enabled === true,
        status,
        user: user && typeof user.name === 'string' ? {id: text(user.id), name: user.name} : null,
        retryAt: text(data.retryAt),
        banReason: text(data.banReason),
        banExpiresAt: text(data.banExpiresAt)
    };
}

window.nexApexConnectChanged = apply;

/**
 * The Apex Connect state, read-only and kept up to date by the backend. Without the app (web version) Apex Connect
 * stays disabled.
 *
 * @returns the reactive state
 */
export function useApexConnect(): Readonly<Ref<ApexConnectState>> {
    loading ??= (async () => {
        if (typeof window.apexConnectStatus !== 'function') return;
        try {
            apply(await window.apexConnectStatus());
        } catch {
            loading = null;
        }
    })();
    return readonly(state) as Readonly<Ref<ApexConnectState>>;
}

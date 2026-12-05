import {ref} from "vue";
import {getLogger} from "../logger.ts";
import {apiFetch, hasBackend} from "../api.ts";

/** A Microsoft account known to the backend. `loginRequired` is set when its session expired. */
export interface AccountInfo {
  uuid: string
  username: string
  active: boolean
  loginRequired: boolean
}

/** The state of the Microsoft login running in the backend. */
export type LoginState = 'IDLE' | 'RUNNING' | 'SUCCESS' | 'ERROR'

/** The state of the login, `message` explains errors. */
export interface LoginStatus {
  state: LoginState
  message: string | null
}

/**
 * The accounts of the backend and which one is active, as `GET /api/auth` returns them. `byuuid` and `byname` map
 * profile ids and names onto each other.
 */
export interface AuthenticationStatus {
  authenticated: boolean
  active: {
    uuid: string | null
    username: string | null
    loginRequired?: boolean
  }
  uuids: string[]
  names: string[]
  byuuid: Record<string, string>
  byname: Record<string, string>
  accounts?: AccountInfo[]
  login?: LoginStatus
}

const dummyAuthenticationStatus = {
  authenticated: false,
  active: {
    uuid: "dummy",
    username: "dummy"
  },
  uuids: [],
  names: [],
  byuuid: {},
  byname: {}
};

const authenticationStatus = ref<AuthenticationStatus>(dummyAuthenticationStatus);
/**
 * @param force `true` to ask the backend again, otherwise the last known status is reused
 * @returns the authentication status, a signed out placeholder if the backend can't be reached
 */
export async function getAuthenticationStatus(force: boolean = false): Promise<AuthenticationStatus> {
  if(force || authenticationStatus.value.active.uuid === 'dummy' || authenticationStatus.value.active.username === 'dummy') {
    authenticationStatus.value = await fetchAuthenticationStatus();
  }
  return authenticationStatus.value;
}


async function postAuth(path: string, params: Record<string, string> = {}): Promise<Response> {
  const query = new URLSearchParams(params).toString();
  return apiFetch('/api/auth/' + path + (query ? '?' + query : ''), {method: 'POST'});
}

/**
 * @returns the state of the running login
 * @throws Error if the backend can't be reached
 */
export async function getLoginStatus(): Promise<LoginStatus> {
  const response = await apiFetch('/api/auth/login');
  if (!response.ok) throw new Error('Could not get login status');
  return await response.json();
}

/**
 * Starts the Microsoft login in the backend (it opens the browser) and waits until it ended.
 *
 * @param pollInterval how often the state is asked, in milliseconds
 * @returns the final state of the login
 * @throws Error if the login couldn't be started
 */
export async function login(pollInterval: number = 1000): Promise<LoginStatus> {
  const response = await postAuth('login');
  if (!response.ok) throw new Error('Could not start login');
  let status: LoginStatus = await response.json();
  while (status.state === 'RUNNING') {
    await new Promise(resolve => setTimeout(resolve, pollInterval));
    status = await getLoginStatus();
  }
  authenticationStatus.value = await fetchAuthenticationStatus();
  return status;
}

/**
 * Signs an account out.
 *
 * @param uuid the account, the active one if omitted
 * @returns the new authentication status
 */
export async function logout(uuid?: string): Promise<AuthenticationStatus> {
  const response = await postAuth('logout', uuid ? {uuid} : {});
  if (!response.ok) throw new Error('Could not log out');
  authenticationStatus.value = await response.json();
  return authenticationStatus.value;
}

/**
 * Signs every account out and deletes all stored credentials of the app.
 *
 * @returns the new authentication status
 */
export async function logoutAll(): Promise<AuthenticationStatus> {
  const response = await postAuth('logout/all');
  if (!response.ok) throw new Error('Could not log out');
  authenticationStatus.value = await response.json();
  return authenticationStatus.value;
}

/**
 * Makes another account the active one.
 *
 * @returns the new authentication status
 */
export async function switchAccount(uuid: string): Promise<AuthenticationStatus> {
  const response = await postAuth('switch', {uuid});
  if (!response.ok) throw new Error('Could not switch account');
  authenticationStatus.value = await response.json();
  return authenticationStatus.value;
}

/**
 * @returns the shared reactive authentication status. It changes on login, logout and switch, also when the backend
 * reports a change through `window.nexAuthChanged`.
 */
export function useAuthenticationStatus() {
  return authenticationStatus;
}

declare global {
  interface Window {
    nexAuthChanged?: () => void;
  }
}

window.nexAuthChanged = () => {
  void getAuthenticationStatus(true);
};

async function fetchAuthenticationStatus(): Promise<AuthenticationStatus> {
  let authenticationStatus_: AuthenticationStatus = dummyAuthenticationStatus;
  if (!hasBackend()) return authenticationStatus_;
  try {
    const response = await apiFetch('/api/auth');
    if (!response.ok) throw new Error('Could not get authentication status');
    authenticationStatus_ = await response.json();
  } catch (error) {
    getLogger('Auth').warn('Could not load authentication status:', error);
  }
  return authenticationStatus_;
}
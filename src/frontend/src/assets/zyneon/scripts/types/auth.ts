import {ref} from "vue";

export interface AuthenticationStatus {
  authenticated: boolean
  active: {
    uuid: string
    username: string
  }
  uuids: string[]
  names: string[]
  byuuid: Record<string, string>
  byname: Record<string, string>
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
export async function getAuthenticationStatus(force: boolean = false): Promise<AuthenticationStatus> {
  if(force || authenticationStatus.value.active.uuid === 'dummy' || authenticationStatus.value.active.username === 'dummy') {
    authenticationStatus.value = await fetchAuthenticationStatus();
  }
  return authenticationStatus.value;
}


async function fetchAuthenticationStatus(): Promise<AuthenticationStatus> {
  let authenticationStatus_: AuthenticationStatus = dummyAuthenticationStatus;
  try {
    const response = await fetch('/api/auth');
    if (!response.ok) throw new Error('Could not get authentication status');
    authenticationStatus_ = await response.json();
  } catch (error) {
    console.error('Could not load authentication status:', error);
  }
  return authenticationStatus_;
}
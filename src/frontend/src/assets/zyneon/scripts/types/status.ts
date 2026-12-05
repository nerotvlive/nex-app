import {ref} from "vue";
import {ZyneonSettings} from "../settings.ts";
import {getLogger} from "../logger.ts";
import {apiFetch, hasBackend} from "../api.ts";

/**
 * The status of the backend: system, version and whether an update is available. Without backend `version.build` is
 * `web-static` and `version.type` is `no-backend`.
 */
export interface ApplicationStatus {
  service: string
  status: string
  dev: boolean;
  system: {
    os: {
      name: string;
      version: string;
      arch: string;
    }
  },
  version: {
    build: string;
    latest: string;
    name: string;
    number: string;
    type: string;
    update: boolean;
  };
  scheme: string;
}

const dummyApplicationStatus = {
  service: 'NEX App UI (offline)',
  status: 'error',
  dev: false,
  system: {
    os: {
      name: '/',
      version: '/',
      arch: '/'
    }
  },
  version: {
    build: 'web-static',
    latest: 'web-static',
    name: 'NEX App Web',
    number: '',
    type: 'no-backend',
    update: false
  },
  scheme: '2026.12'
};

const applicationStatus = ref<ApplicationStatus>(dummyApplicationStatus);
/**
 * Loads the status once and keeps it, as long as the backend couldn't be reached it is asked again on every call.
 * Without a backend (the web version) nothing is requested.
 *
 * @returns the status, an offline placeholder without backend
 */
export async function getApplicationStatus(): Promise<ApplicationStatus> {
  if(applicationStatus.value.status === 'error') {
    applicationStatus.value = await fetchApplicationStatus();
  }
  return applicationStatus.value;
}

async function fetchApplicationStatus(): Promise<ApplicationStatus> {
  let applicationStatus_: ApplicationStatus = dummyApplicationStatus;
  try {
    if (!hasBackend()) return dummyApplicationStatus;
    const response = await apiFetch('/api/status');
    if (!response.ok) throw new Error('Could not get application status');
    applicationStatus_ = await response.json();
  } catch (error) {
    getLogger('Status').warn('Could not load application status:', error);
  }
  if(applicationStatus_.dev) {
    ZyneonSettings.setDev(true);
  }
  return applicationStatus_;
}
import {ref} from "vue";
import {ZyneonSettings} from "../settings.ts";
import {getLogger} from "../logger.ts";
import {hasBackend, ipcInvoke} from "../api.ts";
import {stopDebug} from '../debug';

/**
 * The status of the backend: system, version and whether an update is available. The offline placeholder has
 * `status: 'error'`, `version.build: 'web-static'` and `version.type: 'no-backend'`. The backend reports changes
 * of the update state through `window.nexStatusChanged`, the shared status is loaded again then.
 */
export interface ApplicationStatus {
  service: string
  status: string
  dev: boolean;
  /** The step of the measurement (`prepare` or `run`, Gradle task `measure`), empty or missing in every other start. */
  measure?: string;
  system: {
    os: {
      name: string;
      version: string;
      arch: string;
    };
    memory?: {
      totalMb: number;
    };
  },
  version: {
    build: string;
    latest: string;
    name: string;
    number: string;
    type: string;
    update: boolean;
    /** Where the latest update stands, missing in older backends. */
    updateState?: UpdateState;
    /** `true` if the update was started while it downloads, it installs as soon as the download is done. */
    updateQueued?: boolean;
    /** How this installation installs updates, missing in older backends. */
    updateMethod?: UpdateMethod;
  };
  scheme: string;
}

/** Where the latest update stands: none, available, downloading, downloaded and ready, or installing. */
export type UpdateState = 'none' | 'available' | 'downloading' | 'ready' | 'installing';

/**
 * How this installation installs updates: an installer (Windows), the package manager with a password prompt
 * (deb, rpm), by replacing its files (AppImage, tar.gz, macOS app, jar), not at all yet (Flatpak) or not at all
 * (development builds).
 */
export type UpdateMethod = 'installer' | 'package' | 'replace' | 'flatpak' | 'none';

const dummyApplicationStatus: ApplicationStatus = {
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
 * @param force `true` to load the status again even if it was loaded; a failed request keeps the loaded status
 * @returns the status, an offline placeholder without backend
 */
export async function getApplicationStatus(force = false): Promise<ApplicationStatus> {
  if(applicationStatus.value.status === 'error') {
    applicationStatus.value = await fetchApplicationStatus();
  } else if(force) {
    const status = await fetchApplicationStatus();
    if(status.status !== 'error') {
      applicationStatus.value = status;
    }
  }
  return applicationStatus.value;
}

/**
 * @returns the shared reactive status, it changes when the backend reports a new update state
 */
export function useApplicationStatus() {
  return applicationStatus;
}

declare global {
  interface Window {
    nexStatusChanged?: () => void;
  }
}

let statusReloadQueued = false;

window.nexStatusChanged = () => {
  if(statusReloadQueued) {
    return;
  }
  statusReloadQueued = true;
  window.setTimeout(() => {
    statusReloadQueued = false;
    void getApplicationStatus(true);
  }, 250);
};

/** Tells the backend that a window of the app got the focus, it checks for updates again if its last check is old enough. */
window.addEventListener('focus', () => {
  if (hasBackend()) {
    ipcInvoke('app.focused').catch(() => undefined);
  }
});

async function fetchApplicationStatus(): Promise<ApplicationStatus> {
  let applicationStatus_: ApplicationStatus = dummyApplicationStatus;
  try {
    if (!hasBackend()) return dummyApplicationStatus;
    applicationStatus_ = await ipcInvoke<ApplicationStatus>('app.status');
  } catch (error) {
    getLogger('Status').warn('Could not load application status:', error);
  }
  if(applicationStatus_.dev) {
    ZyneonSettings.setDev(true);
  } else if (applicationStatus_ !== dummyApplicationStatus && !ZyneonSettings.isDev) {
    stopDebug();
  }
  return applicationStatus_;
}

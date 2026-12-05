import {getLogger} from "../logger.ts";
import {apiFetch, hasBackend} from "../api.ts";
/** Image URLs of an instance. */
export interface InstanceResource {
    background?: string;
    icon?: string;
    logo?: string;
    thumbnail?: string;
}

/** The Minecraft version and the mod loader versions of an instance. */
export interface InstanceVersions {
    fabric?: string;
    forge?: string;
    neoforge?: string;
    quilt?: string;
    minecraft: string;
}

/** Technical data of an instance: id, where it comes from and is stored, and how it may be changed. */
export interface InstanceMeta {
    description: string;
    download: string;
    isEditable: boolean;
    isHidden: boolean;
    forceUpdates: boolean;
    id: string;
    location: string;
    origin: string;
    tags: string[];
    forgeType?: string;
}

/** The shown data of an instance: name, authors, version and texts. */
export interface InstanceInfo {
    author: string;
    authors: string[];
    description: string;
    name: string;
    summary: string;
    version: string;
}

/** An instance as the zyndex lists it, `scheme` is the version of its format. */
export interface InstanceWrapper {
    instance: {
        info: InstanceInfo;
        meta: InstanceMeta;
        resources: InstanceResource;
        versions: InstanceVersions;
    };
    scheme: string;
}

/**
 * @returns the instances of the main zyndex, empty if they can't be loaded
 */
export async function fetchInstances(): Promise<InstanceWrapper[]> {
    if (!hasBackend()) return [];
    try {
        const response = await apiFetch('/api/zyndex/main/instances');
        if (!response.ok) throw new Error('Loading failed');
        return await response.json();
    } catch (error) {
        getLogger('Instances').warn('Could not load instances:', error);
        return [];
    }
}
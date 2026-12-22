import {ipcInvoke} from './api';
import type {NexProject} from './search/resourceDetails';

/** A GitHub repository with a Zyndex, as the manager knows it; the token never leaves the backend. */
export interface ZyndexRepository {
    /** The id, eight hex digits. */
    id: string;
    /** The owner. */
    owner: string;
    /** The repository. */
    repo: string;
    /** The branch. */
    branch: string;
    /** The folder of `index.json`, empty for the root. */
    folder: string;
    /** The address the folder is served at, ending with `/`. */
    publicUrl: string;
    /** The address of `index.json`. */
    indexUrl: string;
    /** `true` if a token is saved for it. */
    hasToken: boolean;
}

/** The values of an index besides its projects. */
export interface ZyndexIndexValues {
    /** The id, the first part of the addresses of hidden projects. */
    id: string;
    /** The title. */
    title: string;
    /** The owner. */
    owner: string;
}

/** What still has to be published. */
export interface ZyndexPending {
    /** `true` if the values of the index changed. */
    index: boolean;
    /** The changed projects. */
    changed: string[];
    /** The removed projects. */
    removed: string[];
    /** The packs to upload. */
    uploads: { project: string; version: string; size: number }[];
    /** How many pictures are written. */
    pictures: number;
}

/** A project file as the manager edits it. */
export type ZyndexProject = NexProject & {
    /** The kind of the project. */
    type?: string;
    /** Where the project runs. */
    environment?: string;
    /** `true` if only its exact address finds it. */
    hidden?: boolean;
    /** The ids of the project in Zyndex 1. */
    legacyIds?: string[];
};

/** The index of a repository while it is edited. */
export interface ZyndexDraftState {
    /** The repository. */
    connection: ZyndexRepository;
    /** The values of the index. */
    index: ZyndexIndexValues;
    /** The address of `index.json`. */
    indexUrl: string;
    /** The projects. */
    projects: ZyndexProject[];
    /** What still has to be published. */
    pending: ZyndexPending;
    /** `true` if there is something to publish. */
    dirty: boolean;
    /** The new version after `addVersion`. */
    version?: string;
    /** What a publish did. */
    published?: { commit: string; uploaded: number; files: number };
}

/** What a new repository needs. */
export interface ZyndexRepositoryRequest {
    /** The owner. */
    owner: string;
    /** The repository. */
    repo: string;
    /** The branch, empty for the default branch. */
    branch: string;
    /** The folder, empty for the root. */
    folder: string;
    /** The public address of the folder, empty for its GitHub Pages address. */
    publicUrl: string;
    /** The token; it is sent once and kept in the secret store of the system. */
    token: string;
}

/** What a new version needs. */
export interface ZyndexVersionRequest {
    /** The project, a new one is created. */
    project: string;
    /** The title of a new project, empty for the name of the pack. */
    title: string;
    /** The instance to export, `null` to choose a `.nexpack` file. */
    instance: string | null;
    /** The channel. */
    channel: 'release' | 'beta' | 'alpha';
    /** What changed. */
    changelog: string;
}

/** @returns the repositories the manager knows */
export const zyndexRepositories = (): Promise<ZyndexRepository[]> => ipcInvoke<ZyndexRepository[]>('zyndexManager.connections');

/**
 * Adds a repository after the backend checked that the token can push to it.
 *
 * @param request the repository and the token
 * @returns the new repository
 */
export const connectZyndexRepository = (request: ZyndexRepositoryRequest): Promise<ZyndexRepository> =>
    ipcInvoke<ZyndexRepository>('zyndexManager.connect', {...request, owner: request.owner.trim(), repo: request.repo.trim(), branch: request.branch.trim() || undefined,
        folder: request.folder.trim(), publicUrl: request.publicUrl.trim() || undefined, token: request.token.trim()});

/**
 * @param id a repository
 * @param token the new token
 * @returns the repository
 */
export const setZyndexToken = (id: string, token: string): Promise<ZyndexRepository> => ipcInvoke<ZyndexRepository>('zyndexManager.setToken', {id, token: token.trim()});

/**
 * Forgets a repository and its token; nothing in the repository changes.
 *
 * @param id a repository
 */
export const disconnectZyndexRepository = (id: string): Promise<boolean> => ipcInvoke<boolean>('zyndexManager.disconnect', {id});

/**
 * @param id a repository
 * @param reload `true` to load the index from GitHub again and drop the changes
 * @returns the draft
 */
export const openZyndexDraft = (id: string, reload: boolean = false): Promise<ZyndexDraftState> => ipcInvoke<ZyndexDraftState>('zyndexManager.open', {id, reload});

/**
 * @param id a repository
 * @param values the values of the index
 * @returns the draft
 */
export const setZyndexIndex = (id: string, values: ZyndexIndexValues): Promise<ZyndexDraftState> =>
    ipcInvoke<ZyndexDraftState>('zyndexManager.setIndex', {id, indexId: values.id.trim(), title: values.title, owner: values.owner});

/**
 * @param id a repository
 * @param project the project with the changed values
 * @returns the draft
 */
export const saveZyndexProject = (id: string, project: Partial<ZyndexProject> & { id: string }): Promise<ZyndexDraftState> =>
    ipcInvoke<ZyndexDraftState>('zyndexManager.saveProject', {id, project});

/**
 * @param id a repository
 * @param request the version
 * @returns the draft with the new version, `null` if the file dialog was cancelled
 */
export const addZyndexVersion = (id: string, request: ZyndexVersionRequest): Promise<ZyndexDraftState | null> =>
    ipcInvoke<ZyndexDraftState | null>('zyndexManager.addVersion', {id, ...request, project: request.project.trim(), title: request.title.trim() || undefined,
        instance: request.instance ?? undefined});

/**
 * @param id a repository
 * @param project a project
 * @param version a version
 * @returns the draft
 */
export const removeZyndexVersion = (id: string, project: string, version: string): Promise<ZyndexDraftState> =>
    ipcInvoke<ZyndexDraftState>('zyndexManager.removeVersion', {id, project, version});

/**
 * @param id a repository
 * @param project a project
 * @returns the draft
 */
export const removeZyndexProject = (id: string, project: string): Promise<ZyndexDraftState> => ipcInvoke<ZyndexDraftState>('zyndexManager.removeProject', {id, project});

/**
 * Drops the changes and loads the index again.
 *
 * @param id a repository
 * @returns the draft
 */
export const discardZyndexDraft = (id: string): Promise<ZyndexDraftState> => ipcInvoke<ZyndexDraftState>('zyndexManager.discard', {id});

/**
 * Uploads the packs and writes everything with one commit.
 *
 * @param id a repository
 * @param message the commit message, empty for a default one
 * @returns the draft and what was published
 */
export const publishZyndexDraft = (id: string, message: string): Promise<ZyndexDraftState> => ipcInvoke<ZyndexDraftState>('zyndexManager.publish', {id, message});

/**
 * @param text a list separated by commas or line breaks
 * @returns the entries without spaces around them and without empty ones
 */
export const splitList = (text: string): string[] => text.split(/[,\n]/).map((entry: string) => entry.trim()).filter((entry: string) => entry !== '');

/**
 * @param draft a draft
 * @returns how many changes wait for the publish
 */
export const pendingCount = (draft: Pick<ZyndexDraftState, 'pending'>): number =>
    (draft.pending.index ? 1 : 0) + draft.pending.changed.length + draft.pending.removed.length;

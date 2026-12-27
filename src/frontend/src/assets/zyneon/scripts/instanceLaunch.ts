import type {ContextMenuEntry} from './contextMenu';
import {IpcError} from './api';
import {launchInstance, refreshInstances, type LaunchOptions, type LocalInstance} from './instances';
import {offeredUpgrade, packInfo, updatePack} from './packs';

/** What a start outside the instance view needs from the place it comes from. */
export interface LaunchHandlers {
    /** Shows the instance view: the start has to ask something there (a modpack update) or failed. */
    open: () => void;
    /** The player has to sign in first. */
    loginRequired: () => void;
    /** Told `true` while the modpack is updated before the start and `false` after it. */
    updating?: (updating: boolean) => void;
}

/**
 * Starts an instance outside its view, like the play button of the overview. A modpack update is installed first, or
 * left to the instance view if it has to ask, also about a newer Minecraft version of the pack. Another game of a
 * running instance starts without these checks, like in the instance view.
 *
 * @param instance the instance
 * @param options  how it is started
 * @param handlers what the place that starts it can do
 * @throws the error of the start
 */
export const startInstance = async (instance: LocalInstance, options: LaunchOptions, handlers: LaunchHandlers): Promise<void> => {
    if (!options.again && instance.autoUpdate !== false) {
        const link = await packInfo(instance.id).catch(() => null);
        if (offeredUpgrade(instance.id, link) || (link?.update && link.updateMode === 'ask')) {
            handlers.open();
            return;
        }
        if (link?.update && link.updateMode !== 'background') {
            handlers.updating?.(true);
            try {
                await updatePack(instance.id);
                await refreshInstances();
            } catch {
                handlers.updating?.(false);
            }
            handlers.updating?.(false);
        }
    }
    await launchInstance(instance.id, options);
};

/**
 * Runs a start, restart or stop outside the instance view. Without an account the player is asked to sign in, a
 * failure opens the instance view, which shows the problem. A start that is already under way (409) is left alone.
 *
 * @param work     the action
 * @param handlers what the place that runs it can do
 */
export const runOutsideView = async (work: () => Promise<unknown>, handlers: LaunchHandlers): Promise<void> => {
    try {
        await work();
    } catch (reason) {
        if (reason instanceof IpcError && reason.status === 401) {
            handlers.loginRequired();
        } else if (!(reason instanceof IpcError && reason.status === 409)) {
            handlers.open();
        }
    }
};

/** What the entries of the play button menu do. */
export interface LaunchMenuActions {
    /** Starts the instance with these options. */
    launch: (options: LaunchOptions) => void;
    /** Stops the running games and starts the instance again. */
    restart: () => void;
    /** Stops one game, all games without a number. */
    stop: (game?: number) => void;
}

/**
 * The entries of the menu of the play button: start another game, restart, stop single games and start with the
 * default settings. Used by the play button of the instance view and the right-click menu of an instance.
 *
 * @param running `true` while the instance runs
 * @param games   the numbers of its running games
 * @param actions what the entries do
 * @returns the entries
 */
export const launchMenuEntries = (running: boolean, games: number[], actions: LaunchMenuActions): ContextMenuEntry[] => [
    {
        id: 'again',
        labelKey: 'pages.library.instance.launchMenu.again',
        icon: 'icon-square-plus',
        visible: running,
        action: () => actions.launch({again: true})
    },
    {
        id: 'restart',
        labelKey: 'pages.library.instance.launchMenu.restart',
        icon: 'icon-rotate-cw',
        visible: running,
        action: () => actions.restart()
    },
    {separator: true},
    ...(games.length < 2 ? [] : games.map((game): ContextMenuEntry => ({
        id: 'stop-' + game,
        labelKey: 'pages.library.instance.launchMenu.stop',
        labelParams: {game},
        icon: 'icon-circle-stop',
        danger: true,
        action: () => actions.stop(game)
    }))),
    {separator: true},
    {
        id: 'defaults',
        labelKey: 'pages.library.instance.launchMenu.defaults',
        icon: 'icon-sliders-horizontal',
        action: () => actions.launch({defaults: true, again: running})
    }
];

/**
 * @param event a key event
 * @param mac `true` on macOS
 * @returns `true` for a shortcut the browser of the window would use to go back or forward in its own history:
 * Alt+Left/Right, Cmd+[ and Cmd+] on macOS, and the back and forward keys of some keyboards
 */
export const isBrowserHistoryKey = (event: Pick<KeyboardEvent, 'key' | 'altKey' | 'ctrlKey' | 'metaKey' | 'shiftKey'>, mac: boolean): boolean => {
    if (event.key === 'BrowserBack' || event.key === 'BrowserForward') return true;
    if (mac) return event.metaKey && !event.altKey && !event.ctrlKey && (event.key === '[' || event.key === ']');
    return event.altKey && !event.ctrlKey && !event.metaKey && (event.key === 'ArrowLeft' || event.key === 'ArrowRight');
};

/**
 * Stops the browser of a window from going back or forward in its own history: with the side buttons of the mouse
 * (3 back, 4 forward) or the shortcuts of {@link isBrowserHistoryKey}. A step back there leaves the app (to the blank
 * start page of the window) and unloads everything that isn't saved, for example in the skin editor window. The main
 * window takes the same input for the history of its tabs (`PrimaryFrame`), it only prevents the default as well.
 */
export const blockBrowserHistory = (): void => {
    const mac: boolean = /Mac/i.test(navigator.userAgent);
    const mouse = (event: MouseEvent): void => {
        if (event.button === 3 || event.button === 4) event.preventDefault();
    };
    for (const type of ['mousedown', 'mouseup', 'auxclick'] as const) document.addEventListener(type, mouse, true);
    document.addEventListener('keydown', (event: KeyboardEvent) => {
        if (isBrowserHistoryKey(event, mac)) event.preventDefault();
    }, true);
};

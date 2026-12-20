declare global {
    interface Window {
        closeWindow?: () => void;
        reloadWindow?: () => void;
        restartWindow?: () => void;
        toggleMaximizeWindow?: () => void;
        maximizeWindow?: () => void;
        unmaximizeWindow?: () => void;
        toggleMinimizeWindow?: () => void;
        minimizeWindow?: () => void;
        unminimizeWindow?: () => void;
        toggleHideWindow?: () => void;
        hideWindow?: () => void;
        showWindow?: () => void;
        reloadMain?: () => void;
        reloadAll?: () => void;
        openMain?: () => void;
        toggleNativeWindow?: () => void;
        setDevMode?: (enabled: boolean) => void;
        resetWindowSize?: () => void;
        centerWindow?: () => void;
        windowPlacementSupported?: () => Promise<boolean>;
        pageLoadEvent?: (href: string) => void;
        openSecondaryFrame?: (tool: any) => void;
        finishIntro?: () => void;
        setup?: () => void;
        showNotifications?: () => void;
        hideNotifications?: () => void;
        toggleNotifications?: () => void;
        update?: () => void;
    }
}

/**
 * Controls the window the page runs in through the window bindings: moving, minimizing, maximizing, closing, opening
 * other windows and links. Does nothing where the bindings are missing. Use the shared instance {@link WindowControls}.
 */
export class windowControls {

    constructor() {

    }

    pageLoadEvent(): void {
        if(window.pageLoadEvent) {
            window.pageLoadEvent(window.location.href);
        }
    }

    openSecondaryFrame(tool: any): void {
        if(window.openSecondaryFrame) {
            window.openSecondaryFrame(tool);
        }
    }

    reloadMain(): void {
        if(window.reloadMain) {
            window.reloadMain();
        }
    }

    openMain(): void {
        if(window.openMain) {
            window.openMain();
        }
    }

    async minimize(): Promise<void> {
        if (window.minimizeWindow) {
            window.minimizeWindow();
        }
    }

    async unminimize(): Promise<void> {
        if (window.unminimizeWindow) {
            window.unminimizeWindow();
        }
    }

    async toggleMinimize(): Promise<void> {
        if (window.toggleMinimizeWindow) {
            window.toggleMinimizeWindow();
        }
    }

    async hide(): Promise<void> {
        if (window.hideWindow) {
            window.hideWindow();
        }
    }

    async show(): Promise<void> {
        if (window.showWindow) {
            window.showWindow();
        }
    }

    async toggleHidden(): Promise<void> {
        if (window.toggleHideWindow) {
            window.toggleHideWindow();
        }
    }

    async maximize(): Promise<void> {
        if (window.maximizeWindow) {
            window.maximizeWindow();
        }
    }

    async unmaximize(): Promise<void> {
        if (window.unmaximizeWindow) {
            window.unmaximizeWindow();
        }
    }

    async toggleMaximize(): Promise<void> {
        if (window.toggleMaximizeWindow) {
            window.toggleMaximizeWindow();
        }
    }

    async enableFullscreen(): Promise<void> {
    }

    async disableFullscreen(): Promise<void> {
    }

    async toggleFullscreen(): Promise<void> {

    }

    /** @returns `true` if the window can switch the development mode while the app runs */
    canSetDevMode(): boolean {
        return typeof window.setDevMode === "function";
    }

    /**
     * Switches the development mode of the app while it runs. Every window restarts to take it over.
     *
     * @param enabled `true` for the development mode
     */
    setDevMode(enabled: boolean): void {
        if (window.setDevMode) {
            window.setDevMode(enabled);
        }
    }

    async toggleNative(): Promise<void> {
        if (window.toggleNativeWindow) {
            window.toggleNativeWindow();
        }
    }

    async reload(): Promise<void> {
        if (window.reloadWindow) {
            window.reloadWindow();
        }
    }

    async reloadAll(): Promise<void> {
        if (window.reloadAll) {
            window.reloadAll();
        }
    }

    async restart(): Promise<void> {
        if (window.restartWindow) {
            window.restartWindow();
        }
    }

    async close(): Promise<void> {
        if (window.closeWindow) {
            window.closeWindow();
        }
    }

    /** Centers the window on its screen, where the system lets apps place windows. */
    center(): void {
        if (window.centerWindow) {
            window.centerWindow();
        }
    }

    /** @returns `true` if the system lets the app place its windows, so {@link center} has an effect */
    async canPlace(): Promise<boolean> {
        if (!window.windowPlacementSupported) {
            return false;
        }
        return (await window.windowPlacementSupported()) === true;
    }

    /** Restores the original size of the window and leaves the maximized state. */
    resetSize(): void {
        if (window.resetWindowSize) {
            window.resetWindowSize();
        }
    }

    async update(): Promise<void> {
        if (window.update) {
            window.update();
        }
    }

    openMenu(menuId: string): void {
        const nav = document.getElementById(menuId);
        if (nav) nav.classList.add("active");
    }

    closeMenu(menuId: string): void {
        const nav = document.getElementById(menuId);
        if (nav) nav.classList.remove("active");
    }

    toggleMenu(menuId: string): void {
        const nav = document.getElementById(menuId);
        if (nav) nav.classList.toggle("active");
    }
}

/** Controls the window the page runs in. */
export const WindowControls = new windowControls();
import {ContextMenu, type ContextMenuContext, type ContextMenuEntry, type ContextMenuItem} from "./contextMenu";
import {isApp} from "./shared";
import {ZyneonSettings} from "./settings";
import {debugState, setDebugOverlay} from "./debug";
import {refreshBackendSettings, settingsEntries} from "./contextMenuSettings";

type TextField = HTMLInputElement | HTMLTextAreaElement;

const TEXT_INPUT_TYPES = ["text", "search", "url", "email", "password", "tel", "number"];

function isTextField(element: HTMLElement): element is TextField {
    if (element instanceof HTMLTextAreaElement) {
        return true;
    }
    return element instanceof HTMLInputElement && TEXT_INPUT_TYPES.includes(element.type);
}

function editableOf(context: ContextMenuContext): HTMLElement | null {
    for (const element of context.path) {
        if (isTextField(element) || element.isContentEditable) {
            return element;
        }
    }
    return null;
}

function selectionOf(element: HTMLElement | null): string {
    if (element && isTextField(element)) {
        const start = element.selectionStart ?? 0;
        const end = element.selectionEnd ?? 0;
        return element.value.substring(start, end);
    }
    return window.getSelection()?.toString() ?? "";
}

function isReadOnly(element: HTMLElement): boolean {
    if (isTextField(element)) {
        return element.readOnly || element.disabled;
    }
    return !element.isContentEditable;
}

async function copyText(text: string): Promise<void> {
    try {
        await navigator.clipboard.writeText(text);
    } catch {
        document.execCommand("copy");
    }
}

function insertText(element: HTMLElement, text: string): void {
    if (isTextField(element)) {
        const start = element.selectionStart ?? element.value.length;
        const end = element.selectionEnd ?? element.value.length;
        element.setRangeText(text, start, end, "end");
        element.dispatchEvent(new Event("input", {bubbles: true}));
    } else {
        document.execCommand("insertText", false, text);
    }
}

function editEntries(context: ContextMenuContext): ContextMenuEntry[] {
    const editable = editableOf(context);
    const selected = selectionOf(editable);
    if (!editable) {
        return selected === "" ? [] : [{id: "copy", labelKey: "contextMenu.copy", icon: "bi bi-copy", action: () => void copyText(selected)}];
    }
    const readOnly = isReadOnly(editable);
    return [
        {
            id: "cut", labelKey: "contextMenu.cut", icon: "bi bi-scissors", shortcut: "Ctrl+X", disabled: readOnly || selected === "",
            action: () => {
                void copyText(selected);
                insertText(editable, "");
            }
        },
        {id: "copy", labelKey: "contextMenu.copy", icon: "bi bi-copy", shortcut: "Ctrl+C", disabled: selected === "", action: () => void copyText(selected)},
        {
            id: "paste", labelKey: "contextMenu.paste", icon: "bi bi-clipboard", shortcut: "Ctrl+V", disabled: readOnly,
            action: () => {
                navigator.clipboard.readText().then(text => insertText(editable, text)).catch(() => undefined);
            }
        },
        {
            id: "selectAll", labelKey: "contextMenu.selectAll", icon: "bi bi-input-cursor-text", shortcut: "Ctrl+A",
            action: () => {
                if (isTextField(editable)) {
                    editable.select();
                } else {
                    document.execCommand("selectAll");
                }
            }
        }
    ];
}

function generalEntries(): ContextMenuEntry[] {
    return [
        ...developmentEntries(),
        {id: "reload", labelKey: "contextMenu.reload", icon: "bi bi-arrow-clockwise", shortcut: ZyneonSettings.isDev ? "F5" : undefined, action: () => location.reload()}
    ];
}

function developmentEntries(): ContextMenuItem[] {
    if (!ZyneonSettings.isDev) {
        return [];
    }
    return [{
        id: "developmentOptions",
        labelKey: "contextMenu.development",
        icon: "bi bi-code",
        children: [
            {
                id: "devTools",
                labelKey: "contextMenu.devTools",
                icon: "bi bi-bug",
                shortcut: "F12",
                visible: () => typeof window.openDevTools === "function",
                action: () => void window.openDevTools?.()
            },
            {
                id: "debugOverlay",
                labelKey: "contextMenu.debugOverlay",
                icon: "bi bi-activity",
                checked: () => debugState.enabled,
                action: () => setDebugOverlay(!debugState.enabled)
            },
            settingsEntries(),
            {
                headingKey: "contextMenu.clearCache.title"
            },
            {
                id: "clearStorage",
                labelKey: "contextMenu.clearCache.storage",
                icon: "bi bi-trash",
                action: () => localStorage.clear()
            },
            {
                id: "clearStorageReload",
                labelKey: "contextMenu.clearCache.storageReload",
                icon: "bi bi-arrow-clockwise",
                danger: true,
                action: () => {
                    localStorage.clear();
                    location.reload();
                }
            }
        ]
    }];
}

/**
 * Takes over the context menu of the window and adds the entries every menu of the app has: cut, copy, paste and
 * select all for text and reload, and in development mode the entries to clear the cache and open the web inspector.
 * In the web variant the menu stays blocked: the right click does nothing there. Call once at startup.
 */
export function installContextMenu(): void {
    if (!isApp) {
        document.addEventListener("contextmenu", (event: MouseEvent): void => {
            event.preventDefault();
        });
        return;
    }
    ContextMenu.install();
    ContextMenu.register(editEntries);
    ContextMenu.register(generalEntries);
    if (ZyneonSettings.isDev) {
        void refreshBackendSettings();
    }
}

import type {Directive} from "vue";
import {ContextMenu, type ContextMenuEntry, type ContextMenuProvider} from "../contextMenu";

const removers = new WeakMap<HTMLElement, () => void>();

function attach(element: HTMLElement, value: ContextMenuProvider | ContextMenuEntry[] | undefined) {
    removers.get(element)?.();
    removers.delete(element);
    if (value === undefined || value === null) {
        return;
    }
    const provider: ContextMenuProvider = typeof value === "function" ? value : () => value;
    removers.set(element, ContextMenu.attach(element, provider));
}

/**
 * Adds entries to the context menu of an element and everything inside it. The value is a list of entries or a function
 * that gives them whenever a menu opens, so conditions are checked at that moment:
 * `v-context-menu="(context) => [{labelKey: 'x', action: () => {}}]"`.
 */
export const vContextMenu: Directive<HTMLElement, ContextMenuProvider | ContextMenuEntry[] | undefined> = {
    mounted(element, binding) {
        attach(element, binding.value);
    },
    updated(element, binding) {
        attach(element, binding.value);
    },
    unmounted(element) {
        removers.get(element)?.();
        removers.delete(element);
    }
};

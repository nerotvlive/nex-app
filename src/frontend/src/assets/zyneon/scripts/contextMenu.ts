import {shallowReactive} from "vue";
import {i18n} from "./lang";

/** What a context menu is opened for: the mouse event and the elements below the pointer, innermost first. */
export interface ContextMenuContext {
    /** The event that opened the menu. */
    event: MouseEvent;
    /** The element below the pointer. */
    target: HTMLElement;
    /** The element below the pointer and all its ancestors, innermost first. */
    path: HTMLElement[];
}

/** A value that is fixed or decided when the menu opens. */
export type ContextMenuValue<T> = T | ((context: ContextMenuContext) => T);

/** An entry that can be clicked, optionally with a submenu. */
export interface ContextMenuItem {
    /** Identifies the entry, for example in tests. */
    id?: string;
    /** The text, already translated. */
    label?: string;
    /** The translation key of the text, used if there is no {@link label}. */
    labelKey?: string;
    /** The values of the translation key. */
    labelParams?: Record<string, unknown>;
    /** The CSS classes of an icon, for example `icon-trash-2`. */
    icon?: string;
    /** A small colored mark instead of an icon, with the CSS classes of the mark. */
    badge?: { text: string, className?: string };
    /** The keyboard shortcut shown at the end, it only describes the shortcut. */
    shortcut?: string;
    /** The tooltip of the entry, already translated. */
    title?: string;
    /** Marks the entry as chosen. */
    checked?: ContextMenuValue<boolean>;
    /** Colors the entry like a dangerous action. */
    danger?: boolean;
    /** Greys the entry out so it can't be chosen. */
    disabled?: ContextMenuValue<boolean>;
    /** Hides the entry. */
    visible?: ContextMenuValue<boolean>;
    /** Keeps the menu open after the entry was chosen. */
    keepOpen?: boolean;
    /** Runs when the entry is chosen, also on an entry with a submenu: a click runs it, hovering opens the submenu. */
    action?: (context: ContextMenuContext) => void;
    /** The entries of a submenu. */
    children?: ContextMenuEntry[];
}

/** A line between groups of entries. */
export interface ContextMenuSeparator {
    separator: true;
}

/** A small title above a group of entries. */
export interface ContextMenuHeading {
    /** The text, already translated. */
    heading?: string;
    /** The translation key of the text, used if there is no {@link heading}. */
    headingKey?: string;
    /** The values of the translation key. */
    headingParams?: Record<string, unknown>;
    /** Hides the heading. */
    visible?: ContextMenuValue<boolean>;
}

/** Everything a context menu can contain. */
export type ContextMenuEntry = ContextMenuItem | ContextMenuSeparator | ContextMenuHeading;

/** Gives the entries of an element or of the whole app, called whenever a menu opens. */
export type ContextMenuProvider = (context: ContextMenuContext) => ContextMenuEntry[] | null | undefined;

/** An entry of an open menu with all values decided. */
export type ResolvedEntry = ResolvedItem | { separator: true } | { heading: string };

/** A clickable entry of an open menu. */
export interface ResolvedItem {
    id?: string;
    label: string;
    icon?: string;
    badge?: { text: string, className?: string };
    shortcut?: string;
    title?: string;
    checked: boolean;
    danger: boolean;
    disabled: boolean;
    keepOpen: boolean;
    action?: (context: ContextMenuContext) => void;
    children?: ResolvedEntry[];
}

/** The open menu, read by the host component. */
export interface ContextMenuState {
    /** `true` while a menu is shown. */
    open: boolean;
    /** The distance from the left edge of the window in pixels. */
    x: number;
    /** The distance from the top edge of the window in pixels. */
    y: number;
    /** The entries of the menu. */
    entries: ResolvedEntry[];
    /** The context the menu was opened for. */
    context: ContextMenuContext | null;
    /** The highlighted entry on each open level, `[2, 0]` is the first entry of the submenu of the third entry. */
    path: number[];
}

function isSeparator(entry: ResolvedEntry): entry is { separator: true } {
    return "separator" in entry;
}

function isHeading(entry: ResolvedEntry): entry is { heading: string } {
    return "heading" in entry;
}

/** @returns `true` if the entry can be highlighted and chosen */
export function isSelectable(entry: ResolvedEntry): entry is ResolvedItem {
    return !isSeparator(entry) && !isHeading(entry) && !entry.disabled;
}

function decide<T>(value: ContextMenuValue<T> | undefined, fallback: T, context: ContextMenuContext): T {
    if (value === undefined) {
        return fallback;
    }
    return typeof value === "function" ? (value as (context: ContextMenuContext) => T)(context) : value;
}

function translate(label: string | undefined, key: string | undefined, params: Record<string, unknown> | undefined): string {
    if (label !== undefined) {
        return label;
    }
    if (key !== undefined) {
        return String(i18n.global.t(key, params ?? {}));
    }
    return "";
}

/**
 * Turns entries into the entries of an open menu: decides the dynamic values, drops hidden entries, translates the
 * texts and cleans up the separators, so none stands first, last or twice in a row.
 *
 * @param entries the entries as given by the providers
 * @param context what the menu is opened for
 * @returns the entries to show
 */
export function resolveEntries(entries: ContextMenuEntry[], context: ContextMenuContext): ResolvedEntry[] {
    const resolved: ResolvedEntry[] = [];
    for (const entry of entries) {
        if ("separator" in entry) {
            resolved.push({separator: true});
        } else if ("heading" in entry || "headingKey" in entry) {
            const heading = entry as ContextMenuHeading;
            if (decide(heading.visible, true, context)) {
                resolved.push({heading: translate(heading.heading, heading.headingKey, heading.headingParams)});
            }
        } else {
            const item = entry as ContextMenuItem;
            if (!decide(item.visible, true, context)) {
                continue;
            }
            const children = item.children ? resolveEntries(item.children, context) : undefined;
            if (children && children.length === 0) {
                continue;
            }
            resolved.push({
                id: item.id,
                label: translate(item.label, item.labelKey, item.labelParams),
                icon: item.icon,
                badge: item.badge,
                shortcut: item.shortcut,
                title: item.title,
                checked: decide(item.checked, false, context),
                danger: item.danger === true,
                disabled: decide(item.disabled, false, context),
                keepOpen: item.keepOpen === true,
                action: item.action,
                children
            });
        }
    }
    return tidy(resolved);
}

function tidy(entries: ResolvedEntry[]): ResolvedEntry[] {
    const result: ResolvedEntry[] = [];
    for (const entry of entries) {
        const last = result[result.length - 1];
        if (isSeparator(entry) && (last === undefined || isSeparator(last))) {
            continue;
        }
        result.push(entry);
    }
    while (result.length > 0 && isSeparator(result[result.length - 1])) {
        result.pop();
    }
    return result;
}

/**
 * The context menu of the app. Elements add their own entries with {@link attach} (or the `v-context-menu`
 * directive), the whole app adds entries with {@link register}. A menu shows the entries of the elements below the
 * pointer from the innermost outwards, then the entries of the app, separated by lines. Use the shared instance
 * {@link ContextMenu}.
 */
export class contextMenu {

    /** The menu that is open, read by the host component. */
    public readonly state: ContextMenuState = shallowReactive({
        open: false,
        x: 0,
        y: 0,
        entries: [],
        context: null,
        path: []
    });

    private readonly elementProviders = new WeakMap<Element, ContextMenuProvider[]>();
    private readonly appProviders: ContextMenuProvider[] = [];
    private installed = false;

    /**
     * Adds entries to every menu of the app.
     *
     * @param provider gives the entries when a menu opens
     * @returns a function that removes the provider again
     */
    public register(provider: ContextMenuProvider): () => void {
        this.appProviders.push(provider);
        return () => {
            const index = this.appProviders.indexOf(provider);
            if (index >= 0) {
                this.appProviders.splice(index, 1);
            }
        };
    }

    /**
     * Adds entries to the menus that open on an element or inside it.
     *
     * @param element the element
     * @param provider gives the entries when a menu opens
     * @returns a function that removes the provider again
     */
    public attach(element: Element, provider: ContextMenuProvider): () => void {
        const providers = this.elementProviders.get(element) ?? [];
        providers.push(provider);
        this.elementProviders.set(element, providers);
        return () => {
            const index = providers.indexOf(provider);
            if (index >= 0) {
                providers.splice(index, 1);
            }
        };
    }

    /**
     * Collects the entries for a context: the groups of the elements from the innermost outwards, then the groups of
     * the app.
     *
     * @param context what the menu is opened for
     * @returns the entries to show
     */
    public collect(context: ContextMenuContext): ResolvedEntry[] {
        const groups: ContextMenuEntry[][] = [];
        for (const element of context.path) {
            for (const provider of this.elementProviders.get(element) ?? []) {
                groups.push(provider(context) ?? []);
            }
        }
        for (const provider of this.appProviders) {
            groups.push(provider(context) ?? []);
        }
        const entries: ContextMenuEntry[] = [];
        for (const group of groups) {
            const resolved = resolveEntries(group, context);
            if (resolved.length === 0) {
                continue;
            }
            if (entries.length > 0) {
                entries.push({separator: true});
            }
            entries.push(...group);
        }
        return resolveEntries(entries, context);
    }

    /**
     * Opens a menu with the given entries, for example below a button.
     *
     * @param x       the distance from the left edge of the window in pixels
     * @param y       the distance from the top edge of the window in pixels
     * @param entries the entries
     * @param context what the menu is opened for, the event of the click if it is missing
     */
    public openAt(x: number, y: number, entries: ContextMenuEntry[], context?: ContextMenuContext): void {
        const used = context ?? this.contextAt(x, y);
        const resolved = resolveEntries(entries, used);
        if (resolved.length === 0) {
            this.close();
            return;
        }
        this.state.entries = resolved;
        this.state.context = used;
        this.state.x = x;
        this.state.y = y;
        this.state.path = [];
        this.state.open = true;
    }

    /** Closes the menu. */
    public close(): void {
        if (!this.state.open) {
            return;
        }
        this.state.open = false;
        this.state.entries = [];
        this.state.context = null;
        this.state.path = [];
    }

    /**
     * Runs an entry and closes the menu, unless the entry keeps it open. An entry with a submenu only runs if it has an
     * action of its own.
     *
     * @param item the chosen entry
     */
    public choose(item: ResolvedItem): void {
        if (item.disabled || !item.action && item.children) {
            return;
        }
        const context = this.state.context;
        if (!item.keepOpen) {
            this.close();
        }
        if (context) {
            item.action?.(context);
        }
    }

    /**
     * Takes over the context menu of the window: the system menu never opens, the menu of the app opens instead. Events
     * that an element already handled itself, so their default is prevented, are left alone. Call once at startup.
     */
    public install(): void {
        if (this.installed) {
            return;
        }
        this.installed = true;
        document.addEventListener("contextmenu", (event: MouseEvent) => {
            if (event.defaultPrevented) {
                return;
            }
            event.preventDefault();
            const context = this.contextFor(event);
            const entries = this.collect(context);
            if (entries.length === 0) {
                this.close();
                return;
            }
            this.state.entries = entries;
            this.state.context = context;
            this.state.x = event.clientX;
            this.state.y = event.clientY;
            this.state.path = [];
            this.state.open = true;
        });
    }

    private contextFor(event: MouseEvent): ContextMenuContext {
        const target = event.target instanceof HTMLElement ? event.target : document.body;
        const path = event.composedPath().filter((node): node is HTMLElement => node instanceof HTMLElement);
        return {event, target, path: path.length > 0 ? path : [target]};
    }

    private contextAt(x: number, y: number): ContextMenuContext {
        const event = new MouseEvent("contextmenu", {clientX: x, clientY: y});
        const target = document.elementFromPoint(x, y);
        const element = target instanceof HTMLElement ? target : document.body;
        const path: HTMLElement[] = [];
        for (let node: HTMLElement | null = element; node; node = node.parentElement) {
            path.push(node);
        }
        return {event, target: element, path};
    }
}

/** The context menu of the app. */
export const ContextMenu = new contextMenu();

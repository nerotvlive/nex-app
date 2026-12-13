import {shallowReactive} from "vue";

/** The side of an element a tooltip prefers. */
export type TooltipPlacement = "top" | "bottom" | "left" | "right";

/** A tooltip with its text and its preferred side. */
export interface TooltipOptions {
    /** The text of the tooltip, empty for no tooltip. */
    text: string;
    /** The preferred side, `top` if missing. The tooltip moves to the other side if there is no room. */
    placement?: TooltipPlacement;
    /** The distance to the element in pixels, 8 if missing. */
    gap?: number;
}

/** What `v-tooltip` accepts: the text, or the text with a side, or nothing for no tooltip. */
export type TooltipValue = string | TooltipOptions | null | undefined | false;

/** The state of the tooltip that is shown, read by the host component. */
export interface TooltipState {
    /** Whether a tooltip is shown. */
    visible: boolean;
    /** The text of the tooltip. */
    text: string;
    /** The preferred side. */
    placement: TooltipPlacement;
    /** The distance to the element in pixels. */
    gap: number;
    /** The element the tooltip belongs to. */
    anchor: Element | null;
}

/** The default distance between an element and its tooltip in pixels. */
const DEFAULT_GAP = 8;

/** The time in milliseconds the pointer rests on an element before its tooltip shows. */
const SHOW_DELAY = 400;

/** The time in milliseconds after a tooltip closed in which the next one shows without delay. */
const GRACE_TIME = 300;

/** The node type of text nodes. */
const TEXT_NODE = 3;

/** Tags that get an `aria-label` from their tooltip if they have no visible text. */
const LABELLED_TAGS = ["BUTTON", "A", "INPUT", "SELECT", "TEXTAREA", "SUMMARY"];

/**
 * The tooltips of the app. Elements get a tooltip with the directive `v-tooltip`, one document wide set of listeners
 * shows it while the pointer rests on the element or the keyboard focuses it. Only one tooltip is shown at a time.
 */
class tooltipRegistry {

    /** The tooltip that is shown right now. */
    public readonly state: TooltipState = shallowReactive({visible: false, text: "", placement: "top", gap: DEFAULT_GAP, anchor: null});

    private readonly targets: WeakMap<Element, TooltipOptions> = new WeakMap();
    private readonly labelled: WeakSet<Element> = new WeakSet();
    private timer: number | undefined;
    private pending: Element | null = null;
    private closedAt = 0;
    private installed = false;

    /**
     * Sets the tooltip of an element, replacing its old one. An empty text removes the tooltip.
     *
     * @param element the element
     * @param value the tooltip
     */
    public register(element: Element, value: TooltipValue): void {
        const options: TooltipOptions | null = this.normalize(value);
        if (options === null) {
            this.targets.delete(element);
            this.updateLabel(element, "");
            if (this.state.anchor === element || this.pending === element) {
                this.hide();
            }
            return;
        }
        this.targets.set(element, options);
        this.updateLabel(element, options.text);
        if (this.state.anchor === element && this.state.visible) {
            this.state.text = options.text;
            this.state.placement = options.placement ?? "top";
            this.state.gap = options.gap ?? DEFAULT_GAP;
        }
    }

    /**
     * Removes the tooltip of an element, for example because the element is gone.
     *
     * @param element the element
     */
    public unregister(element: Element): void {
        this.targets.delete(element);
        this.labelled.delete(element);
        if (this.state.anchor === element || this.pending === element) {
            this.hide();
        }
    }

    /**
     * Finds the element with a tooltip that the target belongs to: the target itself or its nearest ancestor.
     *
     * @param target the element or node an event came from
     * @returns the element with a tooltip, or `null`
     */
    public resolve(target: EventTarget | null): Element | null {
        const node = target as (Element & {nodeType: number}) | null;
        let element: Element | null = node !== null && node.nodeType === TEXT_NODE ? node.parentElement : node;
        while (element !== null) {
            if (this.targets.has(element)) {
                return element;
            }
            element = element.parentElement;
        }
        return null;
    }

    /**
     * Shows a tooltip for an element, for tooltips that are not set with the directive.
     *
     * @param anchor the element
     * @param text the text
     * @param placement the preferred side
     * @param immediate `true` to show it without the delay
     * @param gap the distance to the element in pixels
     */
    public show(anchor: Element, text: string, placement: TooltipPlacement = "top", immediate = false, gap: number = DEFAULT_GAP): void {
        this.cancel();
        if (text.trim() === "") {
            this.hide();
            return;
        }
        const open = (): void => {
            this.timer = undefined;
            this.pending = null;
            if (!anchor.isConnected) {
                return;
            }
            this.state.text = text;
            this.state.placement = placement;
            this.state.gap = gap;
            this.state.anchor = anchor;
            this.state.visible = true;
        };
        const wait: number = immediate || Date.now() - this.closedAt < GRACE_TIME ? 0 : SHOW_DELAY;
        if (wait === 0) {
            open();
            return;
        }
        this.pending = anchor;
        this.timer = window.setTimeout(open, wait);
    }

    /** Closes the tooltip and cancels a tooltip that is about to show. */
    public hide(): void {
        this.cancel();
        if (!this.state.visible) {
            this.state.anchor = null;
            return;
        }
        this.state.visible = false;
        this.state.anchor = null;
        this.closedAt = Date.now();
    }

    /**
     * Starts the listeners of the document. Call once at startup.
     */
    public install(): void {
        if (this.installed) {
            return;
        }
        this.installed = true;
        document.addEventListener("pointerover", (event: PointerEvent): void => {
            this.onPointerOver(event);
        }, true);
        document.addEventListener("pointerout", (event: PointerEvent): void => {
            if (event.relatedTarget === null) {
                this.hide();
            }
        }, true);
        document.addEventListener("focusin", (event: FocusEvent): void => {
            this.onFocusIn(event);
        }, true);
        document.addEventListener("focusout", (): void => {
            this.hide();
        }, true);
        const closing: string[] = ["pointerdown", "keydown", "wheel", "scroll", "contextmenu", "dragstart"];
        closing.forEach((name: string): void => {
            document.addEventListener(name, (): void => {
                this.hide();
            }, true);
        });
        window.addEventListener("blur", (): void => {
            this.hide();
        });
        window.addEventListener("resize", (): void => {
            this.hide();
        });
    }

    private onPointerOver(event: PointerEvent): void {
        if (event.pointerType === "touch") {
            return;
        }
        const element: Element | null = this.resolve(event.target);
        if (element === this.state.anchor && element !== null) {
            return;
        }
        if (element === null) {
            this.hide();
            return;
        }
        const options: TooltipOptions | undefined = this.targets.get(element);
        if (options === undefined) {
            this.hide();
            return;
        }
        if (this.state.visible) {
            this.state.visible = false;
            this.state.anchor = null;
            this.closedAt = Date.now();
        }
        this.show(element, options.text, options.placement ?? "top", false, options.gap ?? DEFAULT_GAP);
    }

    private onFocusIn(event: FocusEvent): void {
        const element: Element | null = this.resolve(event.target);
        if (element === null || !element.matches(":focus-visible")) {
            return;
        }
        const options: TooltipOptions | undefined = this.targets.get(element);
        if (options !== undefined) {
            this.show(element, options.text, options.placement ?? "top", true, options.gap ?? DEFAULT_GAP);
        }
    }

    private cancel(): void {
        if (this.timer !== undefined) {
            window.clearTimeout(this.timer);
            this.timer = undefined;
            this.pending = null;
        }
    }

    private normalize(value: TooltipValue): TooltipOptions | null {
        if (value === null || value === undefined || value === false) {
            return null;
        }
        const options: TooltipOptions = typeof value === "string" ? {text: value} : value;
        if (options.text.trim() === "") {
            return null;
        }
        return options;
    }

    private updateLabel(element: Element, text: string): void {
        const canLabel: boolean = LABELLED_TAGS.includes(element.tagName) || element.hasAttribute("role");
        if (!canLabel) {
            return;
        }
        if (text === "") {
            if (this.labelled.has(element)) {
                element.removeAttribute("aria-label");
                this.labelled.delete(element);
            }
            return;
        }
        const ownLabel: boolean = element.hasAttribute("aria-label") && !this.labelled.has(element);
        const hasText: boolean = (element.textContent ?? "").trim() !== "";
        if (ownLabel || hasText) {
            return;
        }
        element.setAttribute("aria-label", text);
        this.labelled.add(element);
    }
}

/** The tooltips of the app. */
export const Tooltip: tooltipRegistry = new tooltipRegistry();

/**
 * Starts the tooltips of the app. Call once at startup.
 */
export function installTooltips(): void {
    Tooltip.install();
}

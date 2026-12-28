import {ref} from "vue";
import {ZyneonSettings} from "./settings.ts";
import {goInHistory} from "./tabs.ts";

/** A direction of the D-pad or the left stick. */
export type GamepadDirection = "up" | "down" | "left" | "right";

const BUTTON = {
    south: 0, east: 1, west: 2, north: 3,
    lb: 4, rb: 5, lt: 6, rt: 7,
    select: 8, start: 9,
    up: 12, down: 13, left: 14, right: 15
} as const;

const STICK_THRESHOLD = 0.5;
const SCROLL_DEADZONE = 0.2;
const SCROLL_SPEED = 22;
const REPEAT_DELAY = 380;
const REPEAT_INTERVAL = 110;
const REPEAT_INTERVAL_FAST = 60;
const FAST_AFTER_REPEATS = 5;

const FOCUSABLE = [
    "a[href]", "button", "input:not([type=hidden])", "select", "textarea", "summary", "[tabindex]",
    "[role=button]", "[role=tab]", "[role=checkbox]", "[role=switch]", "[contenteditable=true]",
    ".zyn-btn", ".cursor-pointer"
].join(",");
const OVERLAYS = "[role=dialog], .zyn-menu";
const ACTIVE_TAB = ".active, .active-darker, .router-link-active, [aria-selected=true], [aria-current=page]";
const TEXT_INPUTS = new Set(["text", "search", "email", "url", "tel", "password", "number"]);

const lastInZone = new WeakMap<Element, HTMLElement>();
let lastRect: DOMRect | null = null;
let current: HTMLElement | null = null;
let within: HTMLElement | null = null;
let started = false;
let frame = 0;

/** How far the focus ring stands off the focused element, in pixels. */
const RING_GAP = 3;
/** How far the ring and its glow may reach out of the area that shows the element, in pixels. */
const RING_REACH = RING_GAP + 5;
/** The focus ring, created on first use, see `css/gamepad.css`. */
let ring: HTMLDivElement | null = null;

/**
 * `true` while a gamepad is used: from its first input until the mouse or the keyboard is used again. The main window
 * shows a badge meanwhile, because the navigation with gamepads is experimental there.
 */
export const gamepadActive = ref(false);

const pressed = new Map<string, boolean>();
const held = {direction: null as GamepadDirection | null, since: 0, last: 0, repeats: 0};

/**
 * Starts the navigation with gamepads for the whole window: the D-pad and the left stick move the focus to the closest
 * element in that direction, A presses it, B goes back (closes the topmost dialog or menu, the side menu, or goes back
 * in the history), LB/RB switch the tabs of the page (`data-gamepad-tabs="page"`), LT/RT the sections of the main menu
 * (`data-gamepad-tabs="main"`), Start opens the main menu and the right stick scrolls. Nintendo controllers use A and B
 * as labelled. While a gamepad is used, `zyn-gamepad` is set on the root element and the focused element gets
 * `zyn-gamepad-focus`.
 *
 * Besides the usual focusable elements, everything that shows a pointer cursor counts. Buttons inside such an element
 * (like the actions of a card) are reached with down from the element and left again with up or left.
 *
 * Areas can be marked with `data-gamepad-zone`: when the focus enters a zone again, it returns to the element that was
 * focused there last. Elements inside `data-gamepad-ignore` are skipped. Call this once per window.
 */
export function startGamepadNavigation() {
    if (started || typeof navigator.getGamepads !== "function") return;
    started = true;
    window.addEventListener("gamepadconnected", () => {
        if (!frame) frame = requestAnimationFrame(poll);
    });
    const leave = (event: Event) => {
        if (event.isTrusted) setGamepadMode(false);
    };
    window.addEventListener("mousemove", event => {
        if (event.movementX !== 0 || event.movementY !== 0) leave(event);
    }, {passive: true});
    window.addEventListener("pointerdown", leave, {passive: true});
    window.addEventListener("keydown", leave, {passive: true});
    if (Array.from(navigator.getGamepads()).some(Boolean)) frame = requestAnimationFrame(poll);
}

function poll() {
    const pads = Array.from(navigator.getGamepads()).filter((pad): pad is Gamepad => !!pad && pad.connected);
    if (pads.length === 0) {
        frame = 0;
        pressed.clear();
        held.direction = null;
        return;
    }
    const button = (index: number) => pads.some(pad => pad.buttons[remap(pad, index)]?.pressed);
    const axis = (index: number) => pads.reduce((value, pad) => Math.abs(pad.axes[index] ?? 0) > Math.abs(value) ? pad.axes[index] : value, 0);

    const direction: GamepadDirection | null =
        button(BUTTON.up) || axis(1) < -STICK_THRESHOLD ? "up" :
        button(BUTTON.down) || axis(1) > STICK_THRESHOLD ? "down" :
        button(BUTTON.left) || axis(0) < -STICK_THRESHOLD ? "left" :
        button(BUTTON.right) || axis(0) > STICK_THRESHOLD ? "right" : null;
    handleDirection(direction);

    onPress("confirm", button(BUTTON.south), confirm);
    onPress("back", button(BUTTON.east), back);
    onPress("lb", button(BUTTON.lb), () => switchTab(-1, "page"));
    onPress("rb", button(BUTTON.rb), () => switchTab(1, "page"));
    onPress("lt", button(BUTTON.lt), () => switchTab(-1, "main"));
    onPress("rt", button(BUTTON.rt), () => switchTab(1, "main"));
    onPress("start", button(BUTTON.start), toggleMenu);

    const scroll = axis(3);
    if (Math.abs(scroll) > SCROLL_DEADZONE) {
        setGamepadMode(true);
        scrollTarget()?.scrollBy({top: scroll * SCROLL_SPEED});
    }
    placeRing();
    frame = requestAnimationFrame(poll);
}

/**
 * @param value  a computed corner radius, for example `8px`, `50%` or `8px 4px`
 * @param size   the shorter side of the element, for percentages
 * @returns the radius in pixels
 */
function radius(value: string, size: number): number {
    const first = value.split(" ")[0] ?? "0";
    const number = parseFloat(first) || 0;
    return first.endsWith("%") ? number * size / 100 : number;
}

/**
 * Places the focus ring over the focused element, every frame while a gamepad is connected, so it follows scrolling
 * and animations. Its corners are the ones of the element, widened by the gap. It may reach a little out of the areas
 * that cut off their overflow (so it isn't cut off at their edge), but not further, so an element that is scrolled
 * half out of its list doesn't draw its ring over the rest of the page.
 */
function placeRing() {
    const shown = document.documentElement.classList.contains("zyn-gamepad") && !!current?.isConnected;
    if (!shown || !current) {
        ring?.classList.remove("shown");
        return;
    }
    if (!ring) {
        ring = document.createElement("div");
        ring.className = "zyn-gamepad-ring";
        ring.setAttribute("aria-hidden", "true");
        document.body.appendChild(ring);
    }
    const rect = current.getBoundingClientRect();
    if (rect.width < 2 || rect.height < 2) {
        ring.classList.remove("shown");
        return;
    }
    const left = rect.left - RING_GAP;
    const top = rect.top - RING_GAP;
    const width = rect.width + 2 * RING_GAP;
    const height = rect.height + 2 * RING_GAP;
    let clip = {left: -Infinity, top: -Infinity, right: Infinity, bottom: Infinity};
    for (let parent = current.parentElement; parent && parent !== document.body; parent = parent.parentElement) {
        const style = getComputedStyle(parent);
        if (style.overflowX === "visible" && style.overflowY === "visible") continue;
        const area = parent.getBoundingClientRect();
        clip = {
            left: Math.max(clip.left, area.left - RING_REACH), top: Math.max(clip.top, area.top - RING_REACH),
            right: Math.min(clip.right, area.right + RING_REACH), bottom: Math.min(clip.bottom, area.bottom + RING_REACH)
        };
    }
    const style = getComputedStyle(current);
    const shorter = Math.min(rect.width, rect.height);
    const corner = (value: string) => `${Math.max(radius(value, shorter) + RING_GAP, RING_GAP)}px`;
    const glow = RING_REACH - RING_GAP;
    const inset = (edge: number) => `${Math.max(-glow, edge)}px`;
    Object.assign(ring.style, {
        left: `${left}px`, top: `${top}px`, width: `${width}px`, height: `${height}px`,
        borderRadius: [style.borderTopLeftRadius, style.borderTopRightRadius, style.borderBottomRightRadius, style.borderBottomLeftRadius].map(corner).join(" "),
        clipPath: `inset(${inset(clip.top - top)} ${inset(left + width - clip.right)} ${inset(top + height - clip.bottom)} ${inset(clip.left - left)})`
    });
    ring.classList.add("shown");
}

function isNintendo(pad: Gamepad): boolean {
    return /nintendo|pro controller|joy-?con|057e/i.test(pad.id);
}

function remap(pad: Gamepad, index: number): number {
    if (!isNintendo(pad)) return index;
    if (index === BUTTON.south) return BUTTON.east;
    if (index === BUTTON.east) return BUTTON.south;
    return index;
}

function onPress(name: string, down: boolean, action: () => void) {
    const was = pressed.get(name) ?? false;
    pressed.set(name, down);
    if (down && !was) {
        setGamepadMode(true);
        action();
    }
}

function handleDirection(direction: GamepadDirection | null) {
    const now = performance.now();
    if (direction !== held.direction) {
        held.direction = direction;
        held.since = now;
        held.last = now;
        held.repeats = 0;
        if (direction) {
            setGamepadMode(true);
            move(direction);
        }
        return;
    }
    if (!direction || now - held.since < REPEAT_DELAY) return;
    const interval = held.repeats >= FAST_AFTER_REPEATS ? REPEAT_INTERVAL_FAST : REPEAT_INTERVAL;
    if (now - held.last >= interval) {
        held.last = now;
        held.repeats++;
        move(direction);
    }
}

function setGamepadMode(active: boolean) {
    document.documentElement.classList.toggle("zyn-gamepad", active);
    if (gamepadActive.value !== active) gamepadActive.value = active;
    if (!active) {
        current?.classList.remove("zyn-gamepad-focus");
        within?.classList.remove("zyn-gamepad-within");
    } else if (current?.isConnected) {
        current.classList.add("zyn-gamepad-focus");
        within?.classList.add("zyn-gamepad-within");
    }
    placeRing();
}

function isVisible(element: HTMLElement): boolean {
    if (element.closest("[data-gamepad-ignore], [inert], [aria-hidden=true], .collapsable:not(.active) > .content")) return false;
    const rect = element.getBoundingClientRect();
    if (rect.width < 2 || rect.height < 2) return false;
    if (typeof element.checkVisibility === "function") return element.checkVisibility({visibilityProperty: true});
    return getComputedStyle(element).visibility !== "hidden";
}

function isEnabled(element: HTMLElement): boolean {
    if ((element as HTMLButtonElement).disabled || element.closest("fieldset:disabled")) return false;
    if (element.getAttribute("aria-disabled") === "true" || element.classList.contains("disabled")) return false;
    return !(element.getAttribute("tabindex") === "-1" && !element.hasAttribute("data-gamepad-tabindex") && !element.matches(".zyn-btn, .cursor-pointer"));
}

function topOverlay(): HTMLElement | null {
    const overlays = Array.from(document.querySelectorAll<HTMLElement>(OVERLAYS)).filter(isVisible);
    return overlays.at(-1) ?? null;
}

interface Candidates {
    list: HTMLElement[];
    owner: Map<HTMLElement, HTMLElement | null>;
}

function candidates(): Candidates {
    const root: HTMLElement = topOverlay() ?? document.body;
    const found = new Set<HTMLElement>(root.querySelectorAll<HTMLElement>(FOCUSABLE));
    const cursors = new Map<Element, string>();
    const cursor = (element: Element | null) => {
        if (!element) return "";
        let value = cursors.get(element);
        if (value === undefined) {
            value = getComputedStyle(element).cursor;
            cursors.set(element, value);
        }
        return value;
    };
    for (const element of Array.from(root.querySelectorAll<HTMLElement>("*"))) {
        if (element instanceof HTMLElement && cursor(element) === "pointer" && cursor(element.parentElement) !== "pointer") found.add(element);
    }
    const list = Array.from(found).filter(element => isEnabled(element) && isVisible(element)
        && !(element.parentElement?.closest("label") && found.has(element.parentElement.closest("label") as HTMLElement)));
    const set = new Set(list);
    const owner = new Map<HTMLElement, HTMLElement | null>();
    for (const element of list) {
        let parent = element.parentElement;
        while (parent && !set.has(parent)) parent = parent.parentElement;
        owner.set(element, parent);
    }
    return {list, owner};
}

function readingOrder(a: HTMLElement, b: HTMLElement): number {
    const ra = a.getBoundingClientRect();
    const rb = b.getBoundingClientRect();
    return Math.round(ra.top - rb.top) || ra.left - rb.left;
}

function activeElement(): HTMLElement | null {
    if (current?.isConnected && isVisible(current)) return current;
    const focused = document.activeElement as HTMLElement | null;
    return focused && focused !== document.body && focused.matches(FOCUSABLE) && isVisible(focused) ? focused : null;
}

function zoneOf(element: Element): Element | null {
    return element.closest("[data-gamepad-zone]");
}

function focus(element: HTMLElement, owner: HTMLElement | null = null) {
    current?.classList.remove("zyn-gamepad-focus");
    within?.classList.remove("zyn-gamepad-within");
    within = owner;
    owner?.classList.add("zyn-gamepad-within");
    if (!element.matches("a[href], button, input, select, textarea, [tabindex], [contenteditable=true]")) {
        element.setAttribute("tabindex", "-1");
        element.setAttribute("data-gamepad-tabindex", "");
    }
    element.focus({preventScroll: true});
    element.scrollIntoView({block: "nearest", inline: "nearest", behavior: "smooth"});
    element.classList.add("zyn-gamepad-focus");
    current = element;
    lastRect = element.getBoundingClientRect();
    placeRing();
    const zone = zoneOf(element);
    if (zone) lastInZone.set(zone, element);
}

function focusFirst() {
    const {list, owner} = candidates();
    const top = list.filter(element => !owner.get(element));
    const content = top.filter(element => zoneOf(element)?.getAttribute("data-gamepad-zone") === "content");
    const first = (content.length > 0 ? content : top).sort(readingOrder)[0];
    if (first) focus(first);
}

function move(direction: GamepadDirection) {
    const from = activeElement();
    if (from && adjust(from, direction)) return;
    const origin = from?.getBoundingClientRect() ?? lastRect;
    if (!origin) {
        focusFirst();
        return;
    }
    const {list, owner} = candidates();
    const fromOwner = from ? owner.get(from) ?? null : null;
    const children = from ? list.filter(element => owner.get(element) === from) : [];
    if (from && direction === "down" && children.length > 0) {
        focus(children.sort(readingOrder)[0], from);
        return;
    }
    const closest = (pool: HTMLElement[]) => {
        let best: HTMLElement | null = null;
        let bestScore = Infinity;
        for (const element of pool) {
            if (element === from) continue;
            const score = distance(origin, element.getBoundingClientRect(), direction);
            if (score < bestScore) {
                bestScore = score;
                best = element;
            }
        }
        return best;
    };
    if (from && fromOwner) {
        const sibling = closest(list.filter(element => owner.get(element) === fromOwner));
        if (sibling) {
            focus(sibling, fromOwner);
            return;
        }
        if (direction === "up" || direction === "left") {
            focus(fromOwner, owner.get(fromOwner) ?? null);
            return;
        }
    }
    const level = fromOwner ? owner.get(fromOwner) ?? null : null;
    let best = closest(list.filter(element => {
        const elementOwner = owner.get(element) ?? null;
        if (from && (element.contains(from) || from.contains(element))) return false;
        return elementOwner === null || elementOwner === level || elementOwner === fromOwner;
    }));
    if (!best) {
        if (!from) focusFirst();
        return;
    }
    const zone = zoneOf(best);
    if (zone && from && zone !== zoneOf(from)) {
        const remembered = lastInZone.get(zone);
        if (remembered && remembered.isConnected && isVisible(remembered) && isEnabled(remembered)) best = remembered;
    }
    focus(best, owner.get(best) ?? null);
}

function distance(from: DOMRect, to: DOMRect, direction: GamepadDirection): number {
    const tolerance = 2;
    let primary: number;
    let crossFrom: [number, number];
    let crossTo: [number, number];
    switch (direction) {
        case "right":
            if (to.left + to.width / 2 <= from.left + from.width / 2 || to.right <= from.right - tolerance) return Infinity;
            primary = Math.max(0, to.left - from.right);
            crossFrom = [from.top, from.bottom];
            crossTo = [to.top, to.bottom];
            break;
        case "left":
            if (to.left + to.width / 2 >= from.left + from.width / 2 || to.left >= from.left + tolerance) return Infinity;
            primary = Math.max(0, from.left - to.right);
            crossFrom = [from.top, from.bottom];
            crossTo = [to.top, to.bottom];
            break;
        case "down":
            if (to.top + to.height / 2 <= from.top + from.height / 2 || to.bottom <= from.bottom - tolerance) return Infinity;
            primary = Math.max(0, to.top - from.bottom);
            crossFrom = [from.left, from.right];
            crossTo = [to.left, to.right];
            break;
        case "up":
            if (to.top + to.height / 2 >= from.top + from.height / 2 || to.top >= from.top + tolerance) return Infinity;
            primary = Math.max(0, from.top - to.bottom);
            crossFrom = [from.left, from.right];
            crossTo = [to.left, to.right];
            break;
    }
    const gap = Math.max(0, crossTo[0] - crossFrom[1], crossFrom[0] - crossTo[1]);
    const centerOffset = Math.abs((crossTo[0] + crossTo[1]) / 2 - (crossFrom[0] + crossFrom[1]) / 2);
    return primary + gap * 3 + centerOffset * 0.3;
}

function adjust(element: HTMLElement, direction: GamepadDirection): boolean {
    if (direction !== "left" && direction !== "right") return false;
    const step = direction === "right" ? 1 : -1;
    if (element instanceof HTMLInputElement && element.type === "range") {
        if (step > 0) element.stepUp(); else element.stepDown();
        element.dispatchEvent(new Event("input", {bubbles: true}));
        element.dispatchEvent(new Event("change", {bubbles: true}));
        return true;
    }
    if (element instanceof HTMLSelectElement) {
        const options = Array.from(element.options);
        let index = element.selectedIndex;
        do {
            index += step;
        } while (index >= 0 && index < options.length && options[index].disabled);
        if (index < 0 || index >= options.length) return true;
        element.selectedIndex = index;
        element.dispatchEvent(new Event("input", {bubbles: true}));
        element.dispatchEvent(new Event("change", {bubbles: true}));
        return true;
    }
    return false;
}

function confirm() {
    const element = activeElement();
    if (!element) {
        focusFirst();
        return;
    }
    if (element instanceof HTMLSelectElement) {
        try {
            element.showPicker();
        } catch {
            element.focus();
        }
        return;
    }
    if (element instanceof HTMLTextAreaElement || (element instanceof HTMLInputElement && TEXT_INPUTS.has(element.type)) || element.isContentEditable) {
        element.focus();
        return;
    }
    element.click();
}

function dispatchEscape() {
    const target = document.activeElement ?? document.body;
    target.dispatchEvent(new KeyboardEvent("keydown", {key: "Escape", code: "Escape", bubbles: true, cancelable: true}));
}

function back() {
    const overlay = topOverlay();
    if (overlay) {
        const close = overlay.querySelector<HTMLElement>("[data-gamepad-back]");
        if (close && isVisible(close)) close.click();
        else dispatchEscape();
        return;
    }
    if (ZyneonSettings.isMenuExpanded) {
        ZyneonSettings.setMenuExpanded(false);
        return;
    }
    if (!goInHistory("back") && window.history.state?.back) window.history.back();
}

function switchTab(step: number, level: "page" | "main") {
    const groups = Array.from(document.querySelectorAll<HTMLElement>(`[data-gamepad-tabs="${level}"]`)).filter(isVisible);
    const group = level === "page" && groups.length === 0
        ? Array.from(document.querySelectorAll<HTMLElement>('[data-gamepad-tabs="main"]')).find(isVisible)
        : groups.at(-1);
    if (!group || topOverlay()) return;
    const tabs = Array.from(group.querySelectorAll<HTMLElement>(FOCUSABLE)).filter(tab => isEnabled(tab) && isVisible(tab));
    if (tabs.length === 0) return;
    const active = tabs.findIndex(tab => tab.matches(ACTIVE_TAB));
    const next = tabs[(Math.max(active, 0) + step + tabs.length) % tabs.length];
    next.click();
    if (group.contains(activeElement())) focus(next);
}

function toggleMenu() {
    const open = !ZyneonSettings.isMenuExpanded;
    ZyneonSettings.setMenuExpanded(open);
    if (!open) return;
    const menu = document.querySelector<HTMLElement>('[data-gamepad-tabs="main"]');
    const target = menu?.querySelector<HTMLElement>(ACTIVE_TAB) ?? menu?.querySelector<HTMLElement>(FOCUSABLE);
    if (target) focus(target);
}

function scrollTarget(): Element | null {
    let element: Element | null = activeElement();
    while (element) {
        const style = getComputedStyle(element);
        if (/(auto|scroll)/.test(style.overflowY) && element.scrollHeight > element.clientHeight) return element;
        element = element.parentElement;
    }
    const pages = document.querySelector("[data-gamepad-zone=content]");
    if (pages) {
        for (const child of Array.from(pages.querySelectorAll("*"))) {
            const style = getComputedStyle(child);
            if (/(auto|scroll)/.test(style.overflowY) && child.scrollHeight > child.clientHeight) return child;
        }
    }
    return document.scrollingElement;
}

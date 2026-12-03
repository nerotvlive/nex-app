/** A position in viewport coordinates (CSS pixels). */
export interface PointerPosition {
    x: number
    y: number
}

let lastPosition: PointerPosition | null = null;
let installed = false;

/**
 * Starts remembering the last position of the mouse or touch pointer, so dialogs can open next to it. Safe to call more
 * than once.
 */
export function installPointerTracking() {
    if (installed) return;
    installed = true;
    const update = (event: PointerEvent) => {
        lastPosition = {x: event.clientX, y: event.clientY};
    };
    window.addEventListener('pointerdown', update, {capture: true, passive: true});
    window.addEventListener('pointermove', update, {capture: true, passive: true});
}

/**
 * @returns the last known pointer position, `null` if the pointer was not used yet
 */
export function lastPointerPosition(): PointerPosition | null {
    return lastPosition;
}

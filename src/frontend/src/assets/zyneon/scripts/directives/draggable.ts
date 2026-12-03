import type {Directive} from "vue";

interface DragState {
    x: number;
    y: number;
    clamp: () => void;
    cleanup: () => void;
}

const states = new WeakMap<HTMLElement, DragState>();

const HANDLE_SELECTOR = '.zyn-modal-header, header, .header';
const INTERACTIVE_SELECTOR = 'button, input, select, textarea, a, label, [role="button"], [contenteditable], [data-no-drag]';
const DRAG_THRESHOLD = 4;

/**
 * Makes an element movable by dragging its `.zyn-modal-header`, `header` or `.header` (or the element itself if it has
 * none). Dragging only starts after the pointer moved a few pixels, so clicks inside the handle still reach their target.
 * Interactive elements and elements with `data-no-drag` never start a drag. The element stays inside its offset parent.
 * `v-draggable="false"` turns it off.
 */
export const vDraggable: Directive<HTMLElement, boolean | undefined> = {
    mounted(element, binding) {
        if (binding.value === false) return;
        const handle = element.querySelector<HTMLElement>(HANDLE_SELECTOR) ?? element;
        handle.classList.add('zyn-drag-handle');
        const state: DragState = {x: 0, y: 0, clamp: () => {}, cleanup: () => {}};

        const apply = (x: number, y: number) => {
            const bounds = (element.offsetParent as HTMLElement | null)?.getBoundingClientRect() ?? new DOMRect(0, 0, window.innerWidth, window.innerHeight);
            const rect = element.getBoundingClientRect();
            const baseLeft = rect.left - state.x, baseTop = rect.top - state.y;
            state.x = Math.min(Math.max(x, bounds.left - baseLeft), Math.max(bounds.left - baseLeft, bounds.right - baseLeft - rect.width));
            state.y = Math.min(Math.max(y, bounds.top - baseTop), Math.max(bounds.top - baseTop, bounds.bottom - baseTop - rect.height));
            element.style.translate = `${state.x}px ${state.y}px`;
        };
        state.clamp = () => apply(state.x, state.y);

        const onPointerDown = (event: PointerEvent) => {
            if (event.button !== 0 || (event.target as HTMLElement).closest(INTERACTIVE_SELECTOR)) return;
            const downX = event.clientX, downY = event.clientY;
            const startX = downX - state.x, startY = downY - state.y;
            let dragging = false;
            const move = (e: PointerEvent) => {
                if (!dragging) {
                    if (Math.hypot(e.clientX - downX, e.clientY - downY) < DRAG_THRESHOLD) return;
                    dragging = true;
                    handle.setPointerCapture(e.pointerId);
                }
                e.preventDefault();
                apply(e.clientX - startX, e.clientY - startY);
            };
            const up = () => {
                handle.removeEventListener('pointermove', move);
                handle.removeEventListener('pointerup', up);
                handle.removeEventListener('pointercancel', up);
            };
            handle.addEventListener('pointermove', move);
            handle.addEventListener('pointerup', up);
            handle.addEventListener('pointercancel', up);
        };

        handle.addEventListener('pointerdown', onPointerDown);
        window.addEventListener('resize', state.clamp);
        state.cleanup = () => {
            handle.removeEventListener('pointerdown', onPointerDown);
            window.removeEventListener('resize', state.clamp);
        };
        states.set(element, state);
    },
    unmounted(element) {
        states.get(element)?.cleanup();
        states.delete(element);
    }
};

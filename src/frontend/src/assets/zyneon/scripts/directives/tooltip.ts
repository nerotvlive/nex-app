import type {Directive} from "vue";
import {Tooltip, type TooltipValue} from "../tooltip";

declare module "vue" {
    interface GlobalDirectives {
        vTooltip: typeof vTooltip;
    }
}

/**
 * Gives an element a tooltip that shows while the pointer rests on it or the keyboard focuses it. The value is the text,
 * `{text, placement}` to choose the side, or empty for no tooltip: `v-tooltip="t('some.key')"`. Buttons without visible
 * text also get the text as their `aria-label`.
 */
export const vTooltip: Directive<HTMLElement, TooltipValue> = {
    mounted(element, binding) {
        Tooltip.register(element, binding.value);
    },
    updated(element, binding) {
        Tooltip.register(element, binding.value);
    },
    unmounted(element) {
        Tooltip.unregister(element);
    }
};

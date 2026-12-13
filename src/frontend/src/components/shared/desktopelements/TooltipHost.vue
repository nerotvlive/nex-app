<script setup lang="ts">
import {nextTick, ref, watch} from "vue";
import {useRoute} from "vue-router";
import {Tooltip, type TooltipPlacement} from "../../../assets/zyneon/scripts";

/** The distance a tooltip keeps from the edge of the window in pixels. */
const EDGE_GAP = 6;

const state = Tooltip.state;
const route = useRoute();
const root = ref<HTMLElement | null>(null);
const position = ref({x: 0, y: 0, placed: false});

/**
 * Places the tooltip on its preferred side of the element, moves it to the opposite side if it does not fit and keeps
 * it inside the window.
 */
async function place(): Promise<void> {
  position.value = {x: 0, y: 0, placed: false};
  await nextTick();
  const tip: HTMLElement | null = root.value;
  const anchor: Element | null = state.anchor;
  if (!tip || !anchor) {
    return;
  }
  const bounds: DOMRect = anchor.getBoundingClientRect();
  const width: number = tip.offsetWidth;
  const height: number = tip.offsetHeight;
  const gap: number = state.gap;
  const side: TooltipPlacement = chooseSide(bounds, width, height);
  let x: number = bounds.left + bounds.width / 2 - width / 2;
  let y: number = bounds.top + bounds.height / 2 - height / 2;
  if (side === "top") {
    y = bounds.top - height - gap;
  } else if (side === "bottom") {
    y = bounds.bottom + gap;
  } else if (side === "left") {
    x = bounds.left - width - gap;
  } else {
    x = bounds.right + gap;
  }
  position.value = {
    x: Math.max(EDGE_GAP, Math.min(x, window.innerWidth - width - EDGE_GAP)),
    y: Math.max(EDGE_GAP, Math.min(y, window.innerHeight - height - EDGE_GAP)),
    placed: true
  };
}

/**
 * @param bounds the rectangle of the element
 * @param width the width of the tooltip
 * @param height the height of the tooltip
 * @returns the preferred side if the tooltip fits there, otherwise the opposite side
 */
function chooseSide(bounds: DOMRect, width: number, height: number): TooltipPlacement {
  const preferred: TooltipPlacement = state.placement;
  const needed: number = state.gap + EDGE_GAP;
  if (preferred === "top" && bounds.top - height < needed) {
    return "bottom";
  }
  if (preferred === "bottom" && window.innerHeight - bounds.bottom - height < needed) {
    return "top";
  }
  if (preferred === "left" && bounds.left - width < needed) {
    return "right";
  }
  if (preferred === "right" && window.innerWidth - bounds.right - width < needed) {
    return "left";
  }
  return preferred;
}

watch(() => [state.visible, state.text, state.anchor], (): void => {
  if (state.visible && state.anchor) {
    void place();
  } else {
    position.value = {x: 0, y: 0, placed: false};
  }
}, {flush: "post"});

watch(() => route.fullPath, (): void => {
  Tooltip.hide();
});
</script>

<template>
  <Teleport to="body">
    <div v-if="state.visible" ref="root" class="zyn-tooltip" :class="{placed: position.placed}"
         :style="{left: position.x + 'px', top: position.y + 'px'}" role="tooltip">{{ state.text }}</div>
  </Teleport>
</template>

<style>
.zyn-tooltip {
  position: fixed;
  z-index: 100002;
  max-width: 22rem;
  padding: 0.25rem 0.6rem;
  border-radius: var(--zyn-br-sm);
  background: var(--zyn-surface-solid);
  border: 1px solid var(--zyn-ov-brighter-200);
  color: var(--zyn-foreground-alt);
  box-shadow: var(--drop-shadow-md);
  font-size: 0.8rem;
  line-height: 1.35;
  white-space: pre-line;
  overflow-wrap: anywhere;
  pointer-events: none;
  user-select: none;
  visibility: hidden;
}

.zyn-tooltip.placed {
  visibility: visible;
  animation: zyn-tooltip-in 0.12s ease-out;
}

.zyn-animations-none .zyn-tooltip.placed {
  animation: none;
}

@keyframes zyn-tooltip-in {
  from {
    opacity: 0;
  }
  to {
    opacity: 1;
  }
}
</style>

<script setup lang="ts">
import '../../assets/zyneon/css/components/desktop-side-menu.css';
import {ref} from "vue";
import {useI18n} from "vue-i18n";
const { t } = useI18n();

/** The distance between a button and its tooltip in pixels. */
const TOOLTIP_GAP = 10;

const menu = ref<HTMLElement | null>(null);
const tooltip = ref({text: "", top: 0, left: 0, visible: false});

/** Hides the tooltip of a button. */
function hideTooltip(): void {
  tooltip.value.visible = false;
}

/**
 * Shows the label of the hovered button next to it while the menu is folded in, because the labels are clipped then.
 *
 * @param event the mouse event of the menu
 */
function showTooltip(event: MouseEvent): void {
  const root: HTMLElement | null = menu.value;
  const button: HTMLElement | null = (event.target as HTMLElement).closest("a, .zyn-btn");
  const label: string = button?.querySelector("span")?.textContent?.trim() ?? "";
  if (!root || !button || !root.contains(button) || root.classList.contains("active") || label === "") {
    hideTooltip();
    return;
  }
  const bounds: DOMRect = button.getBoundingClientRect();
  tooltip.value = {text: label, top: bounds.top + bounds.height / 2, left: bounds.right + TOOLTIP_GAP, visible: true};
}
</script>

<template>
  <div ref="menu" class="side-menu" @mouseover="showTooltip" @mouseleave="hideTooltip" @click="hideTooltip" @scroll.capture="hideTooltip">

    <div class="top">
      <slot name="top">

      </slot>
    </div>

    <div class="center">
      <slot name="center">
        <a class="zyn-btn compact transparent" onclick="this.parentElement.parentElement.classList.toggle('active')">
          <i class="icon-text-align-justify"></i>
          <span class="grow">{{ t('menu.toggle') }}</span>
        </a>
      </slot>
    </div>

    <div class="bottom">
      <slot name="bottom">

      </slot>
    </div>

    <Teleport to="body">
      <div class="side-menu-tooltip" :class="{visible: tooltip.visible}" :style="{top: tooltip.top + 'px', left: tooltip.left + 'px'}" role="tooltip">{{ tooltip.text }}</div>
    </Teleport>
  </div>
</template>

<style>
.side-menu-tooltip {
  position: fixed;
  z-index: 100000;
  transform: translateY(-50%);
  padding: 0.25rem 0.6rem;
  border-radius: var(--zyn-br-sm);
  background: var(--zyn-surface-solid);
  border: 1px solid var(--zyn-ov-brighter-200);
  color: var(--zyn-foreground-alt);
  box-shadow: var(--drop-shadow-md);
  font-size: 0.8rem;
  white-space: nowrap;
  pointer-events: none;
  opacity: 0;
  transition: opacity 0.12s ease;
}

.side-menu-tooltip.visible {
  opacity: 1;
}
</style>

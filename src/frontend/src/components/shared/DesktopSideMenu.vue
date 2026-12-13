<script setup lang="ts">
import '../../assets/zyneon/css/components/desktop-side-menu.css';
import {ref} from "vue";
import {useI18n} from "vue-i18n";
import {Tooltip} from "../../assets/zyneon/scripts";
const { t } = useI18n();

/** The distance between a button and its tooltip in pixels: the margin of the button plus a gap to the content border. */
const TOOLTIP_GAP = 16;

const menu = ref<HTMLElement | null>(null);

/**
 * Gives the hovered button a tooltip with its label next to it while the menu is folded in, because the labels are
 * clipped then. The tooltip is removed again while the menu is open.
 *
 * @param event the mouse event of the menu
 */
function showTooltip(event: MouseEvent): void {
  const root: HTMLElement | null = menu.value;
  const button: HTMLElement | null = (event.target as HTMLElement).closest("a, .zyn-btn");
  if (!root || !button || !root.contains(button)) {
    return;
  }
  const label: string = button.querySelector("span")?.textContent?.trim() ?? "";
  if (root.classList.contains("active") || label === "") {
    Tooltip.unregister(button);
    return;
  }
  Tooltip.register(button, {text: label, placement: "right", gap: TOOLTIP_GAP});
  Tooltip.show(button, label, "right", true, TOOLTIP_GAP);
}
</script>

<template>
  <div ref="menu" class="side-menu" @mouseover="showTooltip">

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
  </div>
</template>

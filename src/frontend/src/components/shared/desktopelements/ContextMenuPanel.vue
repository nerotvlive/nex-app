<script setup lang="ts">
import {onMounted, ref} from "vue";
import {ContextMenu, isSelectable, type ResolvedEntry, type ResolvedItem} from "../../../assets/zyneon/scripts/contextMenu";

const props = withDefaults(
    defineProps<{
      /** The entries of this level. */
      entries: ResolvedEntry[]
      /** How many levels are above this one, 0 for the main menu. */
      depth?: number
    }>(),
    {
      depth: 0
    }
)

/** The distance a submenu keeps from the edge of the window in pixels. */
const EDGE_GAP = 4;

const state = ContextMenu.state;
const root = ref<HTMLElement | null>(null);
const flipped = ref(false);
const shift = ref(0);

onMounted(() => {
  if (props.depth === 0 || !root.value) {
    return;
  }
  const bounds: DOMRect = root.value.getBoundingClientRect();
  flipped.value = bounds.right > window.innerWidth - EDGE_GAP;
  shift.value = Math.min(0, window.innerHeight - EDGE_GAP - bounds.bottom);
});

/**
 * Highlights an entry when the pointer enters it, which opens its submenu.
 *
 * @param index the index of the entry on this level
 * @param entry the entry
 */
function highlight(index: number, entry: ResolvedEntry): void {
  const above: number[] = state.path.slice(0, props.depth);
  state.path = isSelectable(entry) ? [...above, index] : above;
}

/**
 * Chooses an entry, an entry with a submenu only opens it.
 *
 * @param index the index of the entry on this level
 * @param item  the entry
 */
function choose(index: number, item: ResolvedItem): void {
  if (item.disabled) {
    return;
  }
  if (item.children) {
    state.path = [...state.path.slice(0, props.depth), index];
    return;
  }
  ContextMenu.choose(item);
}
</script>

<template>
  <ul ref="root" class="zyn-context-menu-list" :class="{'sub': depth > 0, 'flipped': flipped}" :style="depth > 0 ? {top: 'calc(-0.25rem + ' + shift + 'px)'} : undefined" role="menu">
    <template v-for="(entry, index) in entries" :key="index">
      <li v-if="'separator' in entry" class="zyn-context-menu-separator" role="separator"></li>
      <li v-else-if="'heading' in entry" class="zyn-context-menu-heading" role="presentation">{{ entry.heading }}</li>
      <li v-else class="zyn-context-menu-entry" role="none">
        <button type="button" :role="entry.checked ? 'menuitemcheckbox' : 'menuitem'" :aria-checked="entry.checked ? true : undefined" :aria-disabled="entry.disabled ? true : undefined" :aria-haspopup="entry.children ? 'menu' : undefined"
                v-tooltip="entry.title" :class="{'highlighted': state.path[depth] === index, 'danger': entry.danger, 'disabled': entry.disabled, 'checked': entry.checked}"
                @mouseenter="highlight(index, entry)" @click="choose(index, entry)">
          <span v-if="entry.badge" class="zyn-context-menu-icon"><span class="skin-editor-target-badge" :class="entry.badge.className">{{ entry.badge.text }}</span></span>
          <i v-else-if="entry.icon" class="zyn-context-menu-icon" :class="entry.icon"></i>
          <i v-else class="zyn-context-menu-icon"></i>
          <span class="zyn-context-menu-label">{{ entry.label }}</span>
          <i v-if="entry.checked" class="bi bi-check2 zyn-context-menu-check"></i>
          <kbd v-if="entry.shortcut">{{ entry.shortcut }}</kbd>
          <i v-if="entry.children" class="bi bi-chevron-right zyn-context-menu-arrow"></i>
        </button>
        <ContextMenuPanel v-if="entry.children && state.path[depth] === index" :entries="entry.children" :depth="depth + 1"/>
      </li>
    </template>
  </ul>
</template>

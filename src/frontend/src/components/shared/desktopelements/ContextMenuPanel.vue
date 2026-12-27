<script setup lang="ts">
import {computed, nextTick, onMounted, ref, watch} from "vue";
import {ContextMenu, isSelectable, type ResolvedEntry, type ResolvedItem} from "../../../assets/zyneon/scripts/contextMenu";

const props = withDefaults(
    defineProps<{
      /** The entries of this level. */
      entries: ResolvedEntry[]
      /** How many levels are above this one, 0 for the main menu. */
      depth?: number
      /** The bounds of the entry that opened this submenu, `null` for the main menu. */
      anchor?: DOMRect | null
    }>(),
    {
      depth: 0,
      anchor: null
    }
)

/** The distance a submenu keeps from the edge of the window in pixels. */
const EDGE_GAP = 4;
/** The gap between an entry and its submenu in pixels. */
const SUBMENU_GAP = 4;

const state = ContextMenu.state;
const root = ref<HTMLElement | null>(null);
const buttons = new Map<number, HTMLElement>();
const position = ref<{ left: number, top: number } | null>(null);
const childAnchor = ref<DOMRect | null>(null);

/** The entry of this level whose submenu is open, `null` if none is. */
const openChild = computed<{ index: number, item: ResolvedItem } | null>(() => {
  const index: number | undefined = state.path[props.depth];
  if (index === undefined) {
    return null;
  }
  const entry: ResolvedEntry | undefined = props.entries[index];
  if (!entry || !isSelectable(entry) || !entry.children) {
    return null;
  }
  return {index, item: entry};
});

/**
 * Keeps the element of an entry, to place its submenu and to scroll it into view.
 *
 * @param index the index of the entry
 * @param element the button of the entry, `null` when it is removed
 */
function remember(index: number, element: unknown): void {
  if (element instanceof HTMLElement) {
    buttons.set(index, element);
  } else {
    buttons.delete(index);
  }
}

/**
 * Places a submenu next to the entry that opened it, on the other side if there is no room, and inside the window.
 */
function place(): void {
  if (props.depth === 0 || !root.value || !props.anchor) {
    return;
  }
  const bounds: DOMRect = root.value.getBoundingClientRect();
  let left: number = props.anchor.right + SUBMENU_GAP;
  if (left + bounds.width > window.innerWidth - EDGE_GAP) {
    left = Math.max(EDGE_GAP, props.anchor.left - bounds.width - SUBMENU_GAP);
  }
  const top: number = Math.max(EDGE_GAP, Math.min(props.anchor.top - SUBMENU_GAP, window.innerHeight - bounds.height - EDGE_GAP));
  position.value = {left, top};
}

/**
 * Remembers where the entry with the open submenu is, so the submenu can be placed next to it.
 */
function updateChildAnchor(): void {
  const child = openChild.value;
  childAnchor.value = child ? buttons.get(child.index)?.getBoundingClientRect() ?? null : null;
}

/**
 * Closes the submenu of this level when the list scrolls, its place would no longer match.
 */
function onListScroll(): void {
  if (state.path.length > props.depth + 1) {
    state.path = state.path.slice(0, props.depth + 1);
  }
}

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
 * Chooses an entry. An entry with a submenu opens it, unless it has an action of its own: then the click runs the
 * action and hovering opens the submenu.
 *
 * @param index the index of the entry on this level
 * @param item  the entry
 */
function choose(index: number, item: ResolvedItem): void {
  if (item.disabled) {
    return;
  }
  if (item.children && !item.action) {
    state.path = [...state.path.slice(0, props.depth), index];
    return;
  }
  ContextMenu.choose(item);
}

onMounted(async () => {
  await nextTick();
  place();
});

watch(() => state.path[props.depth], async index => {
  await nextTick();
  if (index !== undefined) {
    buttons.get(index)?.scrollIntoView({block: "nearest"});
  }
  updateChildAnchor();
});

watch(() => props.anchor, async () => {
  await nextTick();
  place();
});
</script>

<template>
  <div ref="root" class="zyn-context-menu-level" :class="{'sub': depth > 0, 'placed': depth === 0 || position !== null}"
       :style="depth > 0 && position ? {left: position.left + 'px', top: position.top + 'px'} : undefined">
    <ul class="zyn-context-menu-list" role="menu" @scroll="onListScroll">
      <template v-for="(entry, index) in entries" :key="index">
        <li v-if="'separator' in entry" class="zyn-context-menu-separator" role="separator"></li>
        <li v-else-if="'heading' in entry" class="zyn-context-menu-heading" role="presentation">{{ entry.heading }}</li>
        <li v-else class="zyn-context-menu-entry" role="none">
          <button :ref="element => remember(index, element)" type="button" :role="entry.checked ? 'menuitemcheckbox' : 'menuitem'" :aria-checked="entry.checked ? true : undefined"
                  :aria-disabled="entry.disabled ? true : undefined" :aria-haspopup="entry.children ? 'menu' : undefined"
                  v-tooltip="entry.title" :class="{'highlighted': state.path[depth] === index, 'danger': entry.danger, 'disabled': entry.disabled, 'checked': entry.checked}"
                  @mouseenter="highlight(index, entry)" @click="choose(index, entry)">
            <span v-if="entry.badge" class="zyn-context-menu-icon"><span class="skin-editor-target-badge" :class="entry.badge.className">{{ entry.badge.text }}</span></span>
            <i v-else-if="entry.icon" class="zyn-context-menu-icon" :class="entry.icon"></i>
            <i v-else class="zyn-context-menu-icon"></i>
            <span class="zyn-context-menu-label">{{ entry.label }}</span>
            <i v-if="entry.checked" class="icon-check zyn-context-menu-check"></i>
            <kbd v-if="entry.shortcut">{{ entry.shortcut }}</kbd>
            <i v-if="entry.children" class="icon-chevron-right zyn-context-menu-arrow"></i>
          </button>
        </li>
      </template>
    </ul>
    <ContextMenuPanel v-if="openChild && childAnchor" :key="openChild.index" :entries="openChild.item.children ?? []" :depth="depth + 1" :anchor="childAnchor"/>
  </div>
</template>

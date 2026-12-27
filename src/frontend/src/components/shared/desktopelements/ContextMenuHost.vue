<script setup lang="ts">
import {nextTick, onBeforeUnmount, ref, watch} from "vue";
import {useRoute} from "vue-router";
import {ContextMenu, isSelectable, type ResolvedEntry, type ResolvedItem} from "../../../assets/zyneon/scripts";
import ContextMenuPanel from "./ContextMenuPanel.vue";

/** The distance the menu keeps from the edge of the window in pixels. */
const EDGE_GAP = 4;

const state = ContextMenu.state;
const route = useRoute();
const root = ref<HTMLElement | null>(null);
const position = ref({x: 0, y: 0, placed: false});

/**
 * Places the menu at the pointer and moves it inside the window if it would stick out.
 */
async function place(): Promise<void> {
  position.value = {x: state.x, y: state.y, placed: false};
  await nextTick();
  const bounds: DOMRect | undefined = root.value?.getBoundingClientRect();
  if (!bounds) {
    return;
  }
  position.value = {
    x: Math.max(EDGE_GAP, Math.min(state.x, window.innerWidth - bounds.width - EDGE_GAP)),
    y: Math.max(EDGE_GAP, Math.min(state.y, window.innerHeight - bounds.height - EDGE_GAP)),
    placed: true
  };
}

/**
 * @param depth how many levels are open above the entries
 * @returns the entries of that level
 */
function levelEntries(depth: number): ResolvedEntry[] {
  let entries: ResolvedEntry[] = state.entries;
  for (let level = 0; level < depth; level++) {
    const item = entries[state.path[level]] as ResolvedItem | undefined;
    entries = item?.children ?? [];
  }
  return entries;
}

/**
 * Moves the highlight on the deepest open level, wrapping around at the ends.
 *
 * @param step 1 for the next entry, -1 for the previous one, 0 and a target for the first or last
 * @param target `first` or `last` to jump instead of stepping
 */
function move(step: number, target?: "first" | "last"): void {
  const depth: number = Math.max(0, state.path.length - 1);
  const entries: ResolvedEntry[] = levelEntries(depth);
  const selectable: number[] = entries.map((entry, index) => isSelectable(entry) ? index : -1).filter(index => index >= 0);
  if (selectable.length === 0) {
    return;
  }
  let next: number;
  if (target === "first") {
    next = selectable[0];
  } else if (target === "last") {
    next = selectable[selectable.length - 1];
  } else {
    const current: number = selectable.indexOf(state.path[depth] ?? -1);
    next = selectable[(current + step + selectable.length) % selectable.length];
    if (current < 0 && step < 0) {
      next = selectable[selectable.length - 1];
    }
  }
  state.path = [...state.path.slice(0, depth), next];
}

/** Opens the submenu of the highlighted entry and highlights its first entry. */
function enter(): void {
  const depth: number = Math.max(0, state.path.length - 1);
  const item = levelEntries(depth)[state.path[depth]] as ResolvedItem | undefined;
  if (!item?.children) {
    return;
  }
  const first: number = item.children.findIndex(entry => isSelectable(entry));
  if (first >= 0) {
    state.path = [...state.path, first];
  }
}

/** Chooses the highlighted entry; an entry with a submenu opens it, unless it has an action of its own (the right arrow still opens the submenu). */
function activate(): void {
  const depth: number = Math.max(0, state.path.length - 1);
  const item = levelEntries(depth)[state.path[depth]] as ResolvedItem | undefined;
  if (!item || item.disabled) {
    return;
  }
  if (item.children && !item.action) {
    enter();
  } else {
    ContextMenu.choose(item);
  }
}

function onKeyDown(event: KeyboardEvent): void {
  switch (event.key) {
    case "ArrowDown":
      move(1);
      break;
    case "ArrowUp":
      move(-1);
      break;
    case "Home":
      move(0, "first");
      break;
    case "End":
      move(0, "last");
      break;
    case "ArrowRight":
      enter();
      break;
    case "ArrowLeft":
      if (state.path.length > 1) {
        state.path = state.path.slice(0, -1);
      }
      break;
    case "Enter":
    case " ":
      activate();
      break;
    case "Escape":
    case "Tab":
      ContextMenu.close();
      break;
    default:
      return;
  }
  event.preventDefault();
  event.stopPropagation();
}

function isOutside(event: Event): boolean {
  return !root.value?.contains(event.target as Node);
}

function onPointerDown(event: PointerEvent): void {
  if (isOutside(event)) {
    ContextMenu.close();
  }
}

function onOutsideContextMenu(event: Event): void {
  if (isOutside(event)) {
    ContextMenu.close();
  }
}

/**
 * Closes the menu when the user scrolls elsewhere with the wheel. Scrolling by the page itself, for example a log that
 * follows new lines, leaves it open; a drag on a scroll bar starts with a pointer down and closes it there.
 *
 * @param event the wheel event
 */
function onScroll(event: Event): void {
  if (isOutside(event)) {
    ContextMenu.close();
  }
}

function close(): void {
  ContextMenu.close();
}

function listen(): void {
  window.addEventListener("keydown", onKeyDown, true);
  window.addEventListener("pointerdown", onPointerDown, true);
  window.addEventListener("contextmenu", onOutsideContextMenu, true);
  window.addEventListener("wheel", onScroll, {capture: true, passive: true});
  window.addEventListener("blur", close);
  window.addEventListener("resize", close);
}

function unlisten(): void {
  window.removeEventListener("keydown", onKeyDown, true);
  window.removeEventListener("pointerdown", onPointerDown, true);
  window.removeEventListener("contextmenu", onOutsideContextMenu, true);
  window.removeEventListener("wheel", onScroll, true);
  window.removeEventListener("blur", close);
  window.removeEventListener("resize", close);
}

watch(() => state.open, open => {
  if (open) {
    listen();
    void place();
  } else {
    unlisten();
  }
});

watch(() => state.entries, () => {
  if (state.open) {
    void place();
  }
});

watch(() => route.fullPath, close);

onBeforeUnmount(unlisten);
</script>

<template>
  <Teleport to="body">
    <div v-if="state.open" ref="root" class="zyn-context-menu" :class="{'placed': position.placed}" :style="{left: position.x + 'px', top: position.y + 'px'}" @mousedown.prevent @contextmenu.prevent>
      <ContextMenuPanel :entries="state.entries" :depth="0"/>
    </div>
  </Teleport>
</template>

<style>
.zyn-context-menu {
  position: fixed;
  z-index: 100001;
  min-width: 12rem;
  padding: 0.25rem;
  border-radius: var(--zyn-br-sm);
  background: var(--zyn-surface-solid);
  border: 1px solid var(--zyn-ov-brighter-200);
  color: var(--zyn-foreground-alt);
  box-shadow: var(--drop-shadow-md);
  font-size: 0.8rem;
  user-select: none;
  visibility: hidden;
}

.zyn-context-menu.placed {
  visibility: visible;
  animation: zyn-context-menu-in 0.1s ease-out;
}

.zyn-animations-none .zyn-context-menu.placed {
  animation: none;
}

@keyframes zyn-context-menu-in {
  from {
    opacity: 0;
    transform: scale(0.97);
  }
  to {
    opacity: 1;
    transform: scale(1);
  }
}

.zyn-context-menu-list {
  display: flex;
  flex-direction: column;
  margin: 0;
  padding: 0;
  list-style: none;
  max-height: calc(100vh - 1.25rem);
  overflow-y: auto;
  overscroll-behavior: contain;
}

.zyn-context-menu-level.sub {
  position: fixed;
  z-index: 1;
  min-width: 12rem;
  padding: 0.25rem;
  border-radius: var(--zyn-br-sm);
  background: var(--zyn-surface-solid);
  border: 1px solid var(--zyn-ov-brighter-200);
  box-shadow: var(--drop-shadow-md);
  visibility: hidden;
}

.zyn-context-menu-level.sub.placed {
  visibility: visible;
}

.zyn-context-menu-entry {
  position: relative;
}

.zyn-context-menu-entry > button {
  display: flex;
  align-items: center;
  gap: 0.6rem;
  width: 100%;
  padding: 0.3rem 0.6rem;
  border-radius: calc(var(--zyn-br-sm) * 0.7);
  text-align: left;
  white-space: nowrap;
  color: var(--zyn-foreground);
  cursor: pointer;
}

.zyn-context-menu-entry > button.highlighted {
  background: var(--zyn-hover);
  color: var(--zyn-foreground-alt);
}

.zyn-context-menu-entry > button.danger.highlighted {
  background: var(--zyn-bg-danger);
  color: var(--zyn-foreground-alt);
}

.zyn-context-menu-entry > button.disabled {
  opacity: 0.4;
  cursor: default;
}

.zyn-context-menu-icon, .zyn-context-menu-check, .zyn-context-menu-arrow {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  line-height: 1;
}

.zyn-context-menu-icon::before, .zyn-context-menu-check::before, .zyn-context-menu-arrow::before {
  display: block;
  line-height: 1;
  vertical-align: 0;
}

.zyn-context-menu-icon {
  width: 1rem;
  height: 1rem;
  flex-shrink: 0;
  font-size: 0.9rem;
}

.zyn-context-menu-entry > button.checked .zyn-context-menu-icon {
  color: var(--zyn-accent);
}

.zyn-context-menu-label {
  flex-grow: 1;
  overflow: hidden;
  text-overflow: ellipsis;
}

.zyn-context-menu-entry kbd {
  margin-left: 1.5rem;
  opacity: 0.5;
  font-family: inherit;
}

.zyn-context-menu-arrow {
  margin-left: 0.5rem;
  opacity: 0.6;
  font-size: 0.7rem;
}

.zyn-context-menu-heading {
  padding: 0.3rem 0.6rem 0.1rem;
  font-size: 0.7rem;
  text-transform: uppercase;
  letter-spacing: 0.04em;
  opacity: 0.5;
}

.zyn-context-menu-separator {
  height: 1px;
  margin: 0.25rem 0.2rem;
  background: var(--zyn-ov-brighter-200);
}
</style>

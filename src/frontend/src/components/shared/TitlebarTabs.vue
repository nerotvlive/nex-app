<script setup lang="ts">
import {computed, nextTick, onBeforeUnmount, onMounted, ref, watch} from "vue";
import {useRoute, useRouter} from "vue-router";
import {useI18n} from "vue-i18n";
import {
  activateTab, activeTab, activeTabId, addToGroup, newTabPage, appTabs, type AppTab, closeGroup, closeOtherTabs, closeTab, followPage, groupOf, groupTab, openTab, pageKey, placeTab,
  pageOwnsTabShortcuts, pagePath, removeFromGroup, renameGroup, setGroupColor, setPinned, TAB_GROUP_COLORS, type TabGroup, type TabGroupColor, tabGroups, tabTitle,
  toggleGroupCollapsed, ungroup
} from "../../assets/zyneon/scripts/tabs.ts";
import {type ContextMenuEntry, vContextMenu} from "../../assets/zyneon/scripts";

const route = useRoute();
const router = useRouter();
const {t} = useI18n();

/** How a page of the app looks as a tab. */
interface PageInfo {
  /** The translation key of the name. */
  labelKey?: string;
  /** The name, used if there is no {@link labelKey}. */
  label?: string;
  /** The CSS classes of the icon. */
  icon: string;
}

/** Something in the row of tabs: the label of a group, or a tab. */
type StripItem = { kind: 'group', key: string, group: TabGroup, count: number } | { kind: 'tab', key: string, tab: AppTab, group: TabGroup | null };

/** The pages with their own name and icon, by the start of their path. */
const PAGES: { path: string, info: PageInfo }[] = [
  {path: '/dashboard', info: {labelKey: 'menu.dashboard', icon: 'icon-gallery-vertical-end'}},
  {path: '/discover', info: {labelKey: 'menu.discover', icon: 'icon-compass'}},
  {path: '/search', info: {labelKey: 'menu.discover', icon: 'icon-compass'}},
  {path: '/library', info: {labelKey: 'menu.library', icon: 'icon-library'}},
  {path: '/skins', info: {labelKey: 'menu.skins', icon: 'icon-shirt'}},
  {path: '/skineditor', info: {label: 'Skin Editor', icon: 'icon-paintbrush'}},
  {path: '/resource', info: {labelKey: 'pages.resource.title', icon: 'icon-package'}},
  {path: '/downloads', info: {labelKey: 'menu.downloads', icon: 'icon-download'}},
  {path: '/settings', info: {labelKey: 'menu.settings', icon: 'icon-bolt'}},
  {path: '/tools', info: {labelKey: 'pages.tools.title', icon: 'icon-wrench'}}
];

/** How far the pointer has to move on a tab before the tab is dragged instead of clicked, in pixels. */
const DRAG_DISTANCE = 6;
/** How close to an edge of the tabs the pointer has to be while dragging to scroll them, in pixels. */
const DRAG_SCROLL_EDGE = 24;
/** The colours of groups in the order of the menu. */
const GROUP_COLORS = Object.keys(TAB_GROUP_COLORS) as TabGroupColor[];

/**
 * @returns the name and icon of the page at a path
 */
const pageOf = (path: string): PageInfo => {
  const clean = pagePath(path);
  const page = PAGES.find(entry => clean === entry.path || clean.startsWith(entry.path + '/'));
  if (page) return page.info;
  const title = router.resolve(path).meta.title;
  return {label: typeof title === 'string' ? title : clean, icon: 'icon-file'};
};

/**
 * @returns the translated usual name of the page of a tab
 */
const pageNameOf = (tab: AppTab): string => {
  const info = pageOf(tab.path);
  return info.labelKey ? t(info.labelKey) : info.label ?? tab.path;
};

/**
 * @returns the name of a tab: what its page asks for with the page, or the part around it, in brackets behind it,
 * else the usual name of the page
 */
const labelOf = (tab: AppTab): string => {
  const page = pageNameOf(tab);
  const own = tabTitle(pageKey(tab.id, tab.path));
  if (!own) return page;
  const context = own.context ?? (own.title !== page ? page : null);
  return context ? own.title + ' (' + context + ')' : own.title;
};

/**
 * @returns the icon of a tab: what its page asks for, else the icon of the page
 */
const iconOf = (tab: AppTab): string => tabTitle(pageKey(tab.id, tab.path))?.icon ?? pageOf(tab.path).icon;

/**
 * @returns the name of a group, or the name of its colour if it has none
 */
const groupNameOf = (group: TabGroup): string => group.name || t('titlebar.tabs.colors.' + group.color);

/** The labels of the groups and the tabs in the order of the title bar, tabs of collapsed groups left out. */
const items = computed<StripItem[]>(() => {
  const result: StripItem[] = [];
  let previous: number | null = null;
  for (const tab of appTabs.value) {
    const group = groupOf(tab.group);
    if (group && group.id !== previous) {
      result.push({kind: 'group', key: 'group-' + group.id, group, count: appTabs.value.filter(entry => entry.group === group.id).length});
    }
    previous = group?.id ?? null;
    if (group?.collapsed && tab.id !== activeTabId.value) continue;
    result.push({kind: 'tab', key: 'tab-' + tab.id, tab, group});
  }
  return result;
});

/**
 * Shows the page of a tab, if it is not shown already.
 */
const show = (tab: AppTab | null) => {
  if (tab && tab.path !== route.fullPath) void router.push(tab.path);
};

const newTab = (group: number | null = null) => show(openTab(newTabPage(), group));

const duplicateTab = (tab: AppTab) => show(openTab(tab.path, tab.group ?? null));

const closeOthers = (tab: AppTab) => {
  closeOtherTabs(tab.id);
  show(tab);
};

/** The group whose name is being edited, `null` while none is. */
const renaming = ref<number | null>(null);
const renameValue = ref('');

const startRename = (group: TabGroup) => {
  renaming.value = group.id;
  renameValue.value = group.name;
  void nextTick(() => {
    const input = strip.value?.querySelector<HTMLInputElement>('.titlebar-group-input');
    input?.focus();
    input?.select();
  });
};

const finishRename = (save: boolean) => {
  const id = renaming.value;
  renaming.value = null;
  if (save && id !== null) renameGroup(id, renameValue.value);
};

/**
 * @returns the entries to pick a colour for a group
 */
const colorEntries = (group: TabGroup): ContextMenuEntry[] => GROUP_COLORS.map(color => ({
  id: 'groupColor-' + color,
  labelKey: 'titlebar.tabs.colors.' + color,
  icon: 'zyn-icon-dot titlebar-group-color-' + color,
  checked: group.color === color,
  action: () => setGroupColor(group.id, color)
}));

/**
 * @returns the context menu of a tab
 */
const tabMenu = (tab: AppTab): ContextMenuEntry[] => [
  {id: 'newTab', labelKey: 'titlebar.tabs.new', icon: 'icon-plus', shortcut: 'Ctrl+T', action: () => newTab()},
  {id: 'duplicateTab', labelKey: 'titlebar.tabs.duplicate', icon: 'icon-copy', action: () => duplicateTab(tab)},
  {id: 'pinTab', labelKey: tab.pinned ? 'titlebar.tabs.unpin' : 'titlebar.tabs.pin', icon: tab.pinned ? 'icon-pin-off' : 'icon-pin', action: () => setPinned(tab.id, !tab.pinned)},
  {separator: true},
  {id: 'newGroup', labelKey: 'titlebar.tabs.newGroup', icon: 'icon-folder-plus', action: () => {
    const group = groupTab(tab.id);
    if (group) startRename(group);
  }},
  {
    id: 'addToGroup', labelKey: 'titlebar.tabs.addToGroup', icon: 'icon-folder-input', visible: tabGroups.value.some(group => group.id !== tab.group),
    children: tabGroups.value.filter(group => group.id !== tab.group).map(group => ({
      id: 'addToGroup-' + group.id, label: groupNameOf(group), icon: 'zyn-icon-dot titlebar-group-color-' + group.color, action: () => addToGroup(tab.id, group.id)
    }))
  },
  {id: 'removeFromGroup', labelKey: 'titlebar.tabs.removeFromGroup', icon: 'icon-folder-minus', visible: tab.group !== null && tab.group !== undefined, action: () => removeFromGroup(tab.id)},
  {separator: true},
  {id: 'closeTab', labelKey: 'titlebar.tabs.close', icon: 'icon-x', shortcut: 'Ctrl+W', disabled: appTabs.value.length <= 1, action: () => show(closeTab(tab.id))},
  {id: 'closeOtherTabs', labelKey: 'titlebar.tabs.closeOthers', icon: 'icon-copy-x', disabled: appTabs.value.length <= 1, action: () => closeOthers(tab)}
];

/**
 * @returns the context menu of the label of a group
 */
const groupMenu = (group: TabGroup): ContextMenuEntry[] => [
  {id: 'renameGroup', labelKey: 'titlebar.tabs.group.rename', icon: 'icon-pencil', action: () => startRename(group)},
  {id: 'groupColor', labelKey: 'titlebar.tabs.group.color', icon: 'icon-palette', children: colorEntries(group)},
  {id: 'collapseGroup', labelKey: group.collapsed ? 'titlebar.tabs.group.expand' : 'titlebar.tabs.group.collapse', icon: group.collapsed ? 'icon-chevrons-left-right' : 'icon-chevrons-right-left', action: () => toggleGroupCollapsed(group.id)},
  {separator: true},
  {id: 'newTabInGroup', labelKey: 'titlebar.tabs.group.newTab', icon: 'icon-plus', action: () => newTab(group.id)},
  {id: 'ungroup', labelKey: 'titlebar.tabs.group.ungroup', icon: 'icon-folder-x', action: () => ungroup(group.id)},
  {id: 'closeGroup', labelKey: 'titlebar.tabs.group.close', icon: 'icon-x', danger: true, action: () => show(closeGroup(group.id))}
];

const strip = ref<HTMLElement | null>(null);

/** Something in the row while a tab is dragged, measured when the drag started, in pixels of the scrolled row. */
interface DragSlot {
  /** The key of the item, see {@link StripItem}. */
  key: string;
  /** A tab or the label of a group. */
  kind: 'tab' | 'group';
  /** The id of the tab or of the group. */
  id: number;
  /** The group of a tab, or the group of a label. */
  group: number | null;
  /** Whether the tab is pinned. */
  pinned: boolean;
  left: number;
  right: number;
  center: number;
}

/** A tab that is dragged: the pointer holds it and the others make room. */
interface DragState {
  /** The dragged tab. */
  id: number;
  /** Where the pointer pressed, in screen pixels, and how far the row was scrolled then. */
  startX: number;
  startScroll: number;
  /** Whether the pointer moved far enough to drag. */
  dragging: boolean;
  /** Whether the dragged tab is pinned. */
  pinned: boolean;
  /** Where the dragged tab was and how much room it takes with the gap. */
  center: number;
  space: number;
  /** The index of the dragged tab among all items of the row. */
  from: number;
  /** The other items of the row. */
  others: DragSlot[];
  /** Where the tab would land among the others, and the group it would join. */
  target: number;
  group: number | null;
}

/** The tab the pointer holds, `null` while none is. */
let drag: DragState | null = null;
/** Set after a tab was dragged, so letting go doesn't count as a click. */
let dragged = false;
/** The key of the dragged item, it follows the pointer. */
const draggingKey = ref<string | null>(null);
/** How far the dragged tab is moved from its place, in pixels. */
const dragOffset = ref(0);
/** How far the other items make room, in pixels, by key. */
const shifts = ref<Record<string, number>>({});

/**
 * @returns the transform of an item of the row while a tab is dragged
 */
const itemStyle = (key: string): Record<string, string> | undefined => {
  if (key === draggingKey.value) return {transform: 'translateX(' + dragOffset.value + 'px)'};
  const shift = shifts.value[key];
  return shift ? {transform: 'translateX(' + shift + 'px)'} : undefined;
};

/**
 * Measures the row when a drag starts.
 */
const measure = (state: DragState): boolean => {
  const element = strip.value;
  if (!element) return false;
  const bounds = element.getBoundingClientRect();
  const nodes = [...element.querySelectorAll<HTMLElement>('[data-item]')];
  const slots: DragSlot[] = [];
  nodes.forEach((node, index) => {
    const rect = node.getBoundingClientRect();
    const left = rect.left - bounds.left + element.scrollLeft;
    const kind = node.dataset.tab ? 'tab' : 'group';
    const id = Number(kind === 'tab' ? node.dataset.tab : node.dataset.group);
    const tab = kind === 'tab' ? appTabs.value.find(entry => entry.id === id) : undefined;
    const slot: DragSlot = {key: node.dataset.item!, kind, id, group: kind === 'tab' ? tab?.group ?? null : id, pinned: tab?.pinned === true, left, right: left + rect.width, center: left + rect.width / 2};
    if (kind === 'tab' && id === state.id) {
      state.from = index;
      state.center = slot.center;
      state.space = rect.width + parseFloat(getComputedStyle(element).columnGap || '0');
      return;
    }
    slots.push(slot);
  });
  state.others = slots;
  return state.from >= 0;
};

/**
 * Works out where the dragged tab would land and which group it would join, and lets the others make room.
 */
const arrange = (state: DragState) => {
  const center = state.center + dragOffset.value;
  const others = state.others;
  let target = others.filter(slot => slot.center < center).length;
  const pinnedCount = others.filter(slot => slot.kind === 'tab' && slot.pinned).length;
  target = state.pinned ? Math.min(target, pinnedCount) : Math.max(target, pinnedCount);
  let group: number | null = null;
  if (!state.pinned) {
    const left = others[target - 1];
    const right = others[target];
    if (left?.kind === 'group') {
      group = left.id;
    } else if (left?.kind === 'tab' && right?.kind === 'tab' && left.group !== null && left.group === right.group) {
      group = left.group;
    } else if (left?.kind === 'tab' && left.group !== null && center < left.right) {
      group = left.group;
    } else if (right?.kind === 'group' && center > right.left) {
      group = right.id;
      target++;
    }
  }
  state.target = target;
  state.group = group;
  const next: Record<string, number> = {};
  others.forEach((slot, index) => {
    if (index < state.from && index >= target) next[slot.key] = state.space;
    if (index >= state.from && index < target) next[slot.key] = -state.space;
  });
  shifts.value = next;
};

const onTabDown = (event: PointerEvent, tab: AppTab) => {
  if (event.button !== 0) return;
  drag = {id: tab.id, startX: event.clientX, startScroll: strip.value?.scrollLeft ?? 0, dragging: false, pinned: tab.pinned === true, center: 0, space: 0, from: -1, others: [], target: 0, group: null};
  dragged = false;
  (event.currentTarget as HTMLElement).setPointerCapture(event.pointerId);
};

const onTabMove = (event: PointerEvent) => {
  const state = drag;
  const element = strip.value;
  if (!state || !element) return;
  if (!state.dragging) {
    if (Math.abs(event.clientX - state.startX) < DRAG_DISTANCE) return;
    if (!measure(state)) return;
    state.dragging = true;
    draggingKey.value = 'tab-' + state.id;
  }
  const bounds = element.getBoundingClientRect();
  if (event.clientX < bounds.left + DRAG_SCROLL_EDGE) {
    element.scrollLeft -= 12;
  } else if (event.clientX > bounds.right - DRAG_SCROLL_EDGE) {
    element.scrollLeft += 12;
  }
  dragOffset.value = event.clientX - state.startX + element.scrollLeft - state.startScroll;
  arrange(state);
};

/**
 * Lets the dragged tab go where it would land; it glides from the pointer into its place.
 */
const drop = (state: DragState) => {
  const element = strip.value;
  const node = element?.querySelector<HTMLElement>('[data-tab="' + state.id + '"]');
  const before = node?.getBoundingClientRect().left ?? 0;
  const rest = appTabs.value.filter(tab => tab.id !== state.id);
  const next = state.others.slice(state.target).find(slot => slot.kind === 'tab');
  const index = next ? rest.findIndex(tab => tab.id === next.id) : rest.length;
  placeTab(state.id, index < 0 ? rest.length : index, state.group);
  draggingKey.value = null;
  dragOffset.value = 0;
  shifts.value = {};
  void nextTick(() => {
    const moved = strip.value?.querySelector<HTMLElement>('[data-tab="' + state.id + '"]');
    if (!moved) return;
    const delta = before - moved.getBoundingClientRect().left;
    if (Math.abs(delta) < 1) return;
    moved.style.transition = 'none';
    moved.style.transform = 'translateX(' + delta + 'px)';
    void moved.offsetWidth;
    moved.style.transition = '';
    moved.style.transform = '';
  });
};

const onTabUp = () => {
  const state = drag;
  drag = null;
  dragged = state?.dragging ?? false;
  if (state?.dragging) drop(state);
};

const onTabCancel = () => {
  drag = null;
  draggingKey.value = null;
  dragOffset.value = 0;
  shifts.value = {};
};

const onTabClick = (tab: AppTab) => {
  if (dragged) {
    dragged = false;
    return;
  }
  show(activateTab(tab.id));
};

const onTabAux = (event: MouseEvent, tab: AppTab) => {
  if (event.button === 1) show(closeTab(tab.id));
};

/**
 * Scrolls the tabs sideways with the mouse wheel.
 */
const onWheel = (event: WheelEvent) => {
  const element = strip.value;
  if (!element || Math.abs(event.deltaY) <= Math.abs(event.deltaX)) return;
  event.preventDefault();
  element.scrollLeft += event.deltaY;
};

/**
 * Scrolls the shown tab into view.
 */
const revealActive = () => {
  const element = strip.value;
  const tab = element?.querySelector<HTMLElement>('[data-tab="' + activeTabId.value + '"]');
  if (!element || !tab) return;
  const left = tab.offsetLeft - element.offsetLeft;
  if (left < element.scrollLeft) {
    element.scrollLeft = left;
  } else if (left + tab.offsetWidth > element.scrollLeft + element.clientWidth) {
    element.scrollLeft = left + tab.offsetWidth - element.clientWidth;
  }
};

/**
 * Handles the keyboard shortcuts of the tabs: Ctrl+T, Ctrl+W, Ctrl+Tab and Ctrl+Shift+Tab.
 */
const onKey = (event: KeyboardEvent) => {
  if (!event.ctrlKey || event.altKey || event.metaKey) return;
  const key = event.key.toLowerCase();
  if (key === 't' && !event.shiftKey) {
    event.preventDefault();
    newTab();
  } else if (key === 'w' && !event.shiftKey) {
    if (pageOwnsTabShortcuts()) return;
    const tab = activeTab();
    if (!tab || appTabs.value.length <= 1) return;
    event.preventDefault();
    show(closeTab(tab.id));
  } else if (key === 'tab' && appTabs.value.length > 1) {
    if (pageOwnsTabShortcuts()) return;
    event.preventDefault();
    const tabs = appTabs.value;
    const index = tabs.findIndex(tab => tab.id === activeTabId.value);
    const next = tabs[(index + (event.shiftKey ? -1 : 1) + tabs.length) % tabs.length]!;
    show(activateTab(next.id));
  }
};

/** Set while the app goes back to the shown tab of the last start, the page it opened with doesn't belong to a tab. */
let restoring = (activeTab()?.path ?? route.fullPath) !== route.fullPath;

watch(() => route.fullPath, path => {
  if (restoring || route.path === '/' || route.path === '/intro' || route.path === '/setup') return;
  followPage(path, window.history.state?.replaced === true);
}, {immediate: true});

watch(() => [activeTabId.value, appTabs.value.length], () => void nextTick(revealActive), {flush: 'post'});

onMounted(() => {
  window.addEventListener('keydown', onKey);
  const tab = activeTab();
  if (restoring && tab) {
    void router.push(tab.path).finally(() => restoring = false);
  } else {
    restoring = false;
  }
  void nextTick(revealActive);
});

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKey);
});
</script>

<template>
  <div class="titlebar-tabs">
    <div ref="strip" class="titlebar-tabs-strip" :class="{'sorting': draggingKey}" role="tablist" :aria-label="t('titlebar.tabs.title')" @wheel="onWheel">
      <template v-for="item in items" :key="item.key">
        <div v-if="item.kind === 'group'" class="titlebar-group" :data-item="item.key" :data-group="item.group.id" :class="{'collapsed': item.group.collapsed}"
             :style="{'--group-color': TAB_GROUP_COLORS[item.group.color], ...itemStyle(item.key)}" v-context-menu="() => groupMenu(item.group)">
          <input v-if="renaming === item.group.id" v-model="renameValue" class="titlebar-group-input" :placeholder="t('titlebar.tabs.group.namePlaceholder')" maxlength="40"
                 @keydown.enter.prevent="finishRename(true)" @keydown.escape.prevent="finishRename(false)" @keydown.stop @blur="finishRename(true)">
          <button v-else type="button" class="titlebar-group-label" :class="{'empty': !item.group.name}" :aria-expanded="!item.group.collapsed"
                  v-tooltip="groupNameOf(item.group) + ' · ' + t('titlebar.tabs.group.count', {count: item.count})" @click="toggleGroupCollapsed(item.group.id)" @dblclick="startRename(item.group)">
            <span v-if="item.group.name" class="titlebar-group-name">{{ item.group.name }}</span>
            <span v-if="item.group.collapsed" class="titlebar-group-count">{{ item.count }}</span>
          </button>
        </div>
        <div v-else class="titlebar-tab" :data-item="item.key" :data-tab="item.tab.id"
             :class="{'active': item.tab.id === activeTabId, 'closable': appTabs.length > 1 && !item.tab.pinned, 'pinned': item.tab.pinned, 'grouped': item.group, 'dragging': draggingKey === item.key}"
             :style="{...(item.group ? {'--group-color': TAB_GROUP_COLORS[item.group.color]} : {}), ...itemStyle(item.key)}" v-context-menu="() => tabMenu(item.tab)">
          <button type="button" role="tab" class="titlebar-tab-main" :aria-selected="item.tab.id === activeTabId" :aria-label="labelOf(item.tab)" v-tooltip="labelOf(item.tab)"
                  @pointerdown="onTabDown($event, item.tab)" @pointermove="onTabMove" @pointerup="onTabUp" @pointercancel="onTabCancel" @click="onTabClick(item.tab)" @auxclick.prevent="onTabAux($event, item.tab)" @mousedown.middle.prevent>
            <i :class="iconOf(item.tab)" aria-hidden="true"></i>
            <span v-if="!item.tab.pinned" class="titlebar-tab-label">{{ labelOf(item.tab) }}</span>
          </button>
          <button v-if="appTabs.length > 1 && !item.tab.pinned" type="button" class="titlebar-tab-close" v-tooltip="t('titlebar.tabs.close')" :aria-label="t('titlebar.tabs.close')" @click="show(closeTab(item.tab.id))">
            <i class="icon-x" aria-hidden="true"></i>
          </button>
        </div>
      </template>
    </div>
    <button type="button" class="titlebar-tab-new" v-tooltip="t('titlebar.tabs.new')" :aria-label="t('titlebar.tabs.new')" @click="newTab()">
      <i class="icon-plus" aria-hidden="true"></i>
    </button>
  </div>
</template>

<style scoped>
.titlebar-tabs {
  display: flex;
  flex: 0 1 auto;
  align-items: center;
  gap: 0.25rem;
  min-width: 0;
  height: 100%;
}

.titlebar-tabs-strip {
  display: flex;
  flex: 0 1 auto;
  align-items: center;
  gap: 0.25rem;
  min-width: 0;
  height: 100%;
  overflow-x: auto;
  overflow-y: hidden;
}

.titlebar-tabs-strip::-webkit-scrollbar {
  display: none;
}

.titlebar-tab {
  position: relative;
  display: flex;
  flex: 0 1 auto;
  width: 9.5rem;
  min-width: 6rem;
  height: 1.75rem;
  border-radius: var(--zyn-br-sm);
  opacity: 0.65;
  transition: var(--zyn-transition);
}

.titlebar-tabs-strip.sorting .titlebar-tab,
.titlebar-tabs-strip.sorting .titlebar-group {
  transition: var(--zyn-transition), transform 0.2s ease;
}

.titlebar-tab-main {
  touch-action: none;
}

.titlebar-tabs-strip.sorting .titlebar-tab.dragging {
  z-index: 1;
  background: var(--zyn-ov-brighter-200);
  box-shadow: 0 0.25rem 0.75rem var(--zyn-ov-darker-700);
  opacity: 1;
  transition: none;
}

.titlebar-tabs-strip.sorting .titlebar-tab.dragging.grouped {
  box-shadow: inset 0 -2px 0 var(--group-color), 0 0.25rem 0.75rem var(--zyn-ov-darker-700);
}

.titlebar-tabs-strip.sorting .titlebar-tab-main {
  cursor: grabbing;
}

.titlebar-tab.pinned {
  flex-shrink: 0;
  width: 2.25rem;
  min-width: 2.25rem;
}

.titlebar-tab.grouped {
  box-shadow: inset 0 -2px 0 var(--group-color);
}

.titlebar-tab:hover {
  background: var(--zyn-hover);
  opacity: 1;
}

.titlebar-tab.active {
  background: var(--zyn-ov-brighter-200);
  color: var(--zyn-foreground-alt);
  opacity: 1;
}

.titlebar-tab-main {
  display: flex;
  align-items: center;
  gap: 0.4rem;
  box-sizing: border-box;
  width: 100%;
  height: 100%;
  padding: 0 0.6rem;
  border: none;
  border-radius: inherit;
  background: transparent;
  color: inherit;
  font-size: 0.8rem;
  text-align: left;
  cursor: pointer;
}

.titlebar-tab.pinned .titlebar-tab-main {
  justify-content: center;
  padding: 0;
}

.titlebar-tab.closable .titlebar-tab-main {
  padding-right: 1.7rem;
}

.titlebar-tab-label {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.titlebar-group {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  height: 1.75rem;
}

.titlebar-group-label {
  display: flex;
  align-items: center;
  gap: 0.35rem;
  box-sizing: border-box;
  height: 1.4rem;
  min-width: 1.4rem;
  max-width: 8rem;
  padding: 0 0.5rem;
  border: none;
  border-radius: var(--zyn-br-sm);
  background: color-mix(in srgb, var(--group-color) 30%, transparent);
  color: var(--zyn-foreground-alt);
  font-size: 0.75rem;
  font-weight: 600;
  cursor: pointer;
  transition: var(--zyn-transition);
}

.titlebar-group-label.empty {
  justify-content: center;
  padding: 0;
  background: var(--group-color);
}

.titlebar-group-label:hover {
  background: color-mix(in srgb, var(--group-color) 45%, transparent);
}

.titlebar-group-label.empty:hover {
  background: var(--group-color);
  filter: brightness(1.15);
}

.titlebar-group-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.titlebar-group-count {
  padding: 0 0.3rem;
  border-radius: var(--zyn-br-xs);
  background: var(--group-color);
  color: var(--zyn-background);
  font-size: 0.7rem;
}

.titlebar-group-label.empty .titlebar-group-count {
  background: transparent;
}

.titlebar-group-input {
  box-sizing: border-box;
  width: 7rem;
  height: 1.4rem;
  padding: 0 0.4rem;
  border: 1px solid var(--group-color);
  border-radius: var(--zyn-br-sm);
  background: var(--zyn-input-background);
  color: var(--zyn-foreground-alt);
  font-size: 0.75rem;
  outline: none;
}

.titlebar-tab-close,
.titlebar-tab-new {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  border: none;
  border-radius: var(--zyn-br-xs);
  background: transparent;
  color: inherit;
  cursor: pointer;
  transition: var(--zyn-transition);
}

.titlebar-tab-close {
  position: absolute;
  top: 0;
  bottom: 0;
  right: 0.3rem;
  width: 1.1rem;
  height: 1.1rem;
  margin: auto 0;
  padding: 0;
  font-size: 0.7rem;
  line-height: 1;
  opacity: 0;
}

.titlebar-tab-close i,
.titlebar-tab-new i {
  display: block;
  line-height: 1;
}

.titlebar-tab:hover .titlebar-tab-close,
.titlebar-tab.active .titlebar-tab-close {
  opacity: 0.7;
}

.titlebar-tab-close:hover {
  background: var(--zyn-pressed);
  opacity: 1 !important;
}

.titlebar-tab-new {
  width: 1.6rem;
  height: 1.6rem;
  font-size: 0.85rem;
  opacity: 0.6;
}

.titlebar-tab-new:hover {
  background: var(--zyn-hover);
  opacity: 1;
}
</style>

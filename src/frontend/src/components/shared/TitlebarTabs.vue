<script setup lang="ts">
import {nextTick, onBeforeUnmount, onMounted, ref, watch} from "vue";
import {useRoute, useRouter} from "vue-router";
import {useI18n} from "vue-i18n";
import {activateTab, activeTab, activeTabId, appTabs, type AppTab, closeOtherTabs, closeTab, followPage, moveTab, openTab, pageKey, pageOwnsTabShortcuts, pagePath, tabTitle} from "../../assets/zyneon/scripts/tabs.ts";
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

/** The pages with their own name and icon, by the start of their path. */
const PAGES: { path: string, info: PageInfo }[] = [
  {path: '/dashboard', info: {labelKey: 'menu.dashboard', icon: 'icon-gallery-vertical-end'}},
  {path: '/discover', info: {labelKey: 'menu.discover', icon: 'icon-compass'}},
  {path: '/search', info: {labelKey: 'menu.discover', icon: 'icon-compass'}},
  {path: '/library', info: {labelKey: 'menu.library', icon: 'icon-library'}},
  {path: '/skins', info: {labelKey: 'menu.skins', icon: 'icon-shirt'}},
  {path: '/skineditor', info: {label: 'Skin Editor', icon: 'icon-paintbrush'}},
  {path: '/downloads', info: {labelKey: 'menu.downloads', icon: 'icon-download'}},
  {path: '/settings', info: {labelKey: 'menu.settings', icon: 'icon-bolt'}},
  {path: '/tools', info: {labelKey: 'pages.tools.title', icon: 'icon-wrench'}}
];

/** The page a new tab opens with. */
const NEW_TAB_PAGE = '/dashboard';
/** How far the pointer has to move on a tab before the tab is dragged instead of clicked, in pixels. */
const DRAG_DISTANCE = 6;
/** How close to an edge of the tabs the pointer has to be while dragging to scroll them, in pixels. */
const DRAG_SCROLL_EDGE = 24;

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
 * Shows the page of a tab, if it is not shown already.
 */
const show = (tab: AppTab | null) => {
  if (tab && tab.path !== route.fullPath) void router.push(tab.path);
};

const newTab = () => show(openTab(NEW_TAB_PAGE));

const duplicateTab = (tab: AppTab) => show(openTab(tab.path));

const closeOthers = (tab: AppTab) => {
  closeOtherTabs(tab.id);
  show(tab);
};

/**
 * @returns the context menu of a tab
 */
const tabMenu = (tab: AppTab): ContextMenuEntry[] => [
  {id: 'newTab', labelKey: 'titlebar.tabs.new', icon: 'icon-plus', shortcut: 'Ctrl+T', action: newTab},
  {id: 'duplicateTab', labelKey: 'titlebar.tabs.duplicate', icon: 'icon-copy', action: () => duplicateTab(tab)},
  {separator: true},
  {id: 'closeTab', labelKey: 'titlebar.tabs.close', icon: 'icon-x', shortcut: 'Ctrl+W', disabled: appTabs.value.length <= 1, action: () => show(closeTab(tab.id))},
  {id: 'closeOtherTabs', labelKey: 'titlebar.tabs.closeOthers', icon: 'icon-copy-x', disabled: appTabs.value.length <= 1, action: () => closeOthers(tab)}
];

const strip = ref<HTMLElement | null>(null);
/** The tab the pointer pressed on, and whether it is dragged to another place. */
let press: { id: number, x: number, dragging: boolean } | null = null;
/** Set after a tab was dragged, so letting go doesn't count as a click. */
let dragged = false;

const onTabDown = (event: PointerEvent, tab: AppTab) => {
  if (event.button !== 0) return;
  press = {id: tab.id, x: event.clientX, dragging: false};
  dragged = false;
  (event.currentTarget as HTMLElement).setPointerCapture(event.pointerId);
};

const onTabMove = (event: PointerEvent) => {
  const current = press;
  const element = strip.value;
  if (!current || !element) return;
  if (!current.dragging && Math.abs(event.clientX - current.x) < DRAG_DISTANCE) return;
  current.dragging = true;
  const bounds = element.getBoundingClientRect();
  if (event.clientX < bounds.left + DRAG_SCROLL_EDGE) {
    element.scrollLeft -= 12;
  } else if (event.clientX > bounds.right - DRAG_SCROLL_EDGE) {
    element.scrollLeft += 12;
  }
  const others = [...element.querySelectorAll<HTMLElement>('[data-tab]')].filter(tab => tab.dataset.tab !== String(current.id));
  const target = others.filter(tab => {
    const rect = tab.getBoundingClientRect();
    return rect.left + rect.width / 2 < event.clientX;
  }).length;
  const index = appTabs.value.findIndex(tab => tab.id === current.id);
  if (index !== target) moveTab(current.id, target);
};

const onTabUp = () => {
  dragged = press?.dragging ?? false;
  press = null;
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
  if (restoring || route.path === '/' || route.path === '/intro') return;
  followPage(path);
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
    <div ref="strip" class="titlebar-tabs-strip" role="tablist" :aria-label="t('titlebar.tabs.title')" @wheel="onWheel">
      <div v-for="tab in appTabs" :key="tab.id" class="titlebar-tab" :data-tab="tab.id" :class="{'active': tab.id === activeTabId, 'closable': appTabs.length > 1}" v-context-menu="() => tabMenu(tab)">
        <button type="button" role="tab" class="titlebar-tab-main" :aria-selected="tab.id === activeTabId" v-tooltip="labelOf(tab)"
                @pointerdown="onTabDown($event, tab)" @pointermove="onTabMove" @pointerup="onTabUp" @pointercancel="onTabUp" @click="onTabClick(tab)" @auxclick.prevent="onTabAux($event, tab)" @mousedown.middle.prevent>
          <i :class="iconOf(tab)" aria-hidden="true"></i>
          <span class="titlebar-tab-label">{{ labelOf(tab) }}</span>
        </button>
        <button v-if="appTabs.length > 1" type="button" class="titlebar-tab-close" v-tooltip="t('titlebar.tabs.close')" :aria-label="t('titlebar.tabs.close')" @click="show(closeTab(tab.id))">
          <i class="icon-x" aria-hidden="true"></i>
        </button>
      </div>
    </div>
    <button type="button" class="titlebar-tab-new" v-tooltip="t('titlebar.tabs.new')" :aria-label="t('titlebar.tabs.new')" @click="newTab">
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

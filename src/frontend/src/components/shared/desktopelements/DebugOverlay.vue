<script setup lang="ts">
import {computed, nextTick, onBeforeUnmount, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import {useRoute} from "vue-router";
import {clearDebugLog, debugState, formatDebugEntries, formatDebugTime, setDebugOverlay, ZyneonSettings, type DebugEntry} from "../../../assets/zyneon/scripts";
import {activeTabId, appTabs, groupOf} from "../../../assets/zyneon/scripts/tabs";
import {hasBackend, ipcInvoke} from "../../../assets/zyneon/scripts/api";

const {t} = useI18n();

/** Where the overlay remembers its sources that are hidden. */
const HIDDEN_KEY = "nexapp.neo.dev.debugOverlay.hidden";

/** Where the overlay remembers where it was moved to. */
const POSITION_KEY = "nexapp.neo.dev.debugOverlay.position";

/** How far the overlay keeps from the edges of the window by default, in pixels. */
const EDGE = 8;

/** A part of the overlay. */
type DebugView = "events" | "page" | "metrics";

/** What the backend measured, see `Metrics.snapshot()` in the backend. */
interface MetricsSnapshot {
  /** `true` while the development mode writes the measurements. */
  enabled: boolean;
  /** The startup phases, milliseconds after the process start. */
  startup: Record<string, number>;
  /** The memory of the Java process. */
  memory: Record<string, number>;
  /** The commands that took the most time together. */
  commands: { name: string, count: number, avgMs: number, maxMs: number, totalMs: number }[];
  /** The last page switches. */
  pages: { path: string, ms: number, first: boolean }[];
  /** The last sample of the frontend. */
  frontend?: Record<string, number>;
}

/** How often the measurements are loaded again while they are shown, in milliseconds. */
const METRICS_REFRESH = 2000;

/** One line of the page view. */
interface PageRow {
  /** What the value is. */
  label: string;
  /** The value as text. */
  value: string;
}

/** A group of lines of the page view. */
interface PageSection {
  /** The heading of the group. */
  title: string;
  /** The lines of the group. */
  rows: PageRow[];
}

/** A place of the overlay in the window. */
interface OverlayPosition {
  /** Distance of the left edge from the left edge of the window, in pixels. */
  x: number;
  /** Distance of the top edge from the top edge of the window, in pixels. */
  y: number;
}

/** The page of this window. */
const route = useRoute();

/** The overlay itself. */
const overlay = ref<HTMLElement | null>(null);
/** The part that is shown. */
const view = ref<DebugView>("events");
/** Where the overlay is, `null` until it was placed. */
const position = ref<OverlayPosition | null>(readPosition());
/** Where the pointer grabbed the head, relative to the overlay, `null` while it isn't dragged. */
let grab: OverlayPosition | null = null;

/** `true` while only the head is shown. */
const collapsed = ref(false);
/** The sources whose entries are hidden. */
const hidden = ref<string[]>(readHidden());
/** The list of entries. */
const list = ref<HTMLElement | null>(null);
/** `true` while the list sticks to its newest entry, scrolling up stops that. */
const following = ref(true);
/** Frames per second of the last second. */
const fps = ref(0);
/** The used JavaScript heap in MiB, `null` if the browser doesn't tell. */
const heap = ref<number | null>(null);
/** How many elements the page has. */
const nodes = ref(0);
/** `true` for a moment after the entries were copied. */
const copied = ref(false);

/** @returns `true` if the overlay is shown */
const shown = computed<boolean>(() => ZyneonSettings.isDev && debugState.enabled);

/** @returns every source with how many entries it has, in the order they first appeared */
const sources = computed<{ name: string; count: number }[]>(() => {
  const counts = new Map<string, number>();
  for (const entry of debugState.entries) {
    counts.set(entry.source, (counts.get(entry.source) ?? 0) + 1);
  }
  return [...counts].map(([name, count]) => ({name, count}));
});

/** @returns the entries of the sources that are not hidden */
const visible = computed<DebugEntry[]>(() => debugState.entries.filter((entry: DebugEntry) => !hidden.value.includes(entry.source)));

/**
 * @param value a value of the page
 * @returns the value as text, objects as JSON
 */
const text = (value: unknown): string => {
  if (value === undefined || value === null || value === "") {
    return "–";
  }
  return typeof value === "string" ? value : JSON.stringify(value);
};

/**
 * @param values names and their values, for example the query of the route
 * @returns one line per name, or a single dash when there are none
 */
const entries = (values: Record<string, unknown>): PageRow[] => {
  const rows: PageRow[] = Object.entries(values).map(([label, value]) => ({label, value: text(value)}));
  return rows.length > 0 ? rows : [{label: "", value: "–"}];
};

/** @returns everything that is loaded in this window: address, route and tab */
const page = computed<PageSection[]>(() => {
  void route.fullPath;
  const sections: PageSection[] = [
    {
      title: t("debugOverlay.page.address"),
      rows: [
        {label: "href", value: text(location.href)},
        {label: "origin", value: text(location.origin)},
        {label: "pathname", value: text(location.pathname)},
        {label: "search", value: text(location.search)},
        {label: "hash", value: text(location.hash)}
      ]
    },
    {
      title: t("debugOverlay.page.route"),
      rows: [
        {label: "fullPath", value: text(route.fullPath)},
        {label: "path", value: text(route.path)},
        {label: "name", value: text(route.name === undefined ? undefined : String(route.name))},
        {label: "hash", value: text(route.hash)},
        {label: "redirectedFrom", value: text(route.redirectedFrom?.fullPath)},
        {label: "matched", value: text(route.matched.map(record => record.path).join(" > "))},
        {label: "meta", value: text(Object.keys(route.meta).length > 0 ? route.meta : undefined)}
      ]
    },
    {title: t("debugOverlay.page.params"), rows: entries(route.params)},
    {title: t("debugOverlay.page.query"), rows: entries(route.query)}
  ];
  const tab = appTabs.value.find(entry => entry.id === activeTabId.value);
  if (tab) {
    const group = groupOf(tab.group);
    sections.push({
      title: t("debugOverlay.page.tab"),
      rows: [
        {label: "id", value: text(String(tab.id))},
        {label: "path", value: text(tab.path)},
        {label: "pinned", value: text(String(!!tab.pinned))},
        {label: "group", value: text(group ? `${group.id} ${group.name} (${group.color})` : undefined)},
        {label: "tabs", value: text(String(appTabs.value.length))}
      ]
    });
  }
  return sections;
});

/** @returns the page view as plain text, one line per value */
const pageText = (): string => page.value.map((section: PageSection) => [`[${section.title}]`, ...section.rows.map((row: PageRow) => row.label ? `${row.label}: ${row.value}` : row.value)].join("\n")).join("\n\n");

/** @returns the place the overlay was moved to last time */
function readPosition(): OverlayPosition | null {
  try {
    const stored: unknown = JSON.parse(localStorage.getItem(POSITION_KEY) ?? "null");
    if (typeof stored === "object" && stored !== null && typeof (stored as OverlayPosition).x === "number" && typeof (stored as OverlayPosition).y === "number") {
      return {x: (stored as OverlayPosition).x, y: (stored as OverlayPosition).y};
    }
  } catch {
    return null;
  }
  return null;
}

/**
 * Moves the overlay, but keeps it inside the window, at least its head.
 *
 * @param x the wanted left edge
 * @param y the wanted top edge
 */
const place = (x: number, y: number): void => {
  const element: HTMLElement | null = overlay.value;
  const width: number = element?.offsetWidth ?? 0;
  const head: number = element?.querySelector<HTMLElement>(".debug-head")?.offsetHeight ?? 0;
  position.value = {
    x: Math.round(Math.min(Math.max(x, 0), Math.max(0, window.innerWidth - width))),
    y: Math.round(Math.min(Math.max(y, 0), Math.max(0, window.innerHeight - head)))
  };
};

/** Puts the overlay into the bottom right corner, where it starts. */
const placeDefault = (): void => {
  const element: HTMLElement | null = overlay.value;
  place(window.innerWidth - (element?.offsetWidth ?? 0) - EDGE, window.innerHeight - (element?.offsetHeight ?? 0) - EDGE);
};

/** Remembers where the overlay is. */
const storePosition = (): void => {
  try {
    localStorage.setItem(POSITION_KEY, JSON.stringify(position.value));
  } catch {
    return;
  }
};

/**
 * Starts dragging the overlay by its head, not by its buttons.
 *
 * @param event the pointer that was pressed
 */
const startDrag = (event: PointerEvent): void => {
  const element: HTMLElement | null = overlay.value;
  if (event.button !== 0 || !element || (event.target as HTMLElement).closest("button")) {
    return;
  }
  const box: DOMRect = element.getBoundingClientRect();
  grab = {x: event.clientX - box.left, y: event.clientY - box.top};
  (event.currentTarget as HTMLElement).setPointerCapture(event.pointerId);
  event.preventDefault();
};

/**
 * Moves the overlay with the pointer while it is dragged.
 *
 * @param event the pointer that moved
 */
const drag = (event: PointerEvent): void => {
  if (grab) {
    place(event.clientX - grab.x, event.clientY - grab.y);
  }
};

/** Stops dragging and remembers the place. */
const stopDrag = (): void => {
  if (grab) {
    grab = null;
    storePosition();
  }
};

/** Puts the overlay back into its corner and forgets the place it was moved to. */
const resetPosition = (): void => {
  placeDefault();
  try {
    localStorage.removeItem(POSITION_KEY);
  } catch {
    return;
  }
};

/** Keeps the overlay inside the window when the window gets smaller. */
const keepInside = (): void => {
  if (position.value) {
    place(position.value.x, position.value.y);
  }
};

watch(() => [shown.value, overlay.value] as const, ([visible, element]) => {
  if (visible && element) {
    void nextTick(() => position.value ? keepInside() : placeDefault());
  }
}, {immediate: true});

window.addEventListener("resize", keepInside);

/** @returns the sources hidden last time */
function readHidden(): string[] {
  try {
    const stored: unknown = JSON.parse(localStorage.getItem(HIDDEN_KEY) ?? "[]");
    return Array.isArray(stored) ? stored.filter((value: unknown): value is string => typeof value === "string") : [];
  } catch {
    return [];
  }
}

/**
 * Shows or hides the entries of a source.
 *
 * @param source the source
 */
const toggleSource = (source: string): void => {
  hidden.value = hidden.value.includes(source) ? hidden.value.filter((name: string) => name !== source) : [...hidden.value, source];
  try {
    localStorage.setItem(HIDDEN_KEY, JSON.stringify(hidden.value));
  } catch {
    return;
  }
};

/** Notices whether the list is scrolled to its end. */
const onScroll = (): void => {
  const element: HTMLElement | null = list.value;
  if (element) {
    following.value = element.scrollHeight - element.scrollTop - element.clientHeight < 8;
  }
};

/** Scrolls to the newest entry while the list follows it. */
const stick = (): void => {
  void nextTick(() => {
    const element: HTMLElement | null = list.value;
    if (element && following.value) {
      element.scrollTop = element.scrollHeight;
    }
  });
};

watch(() => [visible.value.length, debugState.entries[debugState.entries.length - 1]?.id, collapsed.value, shown.value], stick);

/** Copies the shown entries or the page view as text. */
/** The last measurements, `null` until they are loaded. */
const metrics = ref<MetricsSnapshot | null>(null);
/** Loads the measurements again while they are shown. */
let metricsTimer = 0;

/** Loads the measurements of the backend. */
const loadMetrics = async (): Promise<void> => {
  if (!hasBackend()) return;
  try {
    metrics.value = await ipcInvoke<MetricsSnapshot>("metrics.snapshot");
  } catch {
    metrics.value = null;
  }
};

watch(() => shown.value && !collapsed.value && view.value === "metrics", (visible: boolean) => {
  window.clearInterval(metricsTimer);
  metricsTimer = 0;
  if (!visible) return;
  void loadMetrics();
  metricsTimer = window.setInterval(() => void loadMetrics(), METRICS_REFRESH);
}, {immediate: true});

/** @returns the measurements as sections of label and value, like the page view */
const metricRows = computed<PageSection[]>(() => {
  const snapshot = metrics.value;
  if (!snapshot) return [];
  const startup = Object.entries(snapshot.startup).sort((a, b) => a[1] - b[1]).map(([label, ms]) => ({label, value: `${ms} ms`}));
  const memory = Object.entries(snapshot.memory).map(([label, value]) => ({label, value: String(value)}));
  const frontend = Object.entries(snapshot.frontend ?? {}).filter(([label]) => label !== "at").map(([label, value]) => ({label, value: String(value)}));
  const pages = [...snapshot.pages].reverse().map(page => ({label: `${page.ms} ms${page.first ? " *" : ""}`, value: page.path}));
  const commands = snapshot.commands.map(command => ({label: `${command.totalMs} ms`, value: `${command.name} · ${command.count}× · ⌀ ${command.avgMs} · max ${command.maxMs}`}));
  return [
    {title: t("debugOverlay.metrics.startup"), rows: startup.length ? startup : [{label: "", value: "–"}]},
    {title: t("debugOverlay.metrics.memory"), rows: memory},
    {title: t("debugOverlay.metrics.frontend"), rows: frontend.length ? frontend : [{label: "", value: "–"}]},
    {title: t("debugOverlay.metrics.pages"), rows: pages.length ? pages : [{label: "", value: "–"}]},
    {title: t("debugOverlay.metrics.commands"), rows: commands.length ? commands : [{label: "", value: "–"}]}
  ];
});

const copy = async (): Promise<void> => {
  try {
    const text = view.value === "page" ? pageText() : view.value === "metrics" ? JSON.stringify(metrics.value, null, 2) : formatDebugEntries(visible.value);
    await navigator.clipboard.writeText(text);
    copied.value = true;
    setTimeout(() => copied.value = false, 1200);
  } catch {
    copied.value = false;
  }
};

/** The frame counter, `0` while it doesn't run. */
let frameRequest = 0;
/** The timer that updates the numbers in the head, `0` while it doesn't run. */
let statsTimer = 0;
/** Frames counted since the numbers were updated last. */
let frames = 0;

/** Counts a frame and asks for the next one. */
const countFrame = (): void => {
  frames++;
  frameRequest = requestAnimationFrame(countFrame);
};

/** Updates the numbers in the head. */
const updateStats = (): void => {
  fps.value = frames;
  frames = 0;
  const memory = (performance as Performance & { memory?: { usedJSHeapSize: number } }).memory;
  heap.value = memory ? Math.round(memory.usedJSHeapSize / 1048576) : null;
  nodes.value = document.getElementsByTagName("*").length;
};

/** Starts the numbers in the head. */
const startStats = (): void => {
  if (statsTimer) {
    return;
  }
  frames = 0;
  frameRequest = requestAnimationFrame(countFrame);
  statsTimer = window.setInterval(updateStats, 1000);
  updateStats();
};

/** Stops the numbers in the head, they cost a little while they run. */
const stopStats = (): void => {
  cancelAnimationFrame(frameRequest);
  window.clearInterval(statsTimer);
  frameRequest = 0;
  statsTimer = 0;
};

watch(shown, (value: boolean) => value ? startStats() : stopStats(), {immediate: true});

onBeforeUnmount(() => {
  stopStats();
  window.clearInterval(metricsTimer);
  window.removeEventListener("resize", keepInside);
});
</script>

<template>
  <div v-if="shown" ref="overlay" class="debug-overlay" :class="{collapsed}" :style="position ? {left: position.x + 'px', top: position.y + 'px'} : undefined" data-gamepad-ignore>
    <div class="debug-head" @pointerdown="startDrag" @pointermove="drag" @pointerup="stopDrag" @pointercancel="stopDrag" @dblclick="resetPosition">
      <i class="icon-grip-vertical debug-grip" v-tooltip="t('debugOverlay.move')"></i>
      <span class="debug-tabs"><button type="button" class="debug-tab" :class="{active: view === 'events'}" @click="view = 'events'">{{ t("debugOverlay.tabs.events") }}</button><button type="button" class="debug-tab" :class="{active: view === 'page'}" @click="view = 'page'">{{ t("debugOverlay.tabs.page") }}</button><button type="button" class="debug-tab" :class="{active: view === 'metrics'}" @click="view = 'metrics'">{{ t("debugOverlay.tabs.metrics") }}</button></span>
      <span class="debug-stat" :class="{bad: fps < 30}">{{ fps }} fps</span>
      <span v-if="heap !== null" class="debug-stat">{{ heap }} MiB</span>
      <span class="debug-stat">{{ nodes }} DOM</span>
      <span v-if="view === 'events'" class="debug-stat">{{ visible.length }}/{{ debugState.entries.length }}</span>
      <span class="grow"></span>
      <button v-if="view === 'events'" type="button" class="debug-button" v-tooltip="debugState.paused ? t('debugOverlay.resume') : t('debugOverlay.pause')" @click="debugState.paused = !debugState.paused"><i :class="debugState.paused ? 'icon-play' : 'icon-pause'"></i></button>
      <button type="button" class="debug-button" v-tooltip="copied ? t('debugOverlay.copied') : t('debugOverlay.copy')" @click="copy()"><i :class="copied ? 'icon-check' : 'icon-clipboard'"></i></button>
      <button v-if="view === 'events'" type="button" class="debug-button" v-tooltip="t('debugOverlay.clear')" @click="clearDebugLog()"><i class="icon-trash-2"></i></button>
      <button type="button" class="debug-button" v-tooltip="collapsed ? t('debugOverlay.expand') : t('debugOverlay.collapse')" @click="collapsed = !collapsed"><i :class="collapsed ? 'icon-chevron-up' : 'icon-chevron-down'"></i></button>
      <button type="button" class="debug-button" v-tooltip="t('debugOverlay.close')" @click="setDebugOverlay(false)"><i class="icon-x"></i></button>
    </div>
    <div v-if="!collapsed && view === 'metrics'" class="debug-page">
      <p v-if="!metrics" class="debug-page-title">{{ t("debugOverlay.metrics.loading") }}</p>
      <p v-else-if="!metrics.enabled" class="debug-page-note">{{ t("debugOverlay.metrics.off") }}</p>
      <template v-for="section in metricRows" :key="section.title">
        <div class="debug-page-title">{{ section.title }}</div>
        <div v-for="(row, index) in section.rows" :key="section.title + index" class="debug-page-row"><span class="debug-page-label">{{ row.label }}</span><span class="debug-page-value">{{ row.value }}</span></div>
      </template>
    </div>
    <div v-else-if="!collapsed && view === 'page'" class="debug-page">
      <template v-for="section in page" :key="section.title">
        <div class="debug-page-title">{{ section.title }}</div>
        <div v-for="(row, index) in section.rows" :key="section.title + index" class="debug-page-row"><span class="debug-page-label">{{ row.label }}</span><span class="debug-page-value">{{ row.value }}</span></div>
      </template>
    </div>
    <template v-else-if="!collapsed">
      <div v-if="sources.length > 0" class="debug-sources">
        <button v-for="source in sources" :key="source.name" type="button" class="debug-source" :class="{off: hidden.includes(source.name)}" @click="toggleSource(source.name)">{{ source.name }} {{ source.count }}</button>
      </div>
      <div ref="list" class="debug-list" @scroll="onScroll">
        <div v-for="entry in visible" :key="entry.id" class="debug-entry" :class="entry.level"><span class="debug-time">{{ formatDebugTime(entry.time) }}</span><span class="debug-entry-source">{{ entry.source }}</span><span class="debug-message">{{ entry.message }}</span></div>
        <p v-if="visible.length === 0" class="debug-empty">{{ t("debugOverlay.empty") }}</p>
      </div>
    </template>
  </div>
</template>

<style scoped>
.debug-overlay {
  position: fixed;
  right: 0.5rem;
  bottom: 0.5rem;
  z-index: 100000;
  display: flex;
  flex-direction: column;
  width: 34rem;
  max-width: calc(100vw - 1rem);
  height: 16rem;
  min-height: 6rem;
  max-height: calc(100vh - 3rem);
  overflow: hidden;
  resize: both;
  border: 1px solid rgba(255, 255, 255, 0.12);
  border-radius: 0.5rem;
  background: rgb(14, 14, 17);
  color: #d6d6d6;
  font: 11px/1.4 ui-monospace, SFMono-Regular, Consolas, monospace;
}

.debug-overlay.collapsed {
  height: auto;
  min-height: 0;
  resize: none;
}

.debug-head {
  display: flex;
  align-items: center;
  gap: 0.5rem;
  padding: 0.25rem 0.25rem 0.25rem 0.25rem;
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
  cursor: move;
  user-select: none;
  touch-action: none;
}

.debug-grip {
  opacity: 0.45;
}

.debug-tabs {
  display: inline-flex;
  gap: 1px;
  padding: 1px;
  border-radius: 0.3rem;
  background: rgba(255, 255, 255, 0.06);
}

.debug-tab {
  padding: 0 0.45rem;
  height: 1.3rem;
  border: none;
  border-radius: 0.25rem;
  background: transparent;
  color: inherit;
  font: inherit;
  font-weight: 600;
  opacity: 0.6;
  cursor: pointer;
}

.debug-tab:hover {
  opacity: 1;
}

.debug-tab.active {
  background: rgba(255, 255, 255, 0.12);
  opacity: 1;
}

.debug-page {
  flex: 1;
  overflow-y: auto;
  padding: 0.25rem 0.5rem 0.5rem;
  scrollbar-width: thin;
  user-select: text;
}

.debug-page-note {
  margin-top: 0.4rem;
  opacity: 0.7;
}

.debug-page-title {
  margin-top: 0.4rem;
  color: #6ee7a0;
  font-weight: 600;
}

.debug-page-row {
  display: flex;
  gap: 0.5rem;
}

.debug-page-label {
  flex: 0 0 7rem;
  opacity: 0.5;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.debug-page-value {
  min-width: 0;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.debug-stat {
  opacity: 0.75;
  white-space: nowrap;
}

.debug-stat.bad {
  color: #ff8a65;
  opacity: 1;
}

.debug-button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 1.4rem;
  height: 1.4rem;
  border: none;
  border-radius: 0.25rem;
  background: transparent;
  color: inherit;
  cursor: pointer;
}

.debug-button:hover {
  background: rgba(255, 255, 255, 0.1);
}

.debug-sources {
  display: flex;
  flex-wrap: wrap;
  gap: 0.25rem;
  padding: 0.25rem 0.5rem;
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
}

.debug-source {
  padding: 0 0.4rem;
  border: 1px solid rgba(110, 231, 160, 0.5);
  border-radius: 999px;
  background: rgba(110, 231, 160, 0.12);
  color: #6ee7a0;
  cursor: pointer;
}

.debug-source.off {
  border-color: rgba(255, 255, 255, 0.15);
  background: transparent;
  color: inherit;
  opacity: 0.5;
}

.debug-list {
  flex: 1;
  overflow-y: auto;
  padding: 0.25rem 0.5rem;
  scrollbar-width: thin;
}

.debug-entry {
  display: flex;
  gap: 0.5rem;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.debug-entry.warn {
  color: #ffd166;
}

.debug-entry.error {
  color: #ff6b6b;
}

.debug-time {
  flex: 0 0 3.25rem;
  text-align: right;
  opacity: 0.5;
}

.debug-entry-source {
  flex: 0 0 3.5rem;
  color: #6ee7a0;
  overflow: hidden;
  text-overflow: ellipsis;
}

.debug-entry.warn .debug-entry-source,
.debug-entry.error .debug-entry-source {
  color: inherit;
}

.debug-message {
  min-width: 0;
}

.debug-empty {
  opacity: 0.5;
}
</style>

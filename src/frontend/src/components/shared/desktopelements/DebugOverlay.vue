<script setup lang="ts">
import {computed, nextTick, onBeforeUnmount, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import {clearDebugLog, debugState, formatDebugEntries, formatDebugTime, setDebugOverlay, ZyneonSettings, type DebugEntry} from "../../../assets/zyneon/scripts";

const {t} = useI18n();

/** Where the overlay remembers its sources that are hidden. */
const HIDDEN_KEY = "nexapp.neo.dev.debugOverlay.hidden";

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

/** Copies the shown entries as text. */
const copy = async (): Promise<void> => {
  try {
    await navigator.clipboard.writeText(formatDebugEntries(visible.value));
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

onBeforeUnmount(stopStats);
</script>

<template>
  <div v-if="shown" class="debug-overlay" :class="{collapsed}" data-gamepad-ignore>
    <div class="debug-head">
      <strong>{{ t("debugOverlay.title") }}</strong>
      <span class="debug-stat" :class="{bad: fps < 30}">{{ fps }} fps</span>
      <span v-if="heap !== null" class="debug-stat">{{ heap }} MiB</span>
      <span class="debug-stat">{{ nodes }} DOM</span>
      <span class="debug-stat">{{ visible.length }}/{{ debugState.entries.length }}</span>
      <span class="grow"></span>
      <button type="button" class="debug-button" v-tooltip="debugState.paused ? t('debugOverlay.resume') : t('debugOverlay.pause')" @click="debugState.paused = !debugState.paused"><i class="bi" :class="debugState.paused ? 'bi-play-fill' : 'bi-pause-fill'"></i></button>
      <button type="button" class="debug-button" v-tooltip="copied ? t('debugOverlay.copied') : t('debugOverlay.copy')" @click="copy()"><i class="bi" :class="copied ? 'bi-check2' : 'bi-clipboard'"></i></button>
      <button type="button" class="debug-button" v-tooltip="t('debugOverlay.clear')" @click="clearDebugLog()"><i class="bi bi-trash"></i></button>
      <button type="button" class="debug-button" v-tooltip="collapsed ? t('debugOverlay.expand') : t('debugOverlay.collapse')" @click="collapsed = !collapsed"><i class="bi" :class="collapsed ? 'bi-chevron-up' : 'bi-chevron-down'"></i></button>
      <button type="button" class="debug-button" v-tooltip="t('debugOverlay.close')" @click="setDebugOverlay(false)"><i class="bi bi-x-lg"></i></button>
    </div>
    <template v-if="!collapsed">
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
  direction: rtl;
  border: 1px solid rgba(255, 255, 255, 0.12);
  border-radius: 0.5rem;
  background: rgb(14, 14, 17);
  color: #d6d6d6;
  font: 11px/1.4 ui-monospace, SFMono-Regular, Consolas, monospace;
}

.debug-overlay > * {
  direction: ltr;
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
  padding: 0.25rem 0.25rem 0.25rem 0.5rem;
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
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

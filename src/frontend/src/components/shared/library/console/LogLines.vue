<script setup lang="ts">
import {computed, nextTick, onBeforeUnmount, onMounted, ref, watch} from "vue";
import {logLevel, type LogLevel} from "../../../../assets/zyneon/scripts/gameLogs";

const props = defineProps<{
  /** The lines to show; replace the array to show changes. */
  lines: readonly string[];
  /** Only lines that contain this text (case ignored), empty for all. */
  filter: string;
  /** The lowest level shown: `all`, `warn` (warnings and errors) or `error`. */
  level: "all" | "warn" | "error";
  /** Keeps the view at the end while new lines arrive. */
  follow: boolean;
}>();

const emit = defineEmits<{
  /** The user scrolled away from the end or back to it. */
  "update:follow": [follow: boolean];
}>();

/** The height of one line in pixels, measured once the view is shown. */
const lineHeight = ref(18);

/** How many lines are drawn above and below the visible ones. */
const OVERSCAN = 30;

const scroller = ref<HTMLElement | null>(null);
const measure = ref<HTMLElement | null>(null);
const scrollTop = ref(0);
const viewHeight = ref(400);

/** The lines that pass the filters, with their number in the whole log. */
const shown = computed<{ number: number; text: string; level: LogLevel }[]>(() => {
  const text = props.filter.trim().toLowerCase();
  const result: { number: number; text: string; level: LogLevel }[] = [];
  let carried: LogLevel = "plain";
  props.lines.forEach((line, index) => {
    let level = logLevel(line);
    if (level === "plain" && /^\s/.test(line)) level = carried;
    else carried = level;
    if (props.level === "error" && level !== "error") return;
    if (props.level === "warn" && level !== "error" && level !== "warn") return;
    if (text && !line.toLowerCase().includes(text)) return;
    result.push({number: index + 1, text: line, level});
  });
  return result;
});

/** The first drawn line. */
const start = computed(() => Math.max(0, Math.floor(scrollTop.value / lineHeight.value) - OVERSCAN));

/** The lines that are drawn: the visible ones and a few around them. */
const visible = computed(() => shown.value.slice(start.value, start.value + Math.ceil(viewHeight.value / lineHeight.value) + OVERSCAN * 2));

/** The width of the line numbers, by the number of digits of the last one. */
const numberWidth = computed(() => String(props.lines.length).length + "ch");

let resize: ResizeObserver | undefined;

onMounted(() => {
  if (measure.value) lineHeight.value = Math.max(12, measure.value.getBoundingClientRect().height);
  if (scroller.value) {
    viewHeight.value = scroller.value.clientHeight;
    resize = new ResizeObserver(() => {
      if (scroller.value) viewHeight.value = scroller.value.clientHeight;
    });
    resize.observe(scroller.value);
  }
  void toEnd();
});

onBeforeUnmount(() => resize?.disconnect());

/** Scrolls to the last line if the view follows the log. */
async function toEnd() {
  if (!props.follow) return;
  await nextTick();
  const element = scroller.value;
  if (element) {
    element.scrollTop = element.scrollHeight;
    scrollTop.value = element.scrollTop;
  }
}

watch(() => [shown.value.length, props.follow], () => void toEnd());

/** Remembers the position and stops following when the user scrolls up, follows again at the end. */
function onScroll() {
  const element = scroller.value;
  if (!element) return;
  scrollTop.value = element.scrollTop;
  const atEnd = element.scrollHeight - element.scrollTop - element.clientHeight < lineHeight.value * 2;
  if (atEnd !== props.follow) emit("update:follow", atEnd);
}
</script>

<template>
  <div ref="scroller" class="log-lines" tabindex="0" @scroll.passive="onScroll">
    <span ref="measure" class="log-line log-measure" aria-hidden="true">X</span>
    <div :style="{height: shown.length * lineHeight + 'px', position: 'relative'}">
      <div :style="{transform: 'translateY(' + start * lineHeight + 'px)'}">
        <div v-for="line in visible" :key="line.number" class="log-line" :class="'level-' + line.level" :style="{height: lineHeight + 'px'}"><span class="log-number" :style="{width: numberWidth}">{{ line.number }}</span><span class="log-text">{{ line.text }}</span></div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.log-lines {
  position: relative;
  flex: 1 1 auto;
  min-height: 0;
  overflow: auto;
  font-family: var(--zyn-font-mono, ui-monospace, SFMono-Regular, Menlo, Consolas, monospace);
  font-size: 0.75rem;
  background: var(--zyn-ov-darker-200);
  outline: none;
}

.log-line {
  display: flex;
  gap: 0.75rem;
  padding: 0 0.75rem;
  line-height: 1.5;
  white-space: pre;
}

.log-measure {
  position: absolute;
  visibility: hidden;
  pointer-events: none;
}

.log-number {
  flex-shrink: 0;
  text-align: right;
  opacity: 0.35;
  user-select: none;
}

.log-text {
  user-select: text;
}

.level-error {
  color: var(--zyn-text-danger-alt, #ff6b6b);
}

.level-warn {
  color: var(--zyn-text-warning-alt, #f5b942);
}

.level-debug {
  opacity: 0.6;
}
</style>

<script setup lang="ts">
import {computed, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import Card from "../components/shared/desktopelements/Card.vue";
import DownloadCard from "../components/shared/desktopelements/DownloadCard.vue";
import DownloadSettingsCard from "../components/shared/desktopelements/DownloadSettingsCard.vue";
import {controlDownload, downloadDisplay, unitFactor, useDownloads, type DownloadEntry, type RateSample} from "../assets/zyneon/scripts/downloads";
import {useApplicationStatus} from "../assets/zyneon/scripts";

/** A pointer that pressed on a queued card and may start dragging it. */
interface PendingDrag {
  id: number;
  job: string;
  x: number;
  y: number;
  bounds: DOMRect;
}

const {t, n} = useI18n();
const {state, unavailable} = useDownloads();

/** The status of the app, it tells whether a downloading update installs when it is done. */
const applicationStatus = useApplicationStatus();
/** `true` if the downloading update installs as soon as it is done. */
const updateQueued = computed(() => applicationStatus.value.version.updateQueued === true);

const showSettings = ref(false);
const failed = ref(false);

const active = computed(() => state.value?.jobs[0]);
const waiting = computed(() => state.value?.jobs.slice(1) ?? []);
const completed = computed(() => state.value?.completed ?? []);
const unit = computed(() => state.value?.preferences.unit ?? "MB");
/** The bandwidth limit for the header, 0 while none is set or the settings hide it. */
const shownLimit = computed(() => downloadDisplay.limitWarning ? state.value?.preferences.limitBytesPerSecond ?? 0 : 0);

// Chart

/** Keeps the previous array when nothing changed, so the chart does not redraw every poll. */
const samples = computed<RateSample[]>(previous => {
  const next = state.value?.samples ?? [];
  if (previous && sameSamples(previous, next)) {
    return previous;
  }
  return next;
});

const hasChart = computed(() => samples.value.some(sample => sample.network || sample.disk));

const scale = computed(() => {
  const highest = samples.value.map(sample => Math.max(sample.network, sample.disk));
  return Math.max(1, ...highest);
});

const networkPoints = computed(() => points("network"));
const diskPoints = computed(() => points("disk"));

function sameSamples(previous: RateSample[], next: RateSample[]) {
  if (previous.length !== next.length) {
    return false;
  }
  for (let i = 0; i < next.length; i++) {
    if (next[i]!.network !== previous[i]!.network || next[i]!.disk !== previous[i]!.disk) {
      return false;
    }
  }
  return true;
}

/** The width of one sample in the 100 wide view box; the newest sample starts one step right of the view. */
const chartStep = computed(() => 100 / Math.max(1, samples.value.length - 2));

/** The right end of the chart lines, one step outside the view while the chart scrolls in. */
const chartEnd = computed(() => chartStep.value * Math.max(1, samples.value.length - 1));

/** How many sample lists the chart has shown. */
let chartTicks = 0;

/** Counts new samples, so the scroll animation of the chart starts again with each one. */
const chartRevision = computed(() => {
  void samples.value;
  return ++chartTicks;
});

/**
 * Builds the SVG points of one chart line in a 100 x 40 view box. The newest sample lies one step right of the view;
 * the lines slide left by that step until the next sample arrives, so the chart moves smoothly instead of jumping.
 */
function points(key: keyof RateSample) {
  const result: string[] = [];
  samples.value.forEach((sample, index) => {
    const x = chartStep.value * index;
    const y = 38 - 36 * sample[key] / scale.value;
    result.push(x + "," + y);
  });
  return result.join(" ");
}

function rate(bytes = 0) {
  const value = n(bytes / unitFactor(unit.value), {maximumFractionDigits: 2});
  return value + " " + unit.value + "/s";
}

// Actions

async function control(...args: Parameters<typeof controlDownload>) {
  failed.value = false;
  try {
    await controlDownload(...args);
  } catch {
    failed.value = true;
  }
}

function toggle(job: DownloadEntry) {
  if (job.paused) {
    void control(job.id, "RESUME");
  } else {
    void control(job.id, "PAUSE");
  }
}

// Drag and drop for the queue

const list = ref<HTMLElement>();
const dragging = ref("");
const over = ref("");
const previewStyle = ref<{width: string; transform: string}>();
let pointer: PendingDrag | undefined;

const draggedIndex = computed(() => {
  if (!dragging.value) {
    return -1;
  }
  return waiting.value.findIndex(job => job.id === dragging.value);
});

const draggedJob = computed(() => waiting.value[draggedIndex.value]);

watch(waiting, jobs => {
  if (pointer && !jobs.some(job => job.id === pointer?.job)) {
    clearDrag();
  }
});

function startDrag(event: PointerEvent, job: string) {
  if (pointer || event.button !== 0 || !event.isPrimary) return;
  if ((event.target as Element).closest("button")) return;

  const card = event.currentTarget as HTMLElement;
  pointer = {
    id: event.pointerId,
    job: job,
    x: event.clientX,
    y: event.clientY,
    bounds: card.getBoundingClientRect()
  };
  card.setPointerCapture(event.pointerId);
}

/** Returns the drop target under the pointer: a job id, "header", "end" or an empty string. */
function targetAt(event: PointerEvent) {
  const element = document.elementFromPoint(event.clientX, event.clientY);
  const target = element?.closest<HTMLElement>("[data-download-target]");
  return target?.dataset.downloadTarget ?? "";
}

function moveDrag(event: PointerEvent) {
  if (!pointer || pointer.id !== event.pointerId) return;
  if (event.buttons === 0) {
    clearDrag();
    return;
  }

  const dx = event.clientX - pointer.x;
  const dy = event.clientY - pointer.y;
  // Small movements are still clicks
  if (!dragging.value && Math.hypot(dx, dy) < 5) return;

  dragging.value = pointer.job;
  const {left, top, width} = pointer.bounds;
  previewStyle.value = {
    width: width + "px",
    transform: "translate3d(" + (left + dx) + "px, " + (top + dy) + "px, 0)"
  };

  // Scrolls the page when the pointer is close to its top or bottom edge
  const bounds = list.value?.getBoundingClientRect();
  if (bounds && event.clientY < bounds.top + 32) {
    list.value?.scrollBy(0, -20);
  }
  if (bounds && event.clientY > bounds.bottom - 32) {
    list.value?.scrollBy(0, 20);
  }
  over.value = targetAt(event);
}

function clearDrag() {
  pointer = undefined;
  dragging.value = "";
  over.value = "";
}

function cancelDrag(event: PointerEvent) {
  if (pointer?.id === event.pointerId) {
    clearDrag();
  }
}

function finishDrag(event: PointerEvent) {
  if (pointer?.id !== event.pointerId) return;
  const target = targetAt(event);
  if (!dragging.value || !target) {
    clearDrag();
  } else if (target === "end") {
    drop(undefined);
  } else {
    drop(target);
  }
}

/** Drops the dragged job before the target job, at the front ("header") or at the end (undefined). */
function drop(target?: string) {
  const id = dragging.value;
  clearDrag();
  if (!id || id === target) return;

  if (target === "header") {
    void control(id, "PROMOTE");
    return;
  }

  const cards = waiting.value;
  const source = cards.findIndex(card => card.id === id);
  const destination = cards.findIndex(card => card.id === target);
  if (source < 0) return;
  if (target && destination < 0) return;

  // The backend inserts before a job, so moving down has to point at the job after the target
  let before = target;
  if (target && source < destination) {
    before = cards[destination + 1]?.id;
  }
  void control(id, "MOVE", before);
}
</script>

<template>
  <main ref="list" class="downloads w-full h-full overflow-y-auto p-4" @pointermove="moveDrag" @pointerup="finishDrag" @pointercancel="cancelDrag" @lostpointercapture="cancelDrag">
    <div class="flex flex-col-reverse xl:flex-row xl:gap-4">
      <div class="w-full">
        <p v-if="unavailable || failed" role="alert">{{ t('pages.downloads.error') }}</p>
        <section class="active-slot zyn-br-md relative" :class="{target: over === 'header'}" data-download-target="header">
          <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
            <button v-if="!showSettings" class="zyn-btn compact transparent absolute right-3 top-3 z-10" :aria-label="t('pages.settings.downloads.title')" v-tooltip="t('pages.settings.downloads.title')" @click="showSettings = !showSettings">
              <i class="icon-settings"/>
            </button>
            <div v-if="shownLimit > 0" class="zyn-text-warning-alt p-4 pb-0 flex gap-1">
              <small><i class="icon-gauge"/> {{ t('pages.downloads.metrics.limit') }}</small>
              <small class="font-bold">{{ rate(shownLimit) }}</small>
            </div>

            <div class="metrics">
              <div><small><i class="icon-arrow-down network"/> {{ t('pages.downloads.metrics.network') }}</small><strong>{{ rate(state?.current?.network) }}</strong></div>
              <div><small><i class="icon-chart-line"/> {{ t('pages.downloads.metrics.peak') }}</small><strong>{{ rate(state?.peak) }}</strong></div>
              <div><small><i class="icon-hard-drive disk"/> {{ t('pages.downloads.metrics.disk') }}</small><strong>{{ rate(state?.current?.disk) }}</strong></div>
              <div><small><i class="icon-chart-line"/> {{ t('pages.downloads.metrics.diskPeak') }}</small><strong>{{ rate(state?.diskPeak) }}</strong></div>
            </div>
            <svg v-if="hasChart" class="chart" viewBox="0 0 100 40" preserveAspectRatio="none" role="img" :aria-label="t('pages.downloads.metrics.chart')">
              <g :key="chartRevision" class="chart-lines" :style="{'--chart-step': chartStep}">
                <polygon :points="'0,40 ' + networkPoints + ' ' + chartEnd + ',40'" fill="var(--zyn-accent-trans)"/>
                <polyline :points="networkPoints" class="network"/>
                <polyline :points="diskPoints" class="disk" stroke-dasharray="4 3"/>
              </g>
            </svg>
          </Card>
          <DownloadCard v-if="active" :job="active" active :update-queued="updateQueued" @pause="toggle(active)" @cancel="control(active.id, 'CANCEL')"/>
          <p v-else-if="state" class="empty"><i class="icon-circle-check"/> {{ t('pages.downloads.empty') }}</p>
        </section>
        <section v-if="waiting.length" class="queue">
          <h2 class="font-bold">{{ t('pages.downloads.queue') }} · {{ n(waiting.length) }}</h2>
          <div v-for="(job, index) in waiting" :key="job.id" class="queue-card zyn-br-md" :data-download-target="job.id" :class="{target: over === job.id && dragging !== job.id, dragging: dragging === job.id}" @pointerdown="startDrag($event, job.id)">
            <DownloadCard :job="job" :update-queued="updateQueued" :can-move-up="index > 0" :can-move-down="index + 1 < waiting.length" @pause="toggle(job)" @cancel="control(job.id, 'CANCEL')" @promote="control(job.id, 'PROMOTE')" @up="control(job.id, 'MOVE', waiting[index - 1]?.id)" @down="control(job.id, 'MOVE', waiting[index + 2]?.id)"/>
          </div>
          <div class="end-zone" :class="{target: over === 'end'}" data-download-target="end">
            <span v-if="dragging">{{ t('pages.downloads.actions.end') }}</span>
          </div>
        </section>
        <section v-if="state?.failed?.length" class="queue">
          <h2 class="font-bold">{{ t('pages.downloads.failed') }} · {{ n(state.failed.length) }}</h2>
          <DownloadCard v-for="job in state.failed" :key="job.id" :job="job" failed @retry="control(job.id, 'RETRY')" @cancel="control(job.id, 'CANCEL')"/>
        </section>
        <section v-if="completed.length" class="queue">
          <h2 class="font-bold">{{ t('pages.downloads.completed') }} · {{ n(completed.length) }}</h2>
          <DownloadCard v-for="job in completed" :key="job.id" :job="job" finished @dismiss="control(job.id, 'DISMISS')"/>
        </section>
        <Teleport to="body">
          <div v-if="draggedJob" class="drag-preview" :style="previewStyle" inert aria-hidden="true">
            <DownloadCard :job="draggedJob" :can-move-up="draggedIndex > 0" :can-move-down="draggedIndex + 1 < waiting.length"/>
          </div>
        </Teleport>
      </div>
      <div class="mb-4 w-full xl:max-w-1/3 relative" v-if="showSettings">
        <button v-if="showSettings" class="zyn-btn compact transparent absolute right-3 top-3 z-10" :aria-label="t('pages.settings.downloads.title')" v-tooltip="t('pages.settings.downloads.title')" @click="showSettings = !showSettings">
          <i class="icon-x"/>
        </button>
        <DownloadSettingsCard v-if="showSettings"/>
      </div>
    </div>
  </main>
</template>

<style scoped>
.downloads {
  display: flex;
  flex-direction: column;
  gap: 1rem;
}

.active-slot,
.queue {
  display: grid;
  gap: 0.6rem;
}

.metrics {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  column-gap: 3rem;
  row-gap: 1rem;
  padding: 1rem;
  padding-inline-end: 4rem;
}

.metrics div {
  display: grid;
  gap: 0.3rem;
}

.metrics small {
  opacity: 0.5;
}

.metrics strong {
  font-size: 1.25rem;
  font-variant-numeric: tabular-nums;
}

.network {
  color: var(--zyn-accent-alt);
}

.disk {
  color: var(--zyn-text-success-alt);
}

.chart {
  display: block;
  width: 100%;
  height: 7rem;
}

.chart-lines {
  animation: chart-scroll 1s linear forwards;
}

@keyframes chart-scroll {
  from {
    transform: translateX(0);
  }
  to {
    transform: translateX(calc(var(--chart-step) * -1px));
  }
}

:root.zyn-animations-none .chart-lines,
:root.zyn-animations-reduced .chart-lines {
  animation: none;
  transform: translateX(calc(var(--chart-step) * -1px));
}

.chart polyline {
  fill: none;
  stroke: currentColor;
  stroke-width: 2;
  vector-effect: non-scaling-stroke;
}

.empty {
  padding: 1.25rem 0.25rem;
  opacity: 0.5;
}

.queue-card {
  cursor: grab;
}

.queue-card.dragging {
  cursor: grabbing;
  background: var(--zyn-ov-brighter-100);
  outline: 1px dashed var(--zyn-accent-alt);
  outline-offset: -1px;
}

.queue-card.dragging > .download-card {
  visibility: hidden;
}

.drag-preview {
  position: fixed;
  top: 0;
  left: 0;
  z-index: 60;
  pointer-events: none;
  border-radius: var(--zyn-br-lg);
  background: var(--zyn-background-color);
}

.target {
  outline: 2px dashed var(--zyn-accent-alt);
  outline-offset: 2px;
}

.end-zone {
  min-height: 2rem;
  text-align: center;
  opacity: 0.5;
}
</style>

<script setup lang="ts">
import {computed, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import Card from "../components/shared/desktopelements/Card.vue";
import DownloadCard from "../components/shared/desktopelements/DownloadCard.vue";
import {controlDownload, unitFactor, useDownloads, type DownloadEntry, type RateSample} from "../assets/zyneon/scripts/downloads";
import DownloadSettingsCard from "../components/shared/desktopelements/DownloadSettingsCard.vue";

const {t, n} = useI18n();
const {state, unavailable} = useDownloads();
const active = computed(() => state.value?.jobs[0]);
const waiting = computed(() => state.value?.jobs.slice(1) ?? []);
const unit = computed(() => state.value?.preferences.unit ?? "MB");
const completed = computed(() => state.value?.completed ?? []);
const samples = computed<RateSample[]>(previous => {
  const next = state.value?.samples ?? [];
  if (previous && previous.length === next.length && next.every((s, i) =>
      s.network === previous[i]!.network && s.disk === previous[i]!.disk)) return previous;
  return next;
});
const hasChart = computed(() => samples.value.some(s => s.network || s.disk));
const scale = computed(() => Math.max(1, ...samples.value.map(s => Math.max(s.network, s.disk))));
const networkPoints = computed(() => points("network"));
const diskPoints = computed(() => points("disk"));
const list = ref<HTMLElement>();
let pointer: {id: number; job: string; x: number; y: number; bounds: DOMRect} | undefined;
const dragging = ref("");
const draggedIndex = computed(() => dragging.value ? waiting.value.findIndex(job => job.id === dragging.value) : -1);
const draggedJob = computed(() => waiting.value[draggedIndex.value]);
const previewStyle = ref<{width: string; transform: string}>();
const over = ref("");
const failed = ref(false);

function rate(bytes = 0) {
  return n(bytes / unitFactor(unit.value), {maximumFractionDigits: 2}) + " " + unit.value + "/s";
}
function points(key: keyof RateSample) {
  return samples.value.map((s, i) => (100 * i / Math.max(1, samples.value.length - 1)) + "," + (38 - 36 * s[key] / scale.value)).join(" ");
}
async function control(...args: Parameters<typeof controlDownload>) {
  failed.value = false;
  try { await controlDownload(...args); } catch { failed.value = true; }
}
function toggle(job: DownloadEntry) {
  void control(job.id, job.paused ? "RESUME" : "PAUSE");
}
function startDrag(event: PointerEvent, job: string) {
  if (pointer || event.button !== 0 || !event.isPrimary || (event.target as Element).closest("button")) return;
  const card = event.currentTarget as HTMLElement;
  pointer = {id: event.pointerId, job, x: event.clientX, y: event.clientY, bounds: card.getBoundingClientRect()};
  card.setPointerCapture(event.pointerId);
}
function targetAt(event: PointerEvent) {
  return document.elementFromPoint(event.clientX, event.clientY)?.closest<HTMLElement>("[data-download-target]")?.dataset.downloadTarget ?? "";
}
function moveDrag(event: PointerEvent) {
  if (!pointer || pointer.id !== event.pointerId) return;
  if (event.buttons === 0) return clearDrag();
  const dx = event.clientX - pointer.x;
  const dy = event.clientY - pointer.y;
  if (!dragging.value && Math.hypot(dx, dy) < 5) return;
  dragging.value = pointer.job;
  const {left, top, width} = pointer.bounds;
  previewStyle.value = {width: `${width}px`, transform: `translate3d(${left + dx}px, ${top + dy}px, 0)`};
  const bounds = list.value?.getBoundingClientRect();
  if (bounds && event.clientY < bounds.top + 32) list.value?.scrollBy(0, -20);
  if (bounds && event.clientY > bounds.bottom - 32) list.value?.scrollBy(0, 20);
  over.value = targetAt(event);
}
function clearDrag() {
  pointer = undefined;
  dragging.value = "";
  over.value = "";
}
watch(waiting, jobs => {
  if (pointer && !jobs.some(job => job.id === pointer?.job)) clearDrag();
});
function cancelDrag(event: PointerEvent) {
  if (pointer?.id === event.pointerId) clearDrag();
}
function finishDrag(event: PointerEvent) {
  if (pointer?.id !== event.pointerId) return;
  const target = targetAt(event);
  if (dragging.value && target) drop(target === "end" ? undefined : target);
  else clearDrag();
}
function drop(target?: string) {
  const id = dragging.value;
  clearDrag();
  if (!id || id === target) return;
  if (target === "header") void control(id, "PROMOTE");
  else {
    const cards = waiting.value;
    const source = cards.findIndex(card => card.id === id);
    const destination = cards.findIndex(card => card.id === target);
    if (source < 0 || (target && destination < 0)) return;
    const before = target && source < destination ? cards[destination + 1]?.id : target;
    void control(id, "MOVE", before);
  }
}

const showSettings = ref(false);
</script>

<template>
  <main ref="list" class="downloads w-full h-full overflow-y-auto p-4" @pointermove="moveDrag" @pointerup="finishDrag" @pointercancel="cancelDrag" @lostpointercapture="cancelDrag">
    <p v-if="unavailable || failed" role="alert">{{ t('pages.downloads.error') }}</p>
    <section class="active-slot zyn-br-md relative" :class="{target: over === 'header'}" data-download-target="header">
      <button class="zyn-btn compact absolute right-4 top-4 z-10" :aria-label="t('pages.settings.downloads.title')" :title="t('pages.settings.downloads.title')" @click="showSettings = !showSettings"><i class="bi " :class="showSettings ? 'bi-x-lg' : 'bi-gear'"/></button>
      <DownloadSettingsCard v-if="showSettings"/>
      <Card>
        <div class="metrics">
          <div><small><i class="bi bi-arrow-down network"/> {{ t('pages.downloads.metrics.network') }}</small><strong>{{ rate(state?.current?.network) }}</strong></div>
          <div><small><i class="bi bi-graph-up"/> {{ t('pages.downloads.metrics.peak') }}</small><strong>{{ rate(state?.peak) }}</strong></div>
          <div><small><i class="bi bi-hdd disk"/> {{ t('pages.downloads.metrics.disk') }}</small><strong>{{ rate(state?.current?.disk) }}</strong></div>
          <div><small><i class="bi bi-graph-up"/> {{ t('pages.downloads.metrics.diskPeak') }}</small><strong>{{ rate(state?.diskPeak) }}</strong></div>
        </div>
        <svg v-if="hasChart" class="chart" viewBox="0 0 100 40" preserveAspectRatio="none" role="img" :aria-label="t('pages.downloads.metrics.chart')">
          <polygon :points="'0,40 ' + networkPoints + ' 100,40'" fill="var(--zyn-accent-trans)"/>
          <polyline :points="networkPoints" class="network"/>
          <polyline :points="diskPoints" class="disk" stroke-dasharray="4 3"/>
        </svg>
      </Card>
      <DownloadCard v-if="active" :job="active" active @pause="toggle(active)" @cancel="control(active.id, 'CANCEL')"/>
      <p v-else-if="state" class="empty"><i class="bi bi-check2-circle"/> {{ t('pages.downloads.empty') }}</p>
    </section>
    <section v-if="waiting.length" class="queue">
      <h2 class="font-bold">{{ t('pages.downloads.queue') }} · {{ n(waiting.length) }}</h2>
      <div v-for="(job, index) in waiting" :key="job.id" class="queue-card zyn-br-md" :data-download-target="job.id" :class="{target: over === job.id && dragging !== job.id, dragging: dragging === job.id}" @pointerdown="startDrag($event, job.id)">
        <DownloadCard :job="job" :can-move-up="index > 0" :can-move-down="index + 1 < waiting.length" @pause="toggle(job)" @cancel="control(job.id, 'CANCEL')" @promote="control(job.id, 'PROMOTE')" @up="control(job.id, 'MOVE', waiting[index - 1]?.id)" @down="control(job.id, 'MOVE', waiting[index + 2]?.id)"/>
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
  </main>
</template>

<style scoped>
.downloads { display: flex; flex-direction: column; gap: 1rem; }
.page-heading, .metrics { display: flex; align-items: center; justify-content: space-between; gap: 1rem; }
.active-slot, .queue { display: grid; gap: .6rem; }
.metrics { padding: 1rem; padding-inline-end: 4rem; flex-wrap: wrap; justify-content: flex-start; column-gap: 3rem; }
.metrics div { display: grid; gap: .3rem; }
.metrics small { opacity: .85; }
.metrics strong { font-size: 1.25rem; font-variant-numeric: tabular-nums; }
.network { color: var(--zyn-accent-alt); }
.disk { color: var(--zyn-text-success-alt); }
.chart { width: 100%; height: 7rem; display: block; }
.chart polyline { fill: none; stroke: currentColor; stroke-width: 2; vector-effect: non-scaling-stroke; }
.empty { padding: 1.25rem .25rem; opacity: .75; }
.queue-card { cursor: grab; }
.queue-card.dragging { cursor: grabbing; background: var(--zyn-ov-brighter-100); outline: 1px dashed var(--zyn-accent-alt); outline-offset: -1px; }
.queue-card.dragging > .download-card { visibility: hidden; }
.drag-preview { position: fixed; top: 0; left: 0; z-index: 60; pointer-events: none; border-radius: var(--zyn-br-lg); background: var(--zyn-background-color); }
.target { outline: 2px dashed var(--zyn-accent-alt); outline-offset: 2px; }
.end-zone { min-height: 2rem; text-align: center; opacity: .75; }
</style>

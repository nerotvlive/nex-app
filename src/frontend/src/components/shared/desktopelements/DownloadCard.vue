<script setup lang="ts">
import {computed} from "vue";
import {useI18n} from "vue-i18n";
import {downloadProgress, type DownloadEntry} from "../../../assets/zyneon/scripts/downloads";
import Card from "./Card.vue";

const props = defineProps<{
  /** Download group represented by this card. */
  job: DownloadEntry;
  /** Whether this group owns the active slot. */
  active?: boolean;
  /** Whether this group has finished successfully. */
  finished?: boolean;
  /** Whether the group is waiting for manual retry after an error. */
  failed?: boolean;
  /** Whether the group can move up within the waiting list. */
  canMoveUp?: boolean;
  /** Whether the group can move down within the waiting list. */
  canMoveDown?: boolean;
}>();
const emit = defineEmits<{pause: []; cancel: []; dismiss: []; retry: []; promote: []; up: []; down: []}>();
const {t, n} = useI18n();
const status = computed(() => {
  if (props.failed) return "failed";
  if (props.finished) return "completed";
  if (props.job.paused) return "paused";
  return props.active ? "active" : "waiting";
});
const statusLabel = computed(() => {
  if (props.failed && props.job.httpStatus) return t("pages.downloads.states.httpError", {code: props.job.httpStatus});
  if (status.value === "active" && props.job.retryInSeconds)
    return t("pages.downloads.states.retrying", {seconds: n(props.job.retryInSeconds)});
  return t("pages.downloads.states." + status.value);
});
const progress = computed(() => downloadProgress(props.job));

function formatSize(bytes: number) {
  const units = ["byte", "kilobyte", "megabyte", "gigabyte", "terabyte"] as const;
  let unit = 0;
  while (bytes >= 1000 && unit < units.length - 1) {
    bytes /= 1000;
    unit++;
  }
  return n(bytes, {style: "unit", unit: units[unit], maximumFractionDigits: 2});
}

const sizeLabel = computed(() => {
  const {size, downloaded, kind} = props.job;
  if (props.finished) return formatSize(downloaded);
  if (size < 0) return downloaded > 0
      ? t("pages.downloads.size.unknownTotal", {received: formatSize(downloaded)})
      : t("pages.downloads.size.unknown");
  const planned = kind === "minecraft";
  return t(planned ? "pages.downloads.size.planned" : "pages.downloads.size.known", {
    received: formatSize(downloaded),
    total: formatSize(Math.max(size, downloaded))
  });
});
</script>

<template>
  <Card class="download-card">
    <div class="card-content">
      <i v-if="!active && !finished && !failed" aria-hidden="true" class="bi bi-grip-vertical grip"/>
      <i class="kind-icon zyn-bg-accent-trans zyn-br-md" :class="{'bi bi-box': job.kind === 'minecraft', 'bi bi-cup-hot': job.kind === 'java', 'bi bi-arrow-down-circle': job.kind === 'update'}"/>
      <div class="details">
        <strong>{{ t('pages.downloads.kinds.' + job.kind, {version: job.version}) }}</strong>
        <small :class="{'zyn-text-danger-alt': failed}">{{ statusLabel }} · {{ sizeLabel }}</small>
        <small v-if="active && job.kind === 'update'">{{ t('overlay.updater.hint') }}</small>
        <progress v-if="!finished && progress !== undefined" class="zyn-progress" :value="progress" :aria-label="t('pages.downloads.progress')"/>
        <small v-if="!finished && progress !== undefined">{{ n(Math.round(progress * 100)) }} %</small>
      </div>
      <div v-if="finished" class="actions">
        <button class="zyn-btn compact" :aria-label="t('pages.downloads.actions.dismiss')" :title="t('pages.downloads.actions.dismiss')" @click="emit('dismiss')"><i class="bi bi-x-lg"/></button>
      </div>
      <div v-else class="actions">
        <button v-if="!active && !failed" class="zyn-btn compact" :title="t('pages.downloads.actions.promote')" :aria-label="t('pages.downloads.actions.promote')" @click="emit('promote')"><i class="bi bi-chevron-bar-up"/></button>
        <button v-if="canMoveUp" class="zyn-btn compact" :aria-label="t('pages.downloads.actions.up')" :title="t('pages.downloads.actions.up')" @click="emit('up')"><i class="bi bi-chevron-up"/></button>
        <button v-if="canMoveDown" class="zyn-btn compact" :aria-label="t('pages.downloads.actions.down')" :title="t('pages.downloads.actions.down')" @click="emit('down')"><i class="bi bi-chevron-down"/></button>
        <button v-if="failed" class="zyn-btn compact" @click="emit('retry')">
          <i class="bi bi-arrow-clockwise"/> {{ t('pages.downloads.actions.retry') }}
        </button>
        <button v-else class="zyn-btn compact" :aria-label="t(job.paused ? 'pages.downloads.actions.resume' : 'pages.downloads.actions.pause')" :title="t(job.paused ? 'pages.downloads.actions.resume' : 'pages.downloads.actions.pause')" @click="emit('pause')">
          <i :class="job.paused ? 'bi bi-play-fill' : 'bi bi-pause-fill'"/>
        </button>
        <button class="zyn-btn compact" :aria-label="t('pages.downloads.actions.cancel')" :title="t('pages.downloads.actions.cancel')" @click="emit('cancel')"><i class="bi bi-x-lg"/></button>
      </div>
    </div>
  </Card>
</template>

<style scoped>
.card-content, .actions { display: flex; align-items: center; gap: .5rem; }
.card-content { flex-wrap: wrap; padding: 1rem; gap: .8rem; }
.kind-icon { padding: .65rem; font-size: 1.25rem; }
.details { display: grid; flex: 1 1 9rem; gap: .25rem; min-width: 0; overflow-wrap: anywhere; }
.details small, .grip { opacity: .75; }
.grip { cursor: grab; touch-action: none; }
.actions { margin-inline-start: auto; flex-wrap: wrap; }
</style>

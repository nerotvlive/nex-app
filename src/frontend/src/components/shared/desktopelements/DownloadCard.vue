<script setup lang="ts">
import {computed} from "vue";
import {useI18n} from "vue-i18n";
import type {DownloadEntry} from "../../../assets/zyneon/scripts/downloads";
import Card from "./Card.vue";

const props = defineProps<{
  /** Download group represented by this card. */
  job: DownloadEntry;
  /** Whether this group owns the active slot. */
  active?: boolean;
  /** Whether this group has finished successfully. */
  finished?: boolean;
  /** Whether the group can move up within the waiting list. */
  canMoveUp?: boolean;
  /** Whether the group can move down within the waiting list. */
  canMoveDown?: boolean;
}>();
const emit = defineEmits<{pause: []; cancel: []; dismiss: []; promote: []; up: []; down: []}>();
const {t, n} = useI18n();
const status = computed(() => {
  if (props.finished) return "completed";
  if (props.job.paused) return "paused";
  return props.active ? "active" : "waiting";
});
const completed = computed(() => props.job.kind === "update" ? props.job.received : props.job.done);
const percent = computed(() => Math.min(100, Math.round(100 * completed.value / props.job.total)));
</script>

<template>
  <Card class="download-card">
    <div class="card-content">
      <i v-if="!active && !finished" aria-hidden="true" class="bi bi-grip-vertical grip"/>
      <i class="kind-icon zyn-bg-accent-trans zyn-br-md" :class="job.kind === 'minecraft' ? 'bi bi-box' : 'bi bi-arrow-down-circle'"/>
      <div class="details">
        <strong>{{ t('pages.downloads.kinds.' + job.kind, {version: job.version}) }}</strong>
        <small>{{ t('pages.downloads.states.' + status) }} · {{ n(job.received / 1e6, {maximumFractionDigits: 2}) }} MB</small>
        <small v-if="active && job.kind === 'update'">{{ t('overlay.updater.hint') }}</small>
        <progress v-if="!finished && job.total > 0" :value="completed" :max="job.total" :aria-label="t('pages.downloads.progress')"/>
        <small v-if="!finished && job.total > 0">{{ n(percent) }} %</small>
      </div>
      <div v-if="finished" class="actions">
        <button class="zyn-btn compact" :aria-label="t('pages.downloads.actions.dismiss')" :title="t('pages.downloads.actions.dismiss')" @click="emit('dismiss')"><i class="bi bi-x-lg"/></button>
      </div>
      <div v-else class="actions">
        <button v-if="!active" class="zyn-btn compact" :title="t('pages.downloads.actions.promote')" :aria-label="t('pages.downloads.actions.promote')" @click="emit('promote')"><i class="bi bi-chevron-bar-up"/></button>
        <button v-if="canMoveUp" class="zyn-btn compact" :aria-label="t('pages.downloads.actions.up')" :title="t('pages.downloads.actions.up')" @click="emit('up')"><i class="bi bi-chevron-up"/></button>
        <button v-if="canMoveDown" class="zyn-btn compact" :aria-label="t('pages.downloads.actions.down')" :title="t('pages.downloads.actions.down')" @click="emit('down')"><i class="bi bi-chevron-down"/></button>
        <button class="zyn-btn compact" :aria-label="t(job.paused ? 'pages.downloads.actions.resume' : 'pages.downloads.actions.pause')" :title="t(job.paused ? 'pages.downloads.actions.resume' : 'pages.downloads.actions.pause')" @click="emit('pause')">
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
progress { width: 100%; height: .4rem; accent-color: var(--zyn-accent); }
.actions { margin-inline-start: auto; flex-wrap: wrap; }
</style>

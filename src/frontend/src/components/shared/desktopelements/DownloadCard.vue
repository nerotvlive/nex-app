<script setup lang="ts">
import {computed} from "vue";
import {useI18n} from "vue-i18n";
import {downloadDisplay, downloadProgress, formatDuration, remainingSeconds, useSmoothProgress, type DownloadEntry} from "../../../assets/zyneon/scripts/downloads";
import Card from "./Card.vue";

const props = defineProps<{
  /** The download group shown by this card. */
  job: DownloadEntry;
  /** Shows the card as the group that is downloading right now. */
  active?: boolean;
  /** Shows the card as a finished group. */
  finished?: boolean;
  /** Shows the card as a failed group that waits for a retry. */
  failed?: boolean;
  /** Shows the button to move the group up in the queue. */
  canMoveUp?: boolean;
  /** Shows the button to move the group down in the queue. */
  canMoveDown?: boolean;
  /** For an update: `true` if it installs as soon as its download is done, otherwise it only downloads. */
  updateQueued?: boolean;
}>();

const emit = defineEmits<{
  pause: [];
  cancel: [];
  dismiss: [];
  retry: [];
  promote: [];
  up: [];
  down: [];
}>();

const {t, n} = useI18n();

const icons: Record<DownloadEntry["kind"], string> = {
  minecraft: "icon-box",
  java: "icon-coffee",
  update: "icon-circle-arrow-down",
  modpack: "icon-package",
  content: "icon-puzzle"
};

const status = computed(() => {
  if (props.failed) return "failed";
  if (props.finished) return "completed";
  if (props.job.paused) return "paused";
  if (props.active) return "active";
  return "waiting";
});

const statusLabel = computed(() => {
  if (props.failed && props.job.httpStatus) {
    return t("pages.downloads.states.httpError", {code: props.job.httpStatus});
  }
  if (status.value === "active" && props.job.retryInSeconds) {
    return t("pages.downloads.states.retrying", {seconds: n(props.job.retryInSeconds)});
  }
  return t("pages.downloads.states." + status.value);
});

/** Tells whether the update installs when its download is done or only waits in the background for the user. */
const updateHint = computed(() => t(props.updateQueued ? "overlay.updater.hint" : "overlay.updater.background"));

/** The elapsed and the remaining time as the settings of the download page ask for, empty if none is shown. */
const timeLabel = computed(() => {
  const parts: string[] = [];
  const elapsed = (props.job.elapsedMillis ?? 0) / 1000;
  if (downloadDisplay.showElapsed && (props.active || props.finished) && elapsed >= 1) {
    parts.push(t(props.finished ? "pages.downloads.time.took" : "pages.downloads.time.elapsed", {time: formatDuration(elapsed)}));
  }
  if (downloadDisplay.showRemaining && props.active && !props.finished) {
    const remaining = remainingSeconds(props.job);
    if (remaining !== undefined) parts.push(t("pages.downloads.time.remaining", {time: formatDuration(remaining)}));
  }
  return parts.join(" · ");
});

const progress = useSmoothProgress(() => downloadProgress(props.job));
const showProgress = computed(() => !props.finished && progress.value !== undefined);
const pauseLabel = computed(() => t(props.job.paused ? "pages.downloads.actions.resume" : "pages.downloads.actions.pause"));

/** Formats bytes with decimal units (1 MB = 1000 KB), like the speeds. */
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
  if (props.finished) {
    return formatSize(downloaded);
  }
  if (size < 0) {
    if (downloaded > 0) {
      return t("pages.downloads.size.unknownTotal", {received: formatSize(downloaded)});
    }
    return t("pages.downloads.size.unknown");
  }
  // Minecraft only knows the size of the files planned so far, Java and updates know the full size
  const key = kind === "minecraft" ? "pages.downloads.size.planned" : "pages.downloads.size.known";
  return t(key, {
    received: formatSize(downloaded),
    total: formatSize(Math.max(size, downloaded))
  });
});
</script>

<template>
  <Card class="download-card" border-override="none" background-override="var(--zyn-ov-brighter-100)">
    <div class="flex flex-wrap items-center gap-4 p-4">
      <i v-if="!active && !finished && !failed" aria-hidden="true" class="icon-grip-vertical grip"></i>
      <i class="flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans" :class="icons[job.kind]"></i>

      <div class="details flex flex-col gap-1 grow">
        <span class="font-bold">{{ t('pages.downloads.kinds.' + job.kind, {version: job.version}) }}</span>
        <span class="text-sm" :class="failed ? 'zyn-text-danger-alt' : 'opacity-50'">{{ statusLabel }} · {{ sizeLabel }}</span>
        <span v-if="timeLabel" class="text-sm opacity-50 tabular-nums">{{ timeLabel }}</span>
        <span v-if="job.kind === 'update' && !finished && !failed" class="text-sm opacity-50">{{ updateHint }}</span>
        <div v-if="showProgress" class="flex items-center gap-2">
          <progress class="zyn-progress grow" :value="progress" :aria-label="t('pages.downloads.progress')"></progress>
          <span class="text-sm opacity-50 tabular-nums whitespace-nowrap shrink-0">{{ n(progress!, {style: 'percent'}) }}</span>
        </div>
      </div>

      <div v-if="finished" class="flex flex-wrap items-center gap-1 ml-auto">
        <button class="zyn-btn compact transparent" v-tooltip="t('pages.downloads.actions.dismiss')" :aria-label="t('pages.downloads.actions.dismiss')" @click="emit('dismiss')">
          <i class="icon-x"></i>
        </button>
      </div>
      <div v-else class="flex flex-wrap items-center gap-1 ml-auto">
        <button v-if="!active && !failed" class="zyn-btn compact transparent" v-tooltip="t('pages.downloads.actions.promote')" :aria-label="t('pages.downloads.actions.promote')" @click="emit('promote')">
          <i class="icon-arrow-up-to-line"></i>
        </button>
        <button v-if="canMoveUp" class="zyn-btn compact transparent" v-tooltip="t('pages.downloads.actions.up')" :aria-label="t('pages.downloads.actions.up')" @click="emit('up')">
          <i class="icon-chevron-up"></i>
        </button>
        <button v-if="canMoveDown" class="zyn-btn compact transparent" v-tooltip="t('pages.downloads.actions.down')" :aria-label="t('pages.downloads.actions.down')" @click="emit('down')">
          <i class="icon-chevron-down"></i>
        </button>
        <button v-if="failed" class="zyn-btn compact" @click="emit('retry')">
          <i class="icon-rotate-cw"></i>
          <span>{{ t('pages.downloads.actions.retry') }}</span>
        </button>
        <button v-else class="zyn-btn compact transparent" v-tooltip="pauseLabel" :aria-label="pauseLabel" @click="emit('pause')">
          <i :class="job.paused ? 'icon-play' : 'icon-pause'"></i>
        </button>
        <button class="zyn-btn compact transparent hover-danger" v-tooltip="t('pages.downloads.actions.cancel')" :aria-label="t('pages.downloads.actions.cancel')" @click="emit('cancel')">
          <i class="icon-x"></i>
        </button>
      </div>
    </div>
  </Card>
</template>

<style scoped>
.details {
  flex-basis: 9rem;
  min-width: 0;
  overflow-wrap: anywhere;
}

.grip {
  opacity: 0.5;
  cursor: grab;
  touch-action: none;
}
</style>

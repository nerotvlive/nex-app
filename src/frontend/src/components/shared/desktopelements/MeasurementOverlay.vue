<script setup lang="ts">
import {onBeforeUnmount, watch} from "vue";
import {useI18n} from "vue-i18n";
import {getApiStatus} from "../../../assets/zyneon/scripts";
import {measurementProgress} from "../../../assets/zyneon/scripts/metrics";

const {t} = useI18n();

/** `true` while the app measures itself, see `measure.ts`. */
const measuring = () => !!getApiStatus().measure;

/**
 * Swallows keys while the app measures itself, so nobody changes what is measured. The measurement itself uses no
 * keys.
 *
 * @param event the key event
 */
const blockKey = (event: KeyboardEvent): void => {
  event.preventDefault();
  event.stopImmediatePropagation();
};

watch(measuring, (now: boolean) => {
  window.removeEventListener("keydown", blockKey, true);
  if (now) window.addEventListener("keydown", blockKey, true);
}, {immediate: true});

onBeforeUnmount(() => window.removeEventListener("keydown", blockKey, true));
</script>

<template>
  <div v-if="measuring()" class="measurement-overlay" role="status" aria-live="polite" @pointerdown.prevent @wheel.prevent @contextmenu.prevent>
    <div class="measurement-card zyn-br flex items-start gap-3 p-4">
      <i class="icon-gauge text-xl zyn-text-accent-alt" aria-hidden="true"></i>
      <div class="flex flex-col gap-1">
        <strong>{{ t("measurement.title") }}</strong>
        <span v-if="measurementProgress.phase" class="text-sm">{{ t("measurement.step", {step: measurementProgress.step, steps: measurementProgress.steps, phase: t("measurement.phases." + measurementProgress.phase)}) }}</span>
        <span class="text-sm opacity-70">{{ t("measurement.hint") }}</span>
      </div>
    </div>
  </div>
</template>

<style scoped>
.measurement-overlay {
  position: fixed;
  inset: 2.5rem 0 0 0;
  z-index: 9000;
  cursor: progress;
}

.measurement-card {
  position: absolute;
  right: 1rem;
  bottom: 1rem;
  max-width: 22rem;
  background: var(--zyn-background-color);
  color: var(--zyn-foreground);
  border: 1px solid var(--zyn-ov-brighter-200);
  box-shadow: 0 0.5rem 1.5rem rgba(0, 0, 0, 0.35);
}
</style>

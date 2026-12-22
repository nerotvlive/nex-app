<script setup lang="ts">
import {useI18n} from "vue-i18n";
import DesktopSideMenu from "../DesktopSideMenu.vue";
import {goToStep, SETUP_STEPS, setupState, type SetupStep, stepIndex, useSetupFinish} from "../../../assets/zyneon/scripts/setup";

const {t} = useI18n();
const finish = useSetupFinish();

/** The icons of the steps. */
const ICONS: Record<SetupStep, string> = {
  welcome: "bi-stars",
  theme: "bi-palette",
  appearance: "bi-sliders",
  account: "bi-person-circle",
  import: "bi-box-arrow-in-down",
  start: "bi-house",
  done: "bi-check2-circle"
};
</script>

<template>
  <DesktopSideMenu data-tauri-drag-region class="desktop-side-menu setup-steps flex-col active">
    <template #top>
      <div class="p-2">
        <p class="setup-steps-title text-xs uppercase opacity-50">{{ t('pages.setup.title') }}</p>
      </div>
    </template>
    <template #center>
      <div class="flex flex-col pt-2">
        <button v-for="entry in SETUP_STEPS" :key="entry" type="button" class="zyn-btn compact transparent" :class="{active: setupState.step === entry, done: stepIndex(entry) < stepIndex(setupState.step)}" :disabled="!setupState.visited.has(entry)" :aria-current="setupState.step === entry ? 'step' : undefined" @click="goToStep(entry)">
          <i class="bi" :class="stepIndex(entry) < stepIndex(setupState.step) ? 'bi-check-circle-fill' : ICONS[entry]"></i>
          <span class="grow">{{ t('pages.setup.steps.' + entry) }}</span>
        </button>
      </div>
    </template>
    <template #bottom>
      <div class="w-full pt-2">
        <button v-if="setupState.step !== 'done'" type="button" class="zyn-btn compact transparent" @click="finish()">
          <i class="bi bi-skip-forward"></i>
          <span class="grow">{{ t('pages.setup.skip') }}</span>
        </button>
      </div>
    </template>
  </DesktopSideMenu>
</template>

<style scoped>
.setup-steps-title {
  padding: 0.475rem 0.75rem 0;
  white-space: nowrap;
}

.setup-steps .zyn-btn:disabled {
  opacity: 0.4;
  cursor: default;
}

.setup-steps .zyn-btn.done i {
  color: var(--zyn-accent-alt, var(--zyn-accent));
}
</style>

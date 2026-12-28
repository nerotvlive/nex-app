<script setup lang="ts">
import {computed, onBeforeUnmount, onMounted, ref} from "vue";
import {useI18n} from "vue-i18n";
import SetupWelcome from "../components/shared/setup/SetupWelcome.vue";
import SetupTheme from "../components/shared/setup/SetupTheme.vue";
import SetupAppearance from "../components/shared/setup/SetupAppearance.vue";
import SetupAccount from "../components/shared/setup/SetupAccount.vue";
import SetupImport from "../components/shared/setup/SetupImport.vue";
import SetupStart from "../components/shared/setup/SetupStart.vue";
import SetupDone from "../components/shared/setup/SetupDone.vue";
import {goToStep, resetSetup, SETUP_STEPS, setupState, stepIndex, stepNextTo, useSetupFinish} from "../assets/zyneon/scripts/setup";

const {t} = useI18n();
const finish = useSetupFinish();

/** The components of the steps. */
const VIEWS = {
  welcome: SetupWelcome,
  theme: SetupTheme,
  appearance: SetupAppearance,
  account: SetupAccount,
  import: SetupImport,
  start: SetupStart,
  done: SetupDone
} as const;

/** How far the setup is, from 0 to 1. */
const progress = computed(() => stepIndex(setupState.step) / (SETUP_STEPS.length - 1));

/** Shows the next step. */
const next = () => goToStep(stepNextTo(setupState.step, 1));

/** Shows the step before. */
const back = () => goToStep(stepNextTo(setupState.step, -1));

/**
 * Enter goes on, unless a field or button has the focus and handles it itself.
 *
 * @param event the key event
 */
function onKey(event: KeyboardEvent) {
  if (event.key !== "Enter" || event.defaultPrevented || event.repeat) return;
  const target = event.target as HTMLElement | null;
  if (target && target.closest("input, select, textarea, button, a, [role='button'], [contenteditable='true']")) return;
  if (setupState.step === "done") finish();
  else next();
}

resetSetup();
/** How long the animations wait at most for the page to settle. */
const SETTLE_LIMIT = 1200;

/**
 * `true` until the page has settled: the animations of the welcome wait (paused at their first frame) until the fonts
 * and pictures are ready and two frames were drawn. On a first start the engine does a lot once (styles, fonts,
 * pictures, GPU), and an animation that runs during that work stutters.
 */
const settling = ref(true);

/** Waits until the page has settled or the limit is reached, then lets the animations run. */
async function settle() {
  const pictures = [...document.querySelectorAll<HTMLImageElement>(".setup img")].map(image => image.decode().catch(() => undefined));
  const ready = Promise.all([document.fonts.ready, ...pictures]);
  await Promise.race([ready, new Promise(resolve => setTimeout(resolve, SETTLE_LIMIT))]);
  await new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)));
  settling.value = false;
}

onMounted(() => {
  window.addEventListener("keydown", onKey);
  void settle();
});
onBeforeUnmount(() => window.removeEventListener("keydown", onKey));
</script>

<template>
  <div class="setup h-full w-full relative overflow-hidden flex flex-col" :class="{'setup-welcome': setupState.step === 'welcome', 'setup-settling': settling}">
    <div class="setup-backdrop" aria-hidden="true"><span class="setup-blob one"></span><span class="setup-blob two"></span><span class="setup-blob three"></span></div>
    <div class="setup-scroll relative z-1 grow min-h-0 overflow-y-auto">
      <Transition :name="setupState.direction > 0 ? 'setup-forward' : 'setup-backward'" mode="out-in">
        <component :is="VIEWS[setupState.step]" :key="setupState.step" class="setup-view" @next="next" @finish="finish"/>
      </Transition>
    </div>
    <Transition name="setup-footer">
      <footer v-if="setupState.step !== 'welcome' && setupState.step !== 'done'" class="setup-footer relative z-1 flex items-center gap-3 px-6 py-4">
        <button type="button" class="zyn-btn compact transparent" @click="back"><i class="icon-arrow-left"></i>{{ t('pages.setup.back') }}</button>
        <div class="setup-progress grow zyn-br-md" role="progressbar" :aria-valuenow="Math.round(progress * 100)" aria-valuemin="0" aria-valuemax="100"><span :style="{width: progress * 100 + '%'}"></span></div>
        <button type="button" class="zyn-btn compact accent" @click="next">{{ t('pages.setup.next') }}<i class="icon-arrow-right"></i></button>
      </footer>
    </Transition>
  </div>
</template>

<style scoped>
.setup {
  color: var(--zyn-foreground);
}

.setup-settling,
.setup-settling :deep(*) {
  animation-play-state: paused !important;
}

.setup-backdrop {
  position: absolute;
  inset: 0;
  overflow: hidden;
  pointer-events: none;
}

.setup-blob {
  position: absolute;
  width: 55vmax;
  height: 55vmax;
  border-radius: 50%;
  opacity: 0.22;
  background: radial-gradient(circle, color-mix(in srgb, var(--zyn-accent) 80%, transparent) 0%, color-mix(in srgb, var(--zyn-accent) 50%, transparent) 25%, color-mix(in srgb, var(--zyn-accent) 20%, transparent) 50%, color-mix(in srgb, var(--zyn-accent) 5%, transparent) 66%, transparent 80%);
  animation: setup-drift 22s ease-in-out infinite alternate;
}

.setup-blob.one {
  top: -25vmax;
  left: -15vmax;
}

.setup-blob.two {
  bottom: -30vmax;
  right: -20vmax;
  opacity: 0.18;
  animation-duration: 28s;
  animation-direction: alternate-reverse;
}

.setup-blob.three {
  top: 30%;
  left: 40%;
  width: 30vmax;
  height: 30vmax;
  opacity: 0.08;
  animation-duration: 34s;
}

.setup-welcome .setup-blob {
  opacity: 0.32;
}

@keyframes setup-drift {
  from {
    transform: translate(0, 0) scale(1);
  }
  to {
    transform: translate(8vmax, 6vmax) scale(1.15);
  }
}

.setup-scroll {
  display: flex;
  flex-direction: column;
}

.setup-view {
  margin: auto;
  width: 100%;
  max-width: 52rem;
  padding: 2rem;
}

.setup-footer {
  border-top: 1px solid var(--zyn-ov-brighter-200);
}

.setup-progress {
  height: 0.375rem;
  background: var(--zyn-ov-brighter-100);
  overflow: hidden;
}

.setup-progress span {
  display: block;
  height: 100%;
  background: var(--zyn-accent);
  border-radius: inherit;
  transition: width 0.5s cubic-bezier(0.22, 1, 0.36, 1);
}

.setup-forward-enter-active,
.setup-forward-leave-active,
.setup-backward-enter-active,
.setup-backward-leave-active {
  transition: opacity 0.28s ease, transform 0.35s cubic-bezier(0.22, 1, 0.36, 1), filter 0.28s ease;
}

.setup-forward-enter-from,
.setup-backward-leave-to {
  opacity: 0;
  transform: translateX(3rem);
  filter: blur(4px);
}

.setup-forward-leave-to,
.setup-backward-enter-from {
  opacity: 0;
  transform: translateX(-3rem);
  filter: blur(4px);
}

.setup-footer-enter-active,
.setup-footer-leave-active {
  transition: transform 0.35s cubic-bezier(0.22, 1, 0.36, 1), opacity 0.3s ease;
}

.setup-footer-enter-from,
.setup-footer-leave-to {
  transform: translateY(100%);
  opacity: 0;
}

@media (max-width: 720px) {
  .setup-view {
    padding: 1.25rem;
  }
}
</style>

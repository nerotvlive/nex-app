<script setup lang="ts">
import {computed} from "vue";
import {useI18n} from "vue-i18n";
import {setupNextPage} from "../../../assets/zyneon/scripts/setup";

const emit = defineEmits<{
  /** Ends the setup, with the page to open or without for the planned page. */
  (event: "finish", page?: string): void
}>();

const {t} = useI18n();

/** Things worth knowing, each opens the page it is about. */
const TIPS = [
  {key: "tabs", icon: "bi-window-stack", page: null},
  {key: "menus", icon: "bi-mouse2", page: null},
  {key: "discover", icon: "bi-compass", page: "/discover"},
  {key: "skins", icon: "bi-person-bounding-box", page: "/skins"},
  {key: "controller", icon: "bi-controller", page: null},
  {key: "settings", icon: "bi-gear", page: "/settings"}
];

/** The label of the main button, it names the page chosen on the way. */
const label = computed(() => {
  const page = setupNextPage.value;
  if (page?.startsWith("/library?view=import")) return t("pages.setup.done.toImport");
  if (page === "/discover") return t("pages.setup.done.toDiscover");
  if (page?.startsWith("/library")) return t("pages.setup.done.toLibrary");
  return t("pages.setup.done.start");
});
</script>

<template>
  <div class="done flex flex-col items-center text-center gap-6">
    <svg class="done-check" viewBox="0 0 52 52" aria-hidden="true"><circle class="done-circle" cx="26" cy="26" r="24" fill="none"/><path class="done-path" fill="none" d="M15 27l7 7 15-15"/></svg>
    <div class="flex flex-col gap-2 done-rise" style="--delay: 0.6s">
      <h2 class="text-3xl font-bold">{{ t('pages.setup.done.title') }}</h2>
      <p class="opacity-70 max-w-xl">{{ t('pages.setup.done.description') }}</p>
    </div>
    <div class="tips grid gap-2 w-full text-left">
      <component :is="tip.page ? 'button' : 'div'" v-for="(tip, index) in TIPS" :key="tip.key" :type="tip.page ? 'button' : undefined" class="tip zyn-ov-darker-200 zyn-br-md p-3 flex items-start gap-3 text-left" :class="{link: tip.page}" :style="{'--index': index}" @click="tip.page && emit('finish', tip.page)">
        <i class="bi text-xl" :class="tip.icon"></i>
        <span class="flex flex-col gap-1"><span class="font-bold text-sm">{{ t('pages.setup.done.tips.' + tip.key + '.title') }}</span><span class="text-xs opacity-60">{{ t('pages.setup.done.tips.' + tip.key + '.text') }}</span></span>
      </component>
    </div>
    <button type="button" class="zyn-btn accent done-start done-rise" style="--delay: 1.1s" @click="emit('finish')">{{ label }}<i class="bi bi-arrow-right"></i></button>
  </div>
</template>

<style scoped>
.done {
  padding-top: 1rem;
  padding-bottom: 2rem;
}

.done-check {
  width: 5.5rem;
  height: 5.5rem;
  stroke: var(--zyn-accent);
  stroke-width: 3;
  stroke-linecap: round;
  stroke-linejoin: round;
  filter: drop-shadow(0 0 1.25rem color-mix(in srgb, var(--zyn-accent) 45%, transparent));
}

.done-circle {
  stroke-dasharray: 151;
  stroke-dashoffset: 151;
  animation: done-draw 0.7s cubic-bezier(0.65, 0, 0.45, 1) 0.1s forwards;
}

.done-path {
  stroke-dasharray: 36;
  stroke-dashoffset: 36;
  animation: done-draw 0.4s cubic-bezier(0.65, 0, 0.45, 1) 0.75s forwards;
}

.done-rise {
  animation: done-rise 0.7s cubic-bezier(0.22, 1, 0.36, 1) both;
  animation-delay: var(--delay, 0s);
}

.tips {
  grid-template-columns: repeat(auto-fill, minmax(14rem, 1fr));
}

.tip {
  border: 1px solid transparent;
  animation: done-rise 0.5s cubic-bezier(0.22, 1, 0.36, 1) both;
  animation-delay: calc(0.06s * var(--index) + 0.8s);
  transition: transform 0.2s ease, border-color 0.2s ease, background 0.2s ease;
}

.tip.link:hover {
  transform: translateY(-2px);
  border-color: var(--zyn-accent-trans);
  background: var(--zyn-ov-brighter-100);
}

.tip i {
  color: var(--zyn-accent-alt, var(--zyn-accent));
}

.done-start {
  padding: 0.75rem 1.75rem;
  font-size: 1.05rem;
  gap: 0.6rem;
  box-shadow: 0 0.5rem 2rem color-mix(in srgb, var(--zyn-accent) 35%, transparent);
}

@keyframes done-draw {
  to {
    stroke-dashoffset: 0;
  }
}

@keyframes done-rise {
  from {
    opacity: 0;
    transform: translateY(1rem);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}
</style>

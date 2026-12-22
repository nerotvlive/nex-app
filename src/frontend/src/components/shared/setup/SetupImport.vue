<script setup lang="ts">
import {computed, onMounted, ref} from "vue";
import {useI18n} from "vue-i18n";
import {type ForeignLauncher, launcherStyle, listLaunchers} from "../../../assets/zyneon/scripts/packs";
import {setupNextPage} from "../../../assets/zyneon/scripts/setup";
import SetupHeading from "./SetupHeading.vue";

const emit = defineEmits<{
  /** The user goes on with the next step. */
  (event: "next"): void
}>();

const {t} = useI18n();

/** The page of the library that imports instances. */
const IMPORT_PAGE = "/library?view=import";

/** The launchers with instances, `null` while they are looked up. */
const launchers = ref<ForeignLauncher[] | null>(null);

/** All instances that can be imported. */
const count = computed(() => (launchers.value ?? []).reduce((sum, launcher) => sum + launcher.instances.length, 0));

/** `true` if the import page opens after the setup. */
const planned = computed(() => setupNextPage.value === IMPORT_PAGE);

onMounted(async () => {
  try {
    launchers.value = (await listLaunchers()).filter(launcher => launcher.instances.length > 0);
  } catch {
    launchers.value = [];
  }
});

/**
 * Opens a page after the setup, or forgets it when it is chosen again.
 *
 * @param page the page
 * @param go   `true` to go on with the next step at once
 */
function plan(page: string, go = true) {
  setupNextPage.value = setupNextPage.value === page && !go ? null : page;
  if (go) emit("next");
}
</script>

<template>
  <div class="flex flex-col gap-6">
    <SetupHeading icon="bi-box-arrow-in-down" :title="t('pages.setup.import.title')" :description="t('pages.setup.import.description')"/>
    <div v-if="launchers === null" class="flex items-center gap-3 opacity-60 p-4"><i class="bi bi-arrow-repeat animate-spin text-xl"></i>{{ t('pages.setup.import.searching') }}</div>
    <template v-else-if="launchers.length > 0">
      <div class="found zyn-br-md p-4 flex items-center justify-between gap-4 flex-wrap">
        <span class="flex flex-col"><span class="text-lg font-bold">{{ t('pages.setup.import.found', {count}, count) }}</span><span class="opacity-70 text-sm">{{ t('pages.setup.import.foundHint') }}</span></span>
        <button type="button" class="zyn-btn compact" :class="planned ? 'accent' : 'darker'" :aria-pressed="planned" @click="plan(IMPORT_PAGE, false)"><i class="bi" :class="planned ? 'bi-check-lg' : 'bi-box-arrow-in-down'"></i>{{ t(planned ? 'pages.setup.import.planned' : 'pages.setup.import.plan') }}</button>
      </div>
      <div class="launchers grid gap-2">
        <div v-for="(launcher, index) in launchers" :key="launcher.folder" class="launcher zyn-ov-darker-200 zyn-br-md p-2 flex items-center gap-3" :style="{'--index': index}">
          <i class="bi flex justify-center items-center zyn-br-md text-lg w-10 h-10 shrink-0" :class="launcherStyle(launcher.id).icon" :style="{background: launcherStyle(launcher.id).color, color: launcherStyle(launcher.id).text}"></i>
          <span class="flex flex-col min-w-0"><span class="truncate">{{ launcher.name }}</span><span class="text-xs opacity-50">{{ t('pages.setup.import.instances', {count: launcher.instances.length}, launcher.instances.length) }}</span></span>
        </div>
      </div>
    </template>
    <div v-else class="flex flex-col gap-3">
      <p class="opacity-70">{{ t('pages.setup.import.none') }}</p>
      <div class="ideas grid gap-2">
        <button type="button" class="idea zyn-ov-darker-200 zyn-br-md p-3 flex items-center gap-3 text-left" :class="{chosen: setupNextPage === '/discover'}" @click="plan('/discover')"><i class="bi bi-compass text-xl"></i><span class="flex flex-col"><span>{{ t('pages.setup.import.discover') }}</span><span class="text-xs opacity-50">{{ t('pages.setup.import.discoverHint') }}</span></span></button>
        <button type="button" class="idea zyn-ov-darker-200 zyn-br-md p-3 flex items-center gap-3 text-left" :class="{chosen: setupNextPage === '/library?view=overview'}" @click="plan('/library?view=overview')"><i class="bi bi-plus-square text-xl"></i><span class="flex flex-col"><span>{{ t('pages.setup.import.create') }}</span><span class="text-xs opacity-50">{{ t('pages.setup.import.createHint') }}</span></span></button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.found {
  background: linear-gradient(120deg, var(--zyn-accent-trans), var(--zyn-ov-darker-200));
  border: 1px solid var(--zyn-accent-trans);
  animation: import-in 0.5s cubic-bezier(0.22, 1, 0.36, 1) both;
}

.launchers,
.ideas {
  grid-template-columns: repeat(auto-fill, minmax(14rem, 1fr));
}

.launcher {
  animation: import-in 0.5s cubic-bezier(0.22, 1, 0.36, 1) both;
  animation-delay: calc(0.06s * var(--index) + 0.15s);
}

.idea {
  border: 1px solid transparent;
  transition: transform 0.2s ease, border-color 0.2s ease, background 0.2s ease;
}

.idea:hover {
  transform: translateY(-2px);
  background: var(--zyn-ov-brighter-100);
}

.idea.chosen {
  border-color: var(--zyn-accent);
}

.idea i {
  color: var(--zyn-accent-alt, var(--zyn-accent));
}

@keyframes import-in {
  from {
    opacity: 0;
    transform: translateY(0.75rem);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}
</style>

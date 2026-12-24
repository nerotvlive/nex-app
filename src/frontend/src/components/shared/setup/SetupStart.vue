<script setup lang="ts">
import {onMounted, ref} from "vue";
import {useI18n} from "vue-i18n";
import {ZyneonSettings} from "../../../assets/zyneon/scripts";
import {DEFAULT_NEW_TAB_PAGE, NEW_TAB_PAGE_KEY, START_LAST_PAGE, START_NEW_TAB, START_PAGE_KEY} from "../../../assets/zyneon/scripts/tabs";
import {discordStatus, setDiscordEnabled} from "../../../assets/zyneon/scripts/discord";
import SetupHeading from "./SetupHeading.vue";

const {t} = useI18n();

/** The pages that can be a start page or the page of new tabs. */
const PAGES = [
  {path: "/dashboard", icon: "icon-gallery-vertical-end", labelKey: "menu.dashboard"},
  {path: "/discover", icon: "icon-compass", labelKey: "menu.discover"},
  {path: "/library", icon: "icon-library", labelKey: "menu.library"},
  {path: "/skins", icon: "icon-shirt", labelKey: "menu.skins"}
];

/** The page of new tabs. */
const newTabPage = ref(localStorage.getItem(NEW_TAB_PAGE_KEY) ?? DEFAULT_NEW_TAB_PAGE);

/** The page the app starts with. */
const startPage = ref(localStorage.getItem(START_PAGE_KEY) ?? START_NEW_TAB);

/** `true` if Discord can show the app. */
const discordAvailable = ref(false);

/** `true` if Discord shows the app. */
const discordEnabled = ref(false);

onMounted(async () => {
  try {
    const status = await discordStatus();
    discordAvailable.value = status.available;
    discordEnabled.value = status.enabled;
  } catch {
    discordAvailable.value = false;
  }
});

/**
 * @param page the page of new tabs
 */
function setNewTabPage(page: string) {
  newTabPage.value = page;
  localStorage.setItem(NEW_TAB_PAGE_KEY, page);
}

/**
 * @param page the start page choice, see {@link START_PAGE_KEY}
 */
function setStartPage(page: string) {
  startPage.value = page;
  localStorage.setItem(START_PAGE_KEY, page);
}

/**
 * @param enabled `true` to show the app in Discord
 */
function setDiscord(enabled: boolean) {
  discordEnabled.value = enabled;
  void setDiscordEnabled(enabled).catch(() => undefined);
}
</script>

<template>
  <div class="flex flex-col gap-6">
    <SetupHeading icon="icon-house" :title="t('pages.setup.start.title')" :description="t('pages.setup.start.description')"/>
    <div class="flex flex-col gap-2">
      <span class="text-sm font-bold">{{ t('pages.settings.general.basics.landingPage.title') }}</span>
      <div class="pages grid gap-2" role="radiogroup" :aria-label="t('pages.settings.general.basics.landingPage.title')">
        <button v-for="(page, index) in PAGES" :key="page.path" type="button" role="radio" class="page zyn-br-md p-3 flex flex-col items-start gap-2" :class="{chosen: newTabPage === page.path}" :style="{'--index': index}" :aria-checked="newTabPage === page.path" @click="setNewTabPage(page.path)"><i class="text-xl" :class="page.icon"></i><span>{{ t(page.labelKey) }}</span></button>
      </div>
    </div>
    <div class="flex flex-col gap-2">
      <div class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-4">
        <span class="flex flex-col py-1"><span>{{ t('pages.settings.general.basics.startPage.title') }}</span><span class="text-xs opacity-50">{{ t('pages.setup.start.startPageHint') }}</span></span>
        <select class="zyn-select" :value="startPage" :aria-label="t('pages.settings.general.basics.startPage.title')" @change="setStartPage(($event.target as HTMLSelectElement).value)">
          <option :value="START_NEW_TAB">{{ t('pages.settings.general.basics.startPage.newTab') }}</option>
          <option :value="START_LAST_PAGE">{{ t('pages.settings.general.basics.startPage.last') }}</option>
          <option v-for="page in PAGES" :key="page.path" :value="page.path">{{ t(page.labelKey) }}</option>
        </select>
      </div>
      <div class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-4">
        <span class="flex flex-col py-1"><span>{{ t('contextMenu.settings.menuExpanded') }}</span><span class="text-xs opacity-50">{{ t('pages.setup.start.menuHint') }}</span></span>
        <input type="checkbox" class="zyn-switch" :checked="ZyneonSettings.isMenuExpanded" :aria-label="t('contextMenu.settings.menuExpanded')" @change="ZyneonSettings.setMenuExpanded(($event.target as HTMLInputElement).checked)">
      </div>
      <div v-if="discordAvailable" class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-4">
        <span class="flex flex-col py-1"><span>{{ t('pages.settings.general.privacy.discordRPC.title') }}</span><span class="text-xs opacity-50">{{ t('pages.settings.general.privacy.discordRPC.description') }}</span></span>
        <input type="checkbox" class="zyn-switch" :checked="discordEnabled" :aria-label="t('pages.settings.general.privacy.discordRPC.title')" @change="setDiscord(($event.target as HTMLInputElement).checked)">
      </div>
    </div>
  </div>
</template>

<style scoped>
.pages {
  grid-template-columns: repeat(auto-fit, minmax(9rem, 1fr));
}

.page {
  background: var(--zyn-ov-darker-200);
  border: 1px solid transparent;
  transition: transform 0.2s ease, border-color 0.2s ease, background 0.2s ease;
  animation: page-in 0.5s cubic-bezier(0.22, 1, 0.36, 1) both;
  animation-delay: calc(0.06s * var(--index) + 0.15s);
}

.page:hover {
  transform: translateY(-2px);
  background: var(--zyn-ov-brighter-100);
}

.page.chosen {
  border-color: var(--zyn-accent);
  background: var(--zyn-ov-brighter-100);
}

.page i {
  color: var(--zyn-accent-alt, var(--zyn-accent));
}

@keyframes page-in {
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

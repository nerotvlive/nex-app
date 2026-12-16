<script setup lang="ts">
import {onMounted, ref} from "vue";
import {setTabsEnabled, tabsEnabled, WindowControls, ZyneonSettings} from "../../../assets/zyneon/scripts";
import {useI18n} from "vue-i18n";
import Card from "../desktopelements/Card.vue";
const { t } = useI18n();

const secondarySelect = ref<HTMLSelectElement | null>(null);

/** The choices of an experiment that can be switched on or off. */
const SWITCH_STATES = [false, true];

const launchSecondary = () => {
  const path = secondarySelect.value?.value || "/";
  WindowControls.openSecondaryFrame(path);
}

onMounted(()=>{
  ZyneonSettings.setMenuExpanded(localStorage.getItem("nexapp.neo.settings.view.menu") === "true");
  if (secondarySelect.value) {
    secondarySelect.value.value = "/settings";
  }
})
</script>

<template>
  <div class="p-4 flex flex-col gap-4 w-full">
    <h2 class="text-lg font-bold px-1">{{ t('pages.tools.tools') }}</h2>
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-window-plus flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold">{{ t('pages.tools.secondary.title') }}</span>
        </div>
        <p class="p-2">{{ t('pages.tools.secondary.description') }}</p>
        <div class="p-2 flex flex-col sm:flex-row gap-2">
          <select ref="secondarySelect" class="zyn-select">
            <option value="/404">Error 404</option>
            <option value="/">Error 500</option>
            <option value="/501">Error 501</option>
            <option value="/library">{{ t('menu.library') }}</option>
            <option value="/settings">{{ t('menu.settings') }}</option>
            <option value="/skins">{{ t('menu.skins') }}</option>
            <option value="/skineditor">Skin Editor</option>
          </select>
          <a @click="launchSecondary" class="zyn-btn compact">
            <i class="bi bi-play"/>
            {{ t('pages.tools.secondary.launch') }}
          </a>
        </div>
      </div>
    </Card>
    <h2 class="text-lg font-bold px-1 pt-2">{{ t('pages.tools.experiments') }}</h2>
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="icon-app-window flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.tools.tabs.title') }}</span>
          <div class="zyn-segmented" :class="{'opacity-50 pointer-events-none': !ZyneonSettings.showTitlebar}">
            <button v-for="state in SWITCH_STATES" :key="String(state)" type="button" :disabled="!ZyneonSettings.showTitlebar" :class="{'active': tabsEnabled === state}" @click="setTabsEnabled(state)">
              {{ t(state ? 'pages.tools.switch.on' : 'pages.tools.switch.off') }}
            </button>
          </div>
        </div>
        <p class="p-2">{{ t('pages.tools.tabs.description') }}</p>
        <p v-if="!ZyneonSettings.showTitlebar" class="px-2 opacity-50">{{ t('pages.tools.tabs.unavailable') }}</p>
      </div>
    </Card>
  </div>
</template>
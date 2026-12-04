<script setup lang="ts">
import {onMounted, ref} from "vue";
import {WindowControls, ZyneonSettings} from "../../../assets/zyneon/scripts";
import {useI18n} from "vue-i18n";
import Card from "../desktopelements/Card.vue";
import BackendBrowserConnectCard from "../desktopelements/BackendBrowserConnectCard.vue";
const { t } = useI18n();

const secondarySelect = ref<HTMLSelectElement | null>(null);

const launchSecondary = () => {
  const path = secondarySelect.value?.value || "/";
  WindowControls.openSecondaryFrame(path);
}

const clearCache = (withIntro:boolean) => {
  localStorage.clear();
  if(withIntro) {
    location.href = "/"
  }
}

onMounted(()=>{
  ZyneonSettings.setMenuExpanded(localStorage.getItem("nexapp.neo.settings.view.menu") === "true");
  if (secondarySelect.value) {
    secondarySelect.value.value = "/settings";
  }
})
</script>

<template>
  <div class="flex flex-col gap-4 px-4 py-5">
    <BackendBrowserConnectCard/>
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-window-plus flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold">{{ t('pages.tools.secondary.title') }}</span>
        </div>
        <p class="p-2">{{ t('pages.tools.secondary.description') }}</p>
        <div class="p-2 flex flex-col sm:flex-row gap-2">
          <select ref="secondarySelect" class="zyn-btn compact">
            <option class="bg-black text-white" value="/404">Error 404</option>
            <option class="bg-black text-white" value="/">Error 500</option>
            <option class="bg-black text-white" value="/501">Error 501</option>
            <option class="bg-black text-white" value="/library">{{ t('menu.library') }}</option>
            <option class="bg-black text-white" value="/downloads">{{ t('menu.downloads') }}</option>
            <option class="bg-black text-white" value="/settings">{{ t('menu.settings') }}</option>
            <option class="bg-black text-white" value="/skins">{{ t('menu.skins') }}</option>
            <option class="bg-black text-white" value="/skineditor">Skin Editor</option>
          </select>
          <a @click="launchSecondary" class="zyn-btn compact">
            <i class="bi bi-play"/>
            {{ t('pages.tools.secondary.launch') }}
          </a>
        </div>
      </div>
    </Card>
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-terminal flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold">{{ t('pages.tools.controls.title') }}</span>
        </div>
        <p class="p-2">{{ t('pages.tools.controls.description') }}</p>
        <div class="p-2 flex flex-col sm:flex-row gap-2">
          <a @click="WindowControls.reload" class="zyn-btn compact">
            <i class="bi bi-play"/>
            {{ t('pages.tools.controls.reload') }}
          </a>
          <a @click="WindowControls.restart" class="zyn-btn compact">
            <i class="bi bi-play"/>
            {{ t('pages.tools.controls.restart') }}
          </a>
          <button @click="WindowControls.toggleNative" class="zyn-btn compact">
            <i class="bi bi-play"/>
            {{ t('pages.tools.controls.native') }}
          </button>
        </div>
      </div>
    </Card>
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-trash flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold">{{ t('pages.tools.clearCache.title') }}</span>
        </div>
        <p class="p-2">{{ t('pages.tools.clearCache.description') }}</p>
        <div class="p-2 flex flex-col sm:flex-row gap-2">
          <a @click="clearCache(true)" class="zyn-btn compact">
            <i class="bi bi-trash"/>
            {{ t('pages.tools.clearCache.clear') }}
          </a>
          <a @click="clearCache(false)" class="zyn-btn compact">
            <i class="bi bi-trash"/>
            {{ t('pages.tools.clearCache.justClear') }}
          </a>
        </div>
      </div>
    </Card>
  </div>
</template>
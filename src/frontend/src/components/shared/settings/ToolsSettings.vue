<script setup lang="ts">
import {onMounted, ref} from "vue";
import {getApplicationStatus, WindowControls, ZyneonSettings} from "../../../assets/zyneon/scripts";
import {isApp} from "../../../assets/zyneon/scripts/shared";
import {useI18n} from "vue-i18n";
import Card from "../desktopelements/Card.vue";
const { t } = useI18n();

const secondarySelect = ref<HTMLSelectElement | null>(null);

/** `true` while the development mode is on, the switch shows it. */
const devMode = ref(ZyneonSettings.isDev);
/** `true` after the switch was used, until the windows restart. */
const switching = ref(false);

/**
 * Switches the development mode; the windows restart to take it over.
 *
 * @param event the change of the switch
 */
const toggleDevMode = (event: Event) => {
  const enabled = (event.target as HTMLInputElement).checked;
  devMode.value = enabled;
  switching.value = true;
  WindowControls.setDevMode(enabled);
}

const launchSecondary = () => {
  const path = secondarySelect.value?.value || "/";
  WindowControls.openSecondaryFrame(path);
}

onMounted(()=>{
  devMode.value = ZyneonSettings.isDev;
  void getApplicationStatus().then((status) => devMode.value = status.dev);
  ZyneonSettings.setMenuExpanded(localStorage.getItem("nexapp.neo.settings.view.menu") === "true");
  if (secondarySelect.value) {
    secondarySelect.value.value = "/settings";
  }
})
</script>

<template>
  <div class="p-4 flex flex-col gap-4 w-full">
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="icon-app-window flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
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
            <option v-if="devMode" value="/zyndex">Zyndex Manager</option>
          </select>
          <a @click="launchSecondary" class="zyn-btn compact">
            <i class="icon-play"/>
            {{ t('pages.tools.secondary.launch') }}
          </a>
        </div>
      </div>
    </Card>
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="icon-list-restart flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.tools.setup.title') }}</span>
        </div>
        <p class="p-2">{{ t('pages.tools.setup.description') }}</p>
        <div class="p-2">
          <router-link to="/setup">
            <button :disabled="!isApp" class="zyn-btn compact">
              <i class="icon-list-restart"></i>
              <span class="grow">{{ t("pages.tools.setup.title") }}</span>
            </button>
          </router-link>
        </div>
      </div>
    </Card>
    <Card v-if="devMode" border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="icon-database-cog flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.tools.zyndexManager.title') }}</span>
          <span class="tools-badge">{{ t('pages.tools.zyndexManager.badge') }}</span>
        </div>
        <p class="p-2">{{ t('pages.tools.zyndexManager.description') }}</p>
        <div class="p-2">
          <button type="button" class="zyn-btn compact" :disabled="!isApp" @click="WindowControls.openSecondaryFrame('/zyndex')"><i class="icon-square-arrow-out-up-right"></i>{{ t('pages.tools.zyndexManager.open') }}</button>
        </div>
      </div>
    </Card>
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="icon-code-xml flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold">{{ t('pages.tools.devMode.title') }}</span>
        </div>
        <p class="p-2">{{ t('pages.tools.devMode.description') }}</p>
        <div class="p-2">
          <label class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-2" :class="{'opacity-50': !WindowControls.canSetDevMode()}">
            <span>{{ switching ? t('pages.tools.devMode.restarting') : t('pages.tools.devMode.toggle') }}</span>
            <input type="checkbox" class="zyn-switch" :checked="devMode" :disabled="switching || !WindowControls.canSetDevMode()" @change="toggleDevMode">
          </label>
        </div>
      </div>
    </Card>
  </div>
</template>

<style scoped>
.tools-badge {
  padding: 0 0.5rem;
  border-radius: 999px;
  font-size: 0.7rem;
  font-weight: 600;
  line-height: 1.3rem;
  background: color-mix(in srgb, var(--zyn-warning) 30%, transparent);
}
</style>

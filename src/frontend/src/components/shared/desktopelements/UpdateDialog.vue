<script setup lang="ts">
import {computed} from "vue";
import {useI18n} from "vue-i18n";
import {getApiStatus, showUpdateDialog, updateDialog, WindowControls} from "../../../assets/zyneon/scripts";
import Card from "./Card.vue";
const { t } = useI18n();

/** `true` if this installation can't update itself yet and the update opens in the browser. */
const browserOnly = computed(() => getApiStatus().version.updateMethod === "flatpak");

/** `true` while the update can't be started again: it installs, or it installs once its download is done. */
const busy = computed(() => getApiStatus().version.updateState === "installing" || getApiStatus().version.updateQueued === true);

/** What happens when the update starts, empty for older backends that don't report it. */
const stateHint = computed(() => {
  const version = getApiStatus().version;
  if (browserOnly.value) {
    return t("overlay.updater.flatpak");
  }
  if (version.updateQueued) {
    return t("overlay.updater.states.queued");
  }
  if (version.updateState && version.updateState !== "none") {
    return t("overlay.updater.states." + version.updateState);
  }
  return "";
});

/** Starts the update and closes the dialog. */
function startUpdate() {
  WindowControls.update();
  showUpdateDialog(false);
}
</script>

<template>
  <div v-if="updateDialog()" class="absolute flex w-full h-full top-0 left-0 zyn-ov-darker-900 z-100 justify-center items-center settings">
    <Card  border-override="none" background-override="var(--zyn-ov-brighter-100)" class="max-w-140">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-download flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold">{{ t('overlay.updater.title') }}</span>
        </div>
        <p class="p-2">{{ t('overlay.updater.text') }}</p>
        <p v-if="stateHint" class="px-2 text-sm opacity-75">{{ stateHint }}</p>
        <p v-if="getApiStatus().version.updateMethod === 'package' && !busy" class="px-2 text-sm opacity-75">{{ t('overlay.updater.package') }}</p>
        <div class="p-2 flex flex-col sm:flex-row gap-2">
          <a class="zyn-btn compact" @click="showUpdateDialog(false)">{{ t('overlay.updater.close') }}</a>
          <a v-if="!busy" class="zyn-btn compact accent" @click="startUpdate">{{ browserOnly ? t('overlay.updater.openBrowser') : t('overlay.updater.update') }}</a>
        </div>
      </div>
    </Card>
  </div>
</template>

<style scoped>

</style>

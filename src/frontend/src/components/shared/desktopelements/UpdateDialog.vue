<script setup lang="ts">
import {computed} from "vue";
import {useI18n} from "vue-i18n";
import {getApiStatus, showUpdateDialog, updateDialog, WindowControls} from "../../../assets/zyneon/scripts";
import ModalDialog from "./ModalDialog.vue";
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
  <ModalDialog v-if="updateDialog()" icon="icon-download" :title="t('overlay.updater.title')" width="min(34rem, 92vw)" :draggable="false" closable fixed @close="showUpdateDialog(false)">
    <div class="flex flex-col gap-2 py-2">
      <p>{{ t('overlay.updater.text') }}</p>
      <p v-if="stateHint" class="text-sm opacity-75">{{ stateHint }}</p>
      <p v-if="getApiStatus().version.updateMethod === 'package' && !busy" class="text-sm opacity-75">{{ t('overlay.updater.package') }}</p>
    </div>
    <template #footer>
      <div class="flex justify-end gap-2 w-full">
        <button type="button" class="zyn-btn compact darker" @click="showUpdateDialog(false)">{{ t('overlay.updater.close') }}</button>
        <button v-if="!busy" type="button" class="zyn-btn compact accent" @click="startUpdate"><i :class="browserOnly ? 'icon-square-arrow-out-up-right' : 'icon-download'"></i>{{ browserOnly ? t('overlay.updater.openBrowser') : t('overlay.updater.update') }}</button>
      </div>
    </template>
  </ModalDialog>
</template>

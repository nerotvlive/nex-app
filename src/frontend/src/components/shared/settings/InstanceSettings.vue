<script setup lang="ts">
import {computed, ref} from "vue";
import Card from "../desktopelements/Card.vue";
import {useI18n} from "vue-i18n";
import JavaArgsSettings from "./JavaArgsSettings.vue";
import AppOnInstanceSettings from "./AppOnInstanceSettings.vue";
import SettingResetButton from "./SettingResetButton.vue";
import {
  chooseInstancePath,
  openInstanceFolder,
  resetInstancePath,
  useInstanceSettings,
  type InstanceField
} from "../../../assets/zyneon/scripts/instances";

const props = withDefaults(
    defineProps<{
      instance?: string
    }>(),
    {
      instance: undefined
    }
)

const {t} = useI18n();
const settings = useInstanceSettings(() => props.instance);
const pathFailed = ref(false);
const openFailed = ref(false);

/** The folder new instances are created in. */
const folder = computed(() => settings.data.value?.path ?? settings.data.value?.defaultPath ?? "");

async function choosePath() {
  pathFailed.value = false;
  try {
    await chooseInstancePath();
  } catch {
    pathFailed.value = true;
  }
  await settings.load();
}

async function openFolder() {
  pathFailed.value = false;
  openFailed.value = false;
  try {
    await openInstanceFolder();
  } catch {
    openFailed.value = true;
  }
}

async function resetPath() {
  pathFailed.value = false;
  try {
    await resetInstancePath();
  } catch {
    pathFailed.value = true;
  }
  await settings.load();
}

function toggleFullscreen(event: Event) {
  const checked = (event.target as HTMLInputElement).checked;
  void settings.save("fullscreen", checked);
}

/** Saves a window size. An empty field uses the default again. */
function saveSize(field: InstanceField, event: Event) {
  const input = event.target as HTMLInputElement;
  if (input.value === "") {
    void settings.reset(field);
    return;
  }
  if (!input.reportValidity()) {
    input.value = String(settings.value(field) || "");
    return;
  }
  void settings.save(field, input.valueAsNumber);
}

/** Shows a window size, 0 means the game default and is shown as an empty field. */
function sizeText(field: "width" | "height") {
  const size = settings.value(field);
  if (!size) {
    return "";
  }
  return String(size);
}
</script>

<template>
  <div class="p-4 flex flex-col gap-4 w-full settings">
    <Card v-if="!instance" border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-folder flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.settings.instance.path.title') }}</span>
        </div>
        <p class="px-2 pt-2">
          {{ t('pages.settings.instance.path.description') }}<br>
          <button v-if="folder" type="button" class="folder-path"
                  v-tooltip="t('pages.settings.instance.path.open')" @click="openFolder">
            <i class="bi bi-folder2"></i>
            <span>{{ folder }}</span>
            <span v-if="!settings.data.value?.path">({{ t('pages.settings.instance.path.default') }})</span>
          </button>
          <span v-else class="opacity-50 text-sm">{{ t('pages.settings.instance.path.placeholder') }}</span>
        </p>
        <div class="flex flex-col px-2 text-sm">
          <div class="flex flex-col lg:justify-between lg:flex-row py-2">
            <p>
              <span class="text-base">{{ t('pages.settings.instance.path.select.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.settings.instance.path.select.description') }}</span>
            </p>
            <div class="flex items-center justify-center gap-2">
              <button v-if="settings.data.value?.path" type="button" class="zyn-btn compact transparent"
                      v-tooltip="t('pages.settings.instance.path.reset')"
                      :aria-label="t('pages.settings.instance.path.reset')"
                      @click="resetPath">
                <i class="bi bi-arrow-counterclockwise"></i>
              </button>
              <button type="button" class="zyn-btn compact" :disabled="!settings.data.value" @click="choosePath">
                <i class="bi bi-folder"></i>
                <span>{{ t("pages.settings.instance.path.select.button") }}</span>
              </button>
            </div>
          </div>
        </div>
        <p v-if="pathFailed" class="px-2 text-sm zyn-text-danger-alt" role="alert">
          {{ t('pages.settings.instance.path.error') }}
        </p>
        <p v-if="openFailed" class="px-2 text-sm zyn-text-danger-alt" role="alert">
          {{ t('pages.settings.instance.path.openError') }}
        </p>
      </div>
    </Card>
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-window flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.settings.instance.window.title') }}</span>
        </div>
        <p class="px-2 pt-2">
          {{ t('pages.settings.instance.window.description') }}
        </p>
        <div class="flex flex-col px-2 text-sm">
          <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2">
            <p>
              <span class="text-base">{{ t('pages.settings.instance.window.fullscreen.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.settings.instance.window.fullscreen.description') }}</span>
            </p>
            <div class="flex items-center justify-center gap-2">
              <SettingResetButton :visible="settings.overridden('fullscreen')" @reset="settings.reset('fullscreen')"/>
              <input type="checkbox" class="zyn-switch"
                     :checked="settings.value('fullscreen') ?? false"
                     :disabled="!settings.data.value"
                     @change="toggleFullscreen">
            </div>
          </div>
          <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2">
            <p>
              <span class="text-base">{{ t('pages.settings.instance.window.width.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.settings.instance.window.width.description') }}</span>
            </p>
            <div class="flex items-center justify-center gap-2">
              <SettingResetButton :visible="settings.overridden('width')" @reset="settings.reset('width')"/>
              <input class="zyn-input compact shadowless w-18" placeholder="854" type="number" min="0" max="16384" step="1"
                     :value="sizeText('width')" :disabled="!settings.data.value"
                     @change="saveSize('width', $event)"/>
            </div>
          </div>
          <div class="flex flex-col lg:justify-between lg:flex-row py-2">
            <p>
              <span class="text-base">{{ t('pages.settings.instance.window.height.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.settings.instance.window.height.description') }}</span>
            </p>
            <div class="flex items-center justify-center gap-2">
              <SettingResetButton :visible="settings.overridden('height')" @reset="settings.reset('height')"/>
              <input class="zyn-input compact shadowless w-18" placeholder="480" type="number" min="0" max="16384" step="1"
                     :value="sizeText('height')" :disabled="!settings.data.value"
                     @change="saveSize('height', $event)"/>
            </div>
          </div>
        </div>
        <p v-if="settings.failed.value" class="px-2 text-sm zyn-text-danger-alt" role="alert">
          {{ t('pages.settings.instance.error') }}
        </p>
      </div>
    </Card>
    <JavaArgsSettings :instance="instance"/>
    <AppOnInstanceSettings :instance="instance"/>
    <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-box-seam flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.settings.instance.packUpdates.title') }}</span>
        </div>
        <p class="px-2 pt-2">{{ t('pages.settings.instance.packUpdates.description') }}</p>
        <div class="flex flex-col px-2 text-sm">
          <div class="flex flex-col lg:justify-between lg:flex-row py-2 border-b">
            <p>
              <span class="text-base">{{ t('pages.settings.instance.packUpdates.backupBeforeUpdate.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.settings.instance.packUpdates.backupBeforeUpdate.description') }}</span>
            </p>
            <div class="flex items-center justify-center gap-2">
              <SettingResetButton :visible="settings.overridden('backupBeforeUpdate')" @reset="settings.reset('backupBeforeUpdate')"/>
              <input type="checkbox" class="zyn-switch" :checked="settings.value('backupBeforeUpdate') ?? true" :disabled="!settings.data.value" :aria-label="t('pages.settings.instance.packUpdates.backupBeforeUpdate.title')" @change="settings.save('backupBeforeUpdate', ($event.target as HTMLInputElement).checked)">
            </div>
          </div>
          <div class="flex flex-col lg:justify-between lg:flex-row py-2">
            <p>
              <span class="text-base">{{ t('pages.settings.instance.packUpdates.restoreRemovedPackFiles.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.settings.instance.packUpdates.restoreRemovedPackFiles.description') }}</span>
            </p>
            <div class="flex items-center justify-center gap-2">
              <SettingResetButton :visible="settings.overridden('restoreRemovedPackFiles')" @reset="settings.reset('restoreRemovedPackFiles')"/>
              <input type="checkbox" class="zyn-switch" :checked="settings.value('restoreRemovedPackFiles') ?? false" :disabled="!settings.data.value" :aria-label="t('pages.settings.instance.packUpdates.restoreRemovedPackFiles.title')" @change="settings.save('restoreRemovedPackFiles', ($event.target as HTMLInputElement).checked)">
            </div>
          </div>
        </div>
      </div>
    </Card>
  </div>
</template>

<style scoped>
.folder-path {
  display: flex;
  align-items: center;
  gap: 0.4rem;
  max-width: 100%;
  text-align: start;
  font-size: 0.875rem;
  overflow-wrap: anywhere;
  opacity: 0.5;
  cursor: pointer;
  transition: 0.15s ease all;
}

.folder-path:hover {
  opacity: 0.8;
  text-decoration: underline;
}
</style>

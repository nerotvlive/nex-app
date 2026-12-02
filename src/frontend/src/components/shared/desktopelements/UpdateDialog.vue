<script setup lang="ts">
import {useI18n} from "vue-i18n";
import {ref} from "vue";
import {showUpdateDialog, updateDialog, WindowControls} from "../../../assets/zyneon/scripts";
import Card from "./Card.vue";
import ModalDialog from "./ModalDialog.vue";
const { t } = useI18n();

const view = ref("dialog");
</script>

<template>
  <div v-if="updateDialog() && view === 'dialog'" class="absolute flex w-full h-full top-0 left-0 zyn-ov-darker-900 z-100 justify-center items-center settings" @mousedown="WindowControls.startDrag()">
    <Card  border-override="none" background-override="var(--zyn-ov-brighter-100)" class="max-w-140">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="bi bi-download flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold">{{ t('overlay.updater.title') }}</span>
        </div>
        <p class="p-2">{{ t('overlay.updater.text') }}</p>
        <div class="p-2 flex flex-col sm:flex-row gap-2" @mousedown.stop>
          <a class="zyn-btn compact" @click="showUpdateDialog(false)">{{ t('overlay.updater.close') }}</a>
          <a class="zyn-btn compact accent" @click="WindowControls.update(); view = 'download'">{{ t('overlay.updater.update') }}</a>
        </div>
      </div>
    </Card>
  </div>
  <ModalDialog floating :closable="false" v-if="updateDialog() && view === 'download'">
    <template #header>
      <strong>{{ t('overlay.updater.updating') }}</strong>
    </template>
    <template #default>
      {{ t('overlay.updater.wait') }}
    </template>
    <template #footer>
      <span class="opacity-50 text-xs">{{ t('overlay.updater.hint') }}</span>
    </template>
  </ModalDialog>
</template>

<style scoped>

</style>
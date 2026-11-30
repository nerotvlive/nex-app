<script setup lang="ts">
import CardStructured from "./CardStructured.vue";
import {useI18n} from "vue-i18n";
import {ref} from "vue";
import {showUpdateDialog, updateDialog, WindowControls} from "../../../assets/zyneon/scripts";
const { t } = useI18n();

const view = ref("dialog");
</script>

<template>
  <div v-if="updateDialog()" class="absolute flex w-full h-full top-0 left-0 zyn-ov-darker-900 z-100 justify-center items-center">
    <CardStructured class="w-fit max-w-120 h-fit" v-if="view === 'dialog'">
      <template #header>
        <div class="mb-2 text-xl font-bold">{{ t('overlay.updater.title') }}</div>
      </template>
      <template #content>
        <p class="text-lg">{{ t('overlay.updater.text') }}</p>
      </template>
      <template #footer>
        <div class="flex gap-2">
          <a class="zyn-btn" @click="showUpdateDialog(false)">{{ t('overlay.updater.close') }}</a>
          <a class="zyn-btn accent" @click="WindowControls.update(); view = 'download'">{{ t('overlay.updater.update') }}</a>
        </div>
      </template>
    </CardStructured>
    <p v-if="view === 'download'" class="text-3xl">{{ t('overlay.updater.wait') }}</p>
  </div>
</template>

<style scoped>

</style>
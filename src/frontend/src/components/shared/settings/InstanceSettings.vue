<script setup lang="ts">
import Card from "../desktopelements/Card.vue";
import {useI18n} from "vue-i18n";
import JavaArgsSettings from "./JavaArgsSettings.vue";
import AppOnInstanceSettings from "./AppOnInstanceSettings.vue";

const props = withDefaults(
    defineProps<{
      instance?: string
    }>(),
    {
      instance: undefined
    }
)

const {t} = useI18n();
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
          <span class="opacity-50 text-sm">{{ t('pages.settings.instance.path.placeholder') }}</span>
        </p>
        <div class="flex flex-col px-2 text-sm">
          <div class="flex flex-col lg:justify-between lg:flex-row py-2">
            <p>
              <span class="text-base">{{ t('pages.settings.instance.path.select.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.settings.instance.path.select.description') }}</span>
            </p>
            <div class="flex items-center justify-center">
              <button type="button" class="zyn-btn compact">
                <i class="bi bi-folder"></i>
                <span>{{ t("pages.settings.instance.path.select.button") }}</span>
              </button>
            </div>
          </div>
        </div>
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
            <div class="flex items-center justify-center">
              <input type="checkbox" class="zyn-switch">
            </div>
          </div>
          <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2">
            <p>
              <span class="text-base">{{ t('pages.settings.instance.window.width.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.settings.instance.window.width.description') }}</span>
            </p>
            <div class="flex items-center justify-center">
              <input class="zyn-input compact shadowless w-18" placeholder="854" type="number" min="0" step="1"/>
            </div>
          </div>
          <div class="flex flex-col lg:justify-between lg:flex-row py-2">
            <p>
              <span class="text-base">{{ t('pages.settings.instance.window.height.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.settings.instance.window.height.description') }}</span>
            </p>
            <div class="flex items-center justify-center">
              <input class="zyn-input compact shadowless w-18" placeholder="480" type="number" min="0" step="1"/>
            </div>
          </div>
        </div>
      </div>
    </Card>
    <JavaArgsSettings :instance="instance"/>
    <AppOnInstanceSettings :instance="instance"/>
  </div>
</template>

<style scoped>

</style>
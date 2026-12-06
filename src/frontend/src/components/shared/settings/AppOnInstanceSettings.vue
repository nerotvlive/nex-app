<script setup lang="ts">
import Card from "../desktopelements/Card.vue";
import {useI18n} from "vue-i18n";

const props = withDefaults(
    defineProps<{
      instance?: string
    }>(),
    {
      instance: undefined
    }
)

const { t } = useI18n();
</script>

<template>
  <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
    <div class="flex flex-col gap-2 p-4">
      <div class="flex gap-4 items-center">
        <i class="icon-shield-lock flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
        <span class="font-bold grow">{{ t('pages.settings.instance.startStopBehavior.title') }}</span>
      </div>
      <p class="px-2 pt-2">{{ t('pages.settings.instance.startStopBehavior.description') }}</p>
      <div class="flex flex-col px-2 text-sm">
        <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2">
          <p>
            <span class="text-base">{{ t('pages.settings.instance.startStopBehavior.minimize.title') }}</span><br>
            <span class="opacity-50">{{ t('pages.settings.instance.startStopBehavior.minimize.description') }}</span>
          </p>
          <div class="flex items-center justify-center">
            <input type="checkbox" class="zyn-switch">
          </div>
        </div>
        <div class="flex flex-col lg:justify-between lg:flex-row py-2">
          <p>
            <span class="text-base">{{ t('pages.settings.instance.startStopBehavior.restore.title') }}</span><br>
            <span class="opacity-50">{{ t('pages.settings.instance.startStopBehavior.restore.description') }}</span>
          </p>
          <div class="flex items-center justify-center">
            <input type="checkbox" class="zyn-switch">
          </div>
        </div>
      </div>
    </div>
  </Card>
</template>

<style scoped>

</style>
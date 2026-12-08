<script setup lang="ts">
import {useI18n} from "vue-i18n";

const props = withDefaults(
    defineProps<{
      instance?: string
    }>(),
    {
      instance: undefined
    }
)

const {t} = useI18n();
import Card from "../desktopelements/Card.vue";
</script>

<template>
  <Card border-override="none" background-override="var(--zyn-ov-brighter-100)">
    <div class="flex flex-col gap-2 p-4">
      <div class="flex gap-4 items-center">
        <i class="bi bi-terminal flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
        <span class="font-bold grow">{{ t('pages.settings.java.arguments.title') }}</span>
      </div>
      <p class="px-2 pt-2">
        {{ t('pages.settings.java.arguments.description') }}
      </p>
      <div class="flex flex-col px-2 text-sm">
        <div class="flex flex-col lg:justify-between border-b lg:flex-row py-2">
          <p>
            <span class="text-base">{{ t('pages.settings.java.arguments.memory.title') }}</span><br>
            <span class="opacity-50">{{ t('pages.settings.java.arguments.memory.description') }}</span>
          </p>
          <div class="flex items-center justify-center gap-5">
            <input type="range" class="zyn-range w-40">
            <label class="value">
              <input type="number" placeholder="4096" min="1024" style="max-width: 3rem; min-width: 3rem;"/>{{ t('pages.settings.java.arguments.memory.unit') }}
            </label>
          </div>
        </div>
        <div class="flex flex-col lg:justify-between border-b py-2">
          <p>
            <span class="text-base">{{ t('pages.settings.java.arguments.jvmArgs.title') }}</span><br>
            <span class="opacity-50">{{ t('pages.settings.java.arguments.jvmArgs.description') }}</span>
          </p>
          <div class="flex items-center justify-center">
            <input class="zyn-input w-full mt-2 mb-1 compact shadowless w-18" type="text"/>
          </div>
        </div>
        <div class="flex flex-col lg:justify-between py-2">
          <p>
            <span class="text-base">{{ t('pages.settings.java.arguments.envArgs.title') }}</span><br>
            <span class="opacity-50">{{ t('pages.settings.java.arguments.envArgs.description') }}</span>
          </p>
          <div class="flex items-center justify-center">
            <input class="zyn-input w-full mt-2 compact shadowless w-18" type="text"/>
          </div>
        </div>
      </div>
    </div>
  </Card>
</template>

<style scoped>

</style>
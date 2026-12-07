<script setup lang="ts">
import {useI18n} from "vue-i18n";

const emit = defineEmits<{ (event: 'newInstance'): void, (event: 'seeInstances'): void }>();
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
  <div v-if="!instance" class="flex flex-col justify-center items-center h-full p-4 text-center">
    <strong>{{ t("pages.library.instance.noInstance.title") }}</strong>
    <p>{{ t("pages.library.instance.noInstance.description") }}</p>
    <br>
    <div class="flex gap-2">
      <button class="zyn-btn accent" @click="emit('newInstance')">
        <i class="bi bi-plus-lg mr-1"/>
        <span>{{ t("pages.library.menu.add") }}</span>
      </button>
      <button class="zyn-btn" @click="emit('seeInstances')">
        <i class="bi bi-list-ul mr-1"/>
        <span>{{ t("pages.library.instance.noInstance.list") }}</span>
      </button>
    </div>
  </div>
</template>

<style scoped>

</style>
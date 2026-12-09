<script setup lang="ts">
import {useI18n} from "vue-i18n";
import Card from "../desktopelements/Card.vue";
import {loaderNames, useInstances} from "../../../assets/zyneon/scripts/instances";

const emit = defineEmits<{
  open: [id: string];
  newInstance: [];
}>();

const {t} = useI18n();
const {instances, loaded, failed} = useInstances();
</script>

<template>
  <div class="p-4 flex flex-col gap-4 w-full">
    <strong>{{ t('pages.library.overview.title') }}</strong>
    <p v-if="failed" class="text-sm zyn-text-danger-alt" role="alert">{{ t('pages.library.overview.error') }}</p>
    <div v-if="instances.length" class="grid">
      <Card v-for="instance in instances" :key="instance.id"
            border-override="none" background-override="var(--zyn-ov-brighter-100)">
        <button class="entry flex items-center gap-3 p-3 w-full text-start" @click="emit('open', instance.id)">
          <span class="icon w-12 h-12 shrink-0 zyn-br-sm flex justify-center items-center text-xl">
            <i class="bi bi-box opacity-50"></i>
          </span>
          <span class="flex flex-col min-w-0">
            <strong class="truncate">{{ instance.name }}</strong>
            <span class="text-sm opacity-50 truncate">{{ instance.minecraftVersion }} · {{ loaderNames[instance.loader] }}</span>
          </span>
        </button>
      </Card>
    </div>
    <div v-else-if="loaded" class="flex flex-col items-center gap-2 py-8 text-center">
      <span class="opacity-50">{{ t('pages.library.overview.empty') }}</span>
      <button class="zyn-btn accent compact" @click="emit('newInstance')">
        <i class="bi bi-plus-lg"></i>
        <span>{{ t('pages.library.menu.add') }}</span>
      </button>
    </div>
  </div>
</template>

<style scoped>
.grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(14rem, 1fr));
  gap: 0.75rem;
}

.entry {
  cursor: pointer;
}

.icon {
  background: var(--zyn-ov-brighter-200);
}
</style>

<script setup lang="ts">
import {computed, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import InstanceSettings from "../settings/InstanceSettings.vue";
import LibraryTabs from "./LibraryTabs.vue";
import LibraryInstanceEditor from "./LibraryInstanceEditor.vue";
import LibraryInstanceDesign from "./LibraryInstanceDesign.vue";
import {deleteInstance, useInstances} from "../../../assets/zyneon/scripts/instances";

const props = defineProps<{
  /** The id of the instance whose settings are shown. */
  instance: string;
}>();

const emit = defineEmits<{
  /** The instance was deleted. */
  deleted: [];
  /** The instance got a new id. */
  renamed: [id: string];
}>();

const {t} = useI18n();
const {instances} = useInstances();

/** The instance, `undefined` while the list doesn't contain it. */
const selected = computed(() => instances.value.find(entry => entry.id === props.instance));

/** The tabs of the settings, in the order they are shown. */
const TABS = [
  {id: "instance", icon: "bi-box"},
  {id: "design", icon: "bi-palette"},
  {id: "game", icon: "bi-controller"}
] as const;

/** The id of a tab of the settings. */
type SettingsTab = typeof TABS[number]["id"];

/** The tab that is shown. */
const tab = ref<SettingsTab>("instance");

/** The tabs with their translated names, for the tab bar. */
const tabItems = computed(() => TABS.map(entry => ({...entry, label: t('pages.library.instance.settingsTabs.' + entry.id)})));

const confirmDelete = ref(false);
const deleting = ref(false);
const deleteFailed = ref(false);

/** The id the instance was just renamed to, the tab stays open then. */
let renamedTo: string | null = null;

watch(() => props.instance, now => {
  if (now !== renamedTo) {
    tab.value = "instance";
  }
  renamedTo = null;
  confirmDelete.value = false;
  deleteFailed.value = false;
});

/**
 * Passes a new id on, so the library follows the renamed instance.
 *
 * @param id the new id
 */
function onRenamed(id: string) {
  renamedTo = id;
  emit("renamed", id);
}

/** The first click asks for confirmation, the second one deletes the instance. */
async function remove() {
  const instance = selected.value;
  if (!instance || deleting.value) return;
  if (!confirmDelete.value) {
    confirmDelete.value = true;
    return;
  }
  deleting.value = true;
  deleteFailed.value = false;
  try {
    await deleteInstance(instance.id);
    emit("deleted");
  } catch {
    deleteFailed.value = true;
  } finally {
    deleting.value = false;
    confirmDelete.value = false;
  }
}
</script>

<template>
  <div v-if="selected" class="library-instance-settings flex flex-col flex-1 min-h-0">
    <LibraryTabs v-model="tab" :tabs="tabItems"/>

    <div v-if="tab === 'game'" class="library-tab-panel" role="tabpanel">
      <InstanceSettings :instance="selected.id"/>
      <div class="flex items-center justify-end gap-2 p-4 pt-0">
        <p v-if="deleteFailed" class="text-sm zyn-text-danger-alt grow" role="alert">{{ t('pages.library.instance.deleteError') }}</p>
        <button class="zyn-btn compact hover-danger" :class="{danger: confirmDelete}" :disabled="deleting" @click="remove" @blur="confirmDelete = false">
          <i class="bi bi-trash"></i>
          <span v-if="confirmDelete">{{ t('pages.library.instance.confirmDelete') }}</span>
          <span v-else>{{ t('pages.library.instance.delete') }}</span>
        </button>
      </div>
    </div>

    <div v-else-if="tab === 'instance'" class="library-tab-panel" role="tabpanel">
      <LibraryInstanceEditor :instance="selected.id" @renamed="onRenamed"/>
    </div>

    <div v-else class="library-tab-panel" role="tabpanel">
      <LibraryInstanceDesign :instance="selected.id"/>
    </div>
  </div>
</template>

<style scoped>
.library-tab-panel {
  flex: 1 1 auto;
  min-height: 0;
  overflow-y: auto;
}
</style>

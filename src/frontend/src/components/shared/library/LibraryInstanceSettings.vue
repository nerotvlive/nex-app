<script setup lang="ts">
import {computed} from "vue";
import {useI18n} from "vue-i18n";
import InstanceSettings from "../settings/InstanceSettings.vue";
import LibraryTabs from "./LibraryTabs.vue";
import LibraryInstanceEditor from "./LibraryInstanceEditor.vue";
import LibraryInstanceDesign from "./LibraryInstanceDesign.vue";
import LibraryInstancePack from "./LibraryInstancePack.vue";
import LibraryInstanceDanger from "./LibraryInstanceDanger.vue";
import {useInstances} from "../../../assets/zyneon/scripts/instances";
import {SETTINGS_TABS, settingsTab} from "../../../assets/zyneon/scripts/libraryState";

const props = defineProps<{
  /** The id of the instance whose settings are shown. */
  instance: string;
}>();

const emit = defineEmits<{
  /** The instance got a new id. */
  renamed: [id: string];
}>();

const {t} = useI18n();
const {instances} = useInstances();

/** The instance, `undefined` while the list doesn't contain it. */
const selected = computed(() => instances.value.find(entry => entry.id === props.instance));

/** The icons of the tabs of the settings. */
const ICONS: Record<typeof SETTINGS_TABS[number], string> = {instance: "icon-box", design: "icon-palette", game: "icon-gamepad-2"};

/**
 * The tab that is shown. It lives in `libraryState`, so it is part of the address of the library (back and forward)
 * and goes back to the first tab when another instance is chosen (`resetSection`, a renamed instance keeps it).
 */
const tab = settingsTab;

/** The tabs with their translated names, for the tab bar. */
const tabItems = computed(() => SETTINGS_TABS.map(id => ({id, icon: ICONS[id], label: t('pages.library.instance.settingsTabs.' + id)})));

/**
 * Passes a new id on, so the library follows the renamed instance.
 *
 * @param id the new id
 */
function onRenamed(id: string) {
  emit("renamed", id);
}

</script>

<template>
  <div v-if="selected" class="library-instance-settings flex flex-col flex-1 min-h-0">
    <LibraryTabs v-model="tab" :tabs="tabItems"/>

    <div v-if="tab === 'game'" class="library-tab-panel" role="tabpanel">
      <InstanceSettings :instance="selected.id"/>
    </div>

    <div v-else-if="tab === 'instance'" class="library-tab-panel" role="tabpanel">
      <LibraryInstanceEditor :instance="selected.id" @renamed="onRenamed"/>
      <div class="px-4 pb-4 flex flex-col gap-4">
        <LibraryInstancePack :instance="selected.id"/>
        <LibraryInstanceDanger :instance="selected.id"/>
      </div>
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

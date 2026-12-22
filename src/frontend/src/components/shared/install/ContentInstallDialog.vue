<script setup lang="ts">
import {computed, ref} from "vue";
import {useI18n} from "vue-i18n";
import ModalDialog from "../desktopelements/ModalDialog.vue";
import {IpcError} from "../../../assets/zyneon/scripts/api";
import {loaderNames, refreshInstances, useInstances, type LocalInstance} from "../../../assets/zyneon/scripts/instances";
import {installContent, type ContentFileKind, type ContentSource} from "../../../assets/zyneon/scripts/content";

const props = defineProps<{
  /** The kind of the project. */
  kind: ContentFileKind;
  /** The platform of the project. */
  source: ContentSource;
  /** The project. */
  projectId: string;
  /** The name of the project. */
  title: string;
  /** The version to install, `null` for the newest that fits the chosen instance. */
  versionId?: string | null;
}>();

const emit = defineEmits<{
  /** The dialog was closed. */
  close: [];
  /** The project was installed into an instance. */
  installed: [instanceId: string];
}>();

const {t} = useI18n();
const {instances} = useInstances();
void refreshInstances();

/** The filter text. */
const filter = ref("");
/** The instance an install runs for, `null` while none runs. */
const running = ref<string | null>(null);
/** Instances the project was installed into. */
const done = ref<Set<string>>(new Set());
/** The last error, `null` without one. */
const error = ref<string | null>(null);

/** @returns the instances that match the filter; mods only go into modded instances */
const shown = computed<LocalInstance[]>(() => {
  const text: string = filter.value.trim().toLowerCase();
  return instances.value.filter((instance: LocalInstance) => (props.kind !== "mods" || instance.loader !== "VANILLA") && (!text || instance.name.toLowerCase().includes(text)));
});

/**
 * @param instance the instance to install into
 */
const install = async (instance: LocalInstance): Promise<void> => {
  running.value = instance.id;
  error.value = null;
  try {
    await installContent(instance.id, props.kind, props.source, props.projectId, props.versionId ?? null);
    done.value = new Set([...done.value, instance.id]);
    emit("installed", instance.id);
  } catch (reason) {
    error.value = reason instanceof IpcError && reason.status === 409 ? t("install.noFittingVersion", {name: instance.name})
        : reason instanceof IpcError && reason.status === 403 ? t("install.locked", {name: instance.name}) : t("install.failed");
  } finally {
    running.value = null;
  }
};
</script>

<template>
  <ModalDialog icon="bi bi-download" :title="t('install.contentTitle', {name: title})" width="min(32rem, 92vw)" max-height="80vh" :draggable="false" close-on-backdrop fixed @close="emit('close')">
    <div class="flex flex-col gap-2 py-2">
      <p class="text-sm opacity-70">{{ t('install.chooseInstance') }}</p>
      <input v-model="filter" type="search" class="zyn-input" :placeholder="t('pages.library.instance.content.filter')">
      <p v-if="error" class="text-xs zyn-text-danger-alt">{{ error }}</p>
      <p v-if="shown.length === 0" class="text-sm opacity-50 p-2">{{ t('install.noInstances') }}</p>
      <div v-for="instance in shown" :key="instance.id" class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-2">
        <span class="flex flex-col min-w-0"><strong class="truncate">{{ instance.name }}</strong><span class="text-xs opacity-50">{{ instance.minecraftVersion }} · {{ loaderNames[instance.loader] }}</span></span>
        <span v-if="done.has(instance.id)" class="text-xs flex items-center gap-1 px-2"><i class="bi bi-check-lg"></i>{{ t('install.installed') }}</span>
        <span v-else-if="kind === 'mods' && instance.editable === false" class="text-xs opacity-60 flex items-center gap-1 px-2" v-tooltip="t('install.lockedHint')"><i class="bi bi-lock"></i>{{ t('install.lockedShort') }}</span>
        <button v-else type="button" class="zyn-btn compact darker" :disabled="running !== null" @click="install(instance)"><i class="bi" :class="running === instance.id ? 'bi-arrow-repeat content-install-spin' : 'bi-download'"></i>{{ t('install.install') }}</button>
      </div>
    </div>
  </ModalDialog>
</template>

<style scoped>
.content-install-spin {
  display: inline-block;
  animation: content-install-spin 1s linear infinite;
}

@keyframes content-install-spin {
  to {
    transform: rotate(360deg);
  }
}
</style>

<script setup lang="ts">
import {computed, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import {useRouter} from "vue-router";
import ModalDialog from "../desktopelements/ModalDialog.vue";
import {IpcError} from "../../../assets/zyneon/scripts/api";
import {openExternal} from "../../../assets/zyneon/scripts/shared";
import {openTab} from "../../../assets/zyneon/scripts/tabs";
import {loadVersions, SEARCH_SOURCES, type ResourceVersion, type SearchSource, type SourceId} from "../../../assets/zyneon/scripts/search";
import {installPack, openDownloadsFolder, resolveBlockedFiles, type BlockedFile} from "../../../assets/zyneon/scripts/packs";
import {refreshInstances} from "../../../assets/zyneon/scripts/instances";

const props = defineProps<{
  /** The platform of the pack. */
  source: SourceId;
  /** The project of the pack. */
  projectId: string;
  /** The name of the pack, the default name of the instance. */
  title: string;
  /** The icon of the pack, `null` without one. */
  iconUrl: string | null;
  /** The version to preselect, `null` for the newest release. */
  versionId?: string | null;
}>();

const emit = defineEmits<{
  /** The dialog was closed. */
  close: [];
}>();

const {t, d} = useI18n();
const router = useRouter();

/** The versions of the pack, `null` while they load. */
const versions = ref<ResourceVersion[] | null>(null);
/** The chosen version. */
const version = ref("");
/** The name of the instance, empty for the name of the pack. */
const name = ref("");
/** `true` to allow editing the metadata. */
const editable = ref(false);
/** `true` to follow new versions of the pack. */
const autoUpdate = ref(true);
/** Where the dialog is. */
const state = ref<"form" | "installing" | "done" | "failed">("form");
/** The error after a failed install. */
const error = ref("");
/** The new instance after the install. */
const instanceId = ref("");
/** Files the user has to download by hand. */
const blocked = ref<BlockedFile[]>([]);
/** `true` while the downloads folder is checked. */
const checking = ref(false);

/** @returns the source as people read it */
const sourceName = computed<string>(() => SEARCH_SOURCES.find((entry: SearchSource) => entry.id === props.source)?.name ?? props.source);

/** Loads the versions and preselects one. */
const load = async (): Promise<void> => {
  try {
    const page = await loadVersions(props.source, props.projectId);
    versions.value = page.versions;
    const wanted: ResourceVersion | undefined = page.versions.find((entry: ResourceVersion) => entry.id === props.versionId)
        ?? page.versions.find((entry: ResourceVersion) => entry.type === "release")
        ?? page.versions[0];
    version.value = wanted?.id ?? "";
  } catch {
    versions.value = [];
    error.value = t("install.loadError");
  }
};

/**
 * @param entry a version
 * @returns its label in the list
 */
const label = (entry: ResourceVersion): string => {
  const date: string = entry.date ? d(new Date(entry.date), {year: "numeric", month: "short", day: "numeric"}) : "";
  const parts: string[] = [entry.number || entry.name, entry.gameVersions[0] ?? "", entry.loaders.join(", "), date];
  const type: string = entry.type === "release" ? "" : ` (${t("pages.library.instance.content.types." + entry.type)})`;
  return parts.filter((part: string) => part).join(" · ") + type;
};

/** Installs the pack. */
const install = async (): Promise<void> => {
  state.value = "installing";
  error.value = "";
  try {
    const result = await installPack({source: props.source, projectId: props.projectId, versionId: version.value, name: name.value, editable: editable.value, autoUpdate: autoUpdate.value});
    instanceId.value = result.instanceId;
    blocked.value = result.blocked;
    state.value = "done";
    void refreshInstances();
  } catch (reason) {
    state.value = "failed";
    if (reason instanceof IpcError && reason.status === 409) {
      error.value = t("install.notAllowed");
    } else if (reason instanceof IpcError && reason.status === 410) {
      error.value = t("install.cancelled");
    } else {
      error.value = t("install.failed");
    }
  }
};

/** Takes over the files the user downloaded by hand. */
const takeOver = async (): Promise<void> => {
  checking.value = true;
  try {
    blocked.value = (await resolveBlockedFiles(instanceId.value)).remaining;
  } finally {
    checking.value = false;
  }
};

/** Opens the new instance in the library. */
const openInstance = (): void => {
  emit("close");
  void router.push(openTab(`/library?view=instance&instance=${encodeURIComponent(instanceId.value)}`).path);
};

watch(() => props.projectId, () => void load(), {immediate: true});
</script>

<template>
  <ModalDialog icon="bi bi-box-seam" :title="t('install.packTitle', {name: title})" width="min(34rem, 92vw)" :draggable="false" :closable="state !== 'installing'" fixed @close="emit('close')">
    <div class="flex flex-col gap-3 py-2">
      <div class="flex items-center gap-3">
        <div class="install-icon zyn-br-md"><img v-if="iconUrl" :src="iconUrl" alt="" draggable="false"><i v-else class="bi bi-box-seam"></i></div>
        <div class="flex flex-col min-w-0"><strong class="truncate">{{ title }}</strong><span class="text-xs opacity-50">{{ sourceName }}</span></div>
      </div>
      <template v-if="state === 'form'">
        <label class="flex flex-col gap-1"><span class="text-sm opacity-70">{{ t('install.version') }}</span><select v-model="version" class="zyn-select install-select" :disabled="!versions || versions.length === 0"><option v-if="!versions" value="">{{ t('install.loadingVersions') }}</option><option v-for="entry in versions ?? []" :key="entry.id" :value="entry.id">{{ label(entry) }}</option></select></label>
        <label class="flex flex-col gap-1"><span class="text-sm opacity-70">{{ t('install.name') }}</span><input v-model="name" class="zyn-input" maxlength="64" :placeholder="title"></label>
        <label class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-2"><span class="flex flex-col"><span>{{ t('install.autoUpdate') }}</span><span class="text-xs opacity-50">{{ t('install.autoUpdateHint') }}</span></span><input v-model="autoUpdate" type="checkbox" class="zyn-switch"></label>
        <label class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-2"><span class="flex flex-col"><span>{{ t('install.editable') }}</span><span class="text-xs opacity-50">{{ t('install.editableHint') }}</span></span><input v-model="editable" type="checkbox" class="zyn-switch"></label>
        <p v-if="error" class="text-xs zyn-text-danger-alt">{{ error }}</p>
      </template>
      <div v-else-if="state === 'installing'" class="flex flex-col items-center gap-2 p-4 text-center">
        <i class="bi bi-arrow-repeat install-spin text-2xl"></i>
        <span>{{ t('install.installing') }}</span>
        <span class="text-xs opacity-50">{{ t('install.progressHint') }}</span>
      </div>
      <div v-else-if="state === 'done'" class="flex flex-col gap-2">
        <p class="flex items-center gap-2"><i class="bi bi-check-circle-fill install-ok"></i>{{ t('install.done') }}</p>
        <template v-if="blocked.length > 0">
          <p class="text-sm">{{ t('install.blockedIntro', blocked.length) }}</p>
          <div class="install-blocked flex flex-col gap-1">
            <div v-for="file in blocked" :key="file.target" class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-2 text-sm">
              <span class="flex flex-col min-w-0"><strong class="truncate">{{ file.projectName }}</strong><span class="text-xs opacity-50 truncate">{{ file.fileName }}</span></span>
              <button v-if="file.url" type="button" class="zyn-btn compact darker" @click="openExternal(file.url)"><i class="bi bi-box-arrow-up-right"></i>{{ t('install.download') }}</button>
            </div>
          </div>
          <div class="flex flex-wrap gap-2">
            <button type="button" class="zyn-btn compact darker" @click="openDownloadsFolder()"><i class="bi bi-folder2-open"></i>{{ t('install.openDownloads') }}</button>
            <button type="button" class="zyn-btn compact darker" :disabled="checking" @click="takeOver"><i class="bi" :class="checking ? 'bi-arrow-repeat install-spin' : 'bi-arrow-down-circle'"></i>{{ t('install.takeOver') }}</button>
          </div>
        </template>
      </div>
      <p v-else class="text-sm zyn-text-danger-alt">{{ error }}</p>
    </div>
    <template #footer>
      <div class="flex justify-end gap-2 w-full">
        <template v-if="state === 'form'">
          <button type="button" class="zyn-btn compact darker" @click="emit('close')">{{ t('pages.library.instance.content.cancel') }}</button>
          <button type="button" class="zyn-btn compact accent" :disabled="!version" @click="install(); emit('close')"><i class="bi bi-download"></i>{{ t('install.install') }}</button>
        </template>
        <button v-else-if="state === 'installing'" type="button" class="zyn-btn compact darker" @click="emit('close')">{{ t('install.background') }}</button>
        <template v-else-if="state === 'done'">
          <button type="button" class="zyn-btn compact darker" @click="emit('close')">{{ t('install.close') }}</button>
          <button type="button" class="zyn-btn compact accent" @click="openInstance"><i class="bi bi-collection"></i>{{ t('install.openInstance') }}</button>
        </template>
        <template v-else>
          <button type="button" class="zyn-btn compact darker" @click="emit('close')">{{ t('install.close') }}</button>
          <button type="button" class="zyn-btn compact accent" @click="state = 'form'">{{ t('pages.library.instance.content.retry') }}</button>
        </template>
      </div>
    </template>
  </ModalDialog>
</template>

<style scoped>
.install-icon {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 3rem;
  height: 3rem;
  overflow: hidden;
  background: var(--zyn-ov-darker-200);
  font-size: 1.3rem;
}

.install-icon img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.install-select {
  width: 100%;
}

.install-blocked {
  max-height: 14rem;
  overflow-y: auto;
}

.install-ok {
  color: #1bab4f;
}

.install-spin {
  display: inline-block;
  animation: install-spin 1s linear infinite;
}

@keyframes install-spin {
  to {
    transform: rotate(360deg);
  }
}
</style>

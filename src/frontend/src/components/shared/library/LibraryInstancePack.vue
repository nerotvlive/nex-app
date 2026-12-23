<script setup lang="ts">
import {computed, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import Card from "../desktopelements/Card.vue";
import ModalDialog from "../desktopelements/ModalDialog.vue";
import {IpcError} from "../../../assets/zyneon/scripts/api";
import {useRouter} from "vue-router";
import {showOrOpenTab} from "../../../assets/zyneon/scripts/tabs";
import {refreshInstances, useInstances, type LocalInstance} from "../../../assets/zyneon/scripts/instances";
import {checkPack, packInfo, setPackUpdateMode, updatePack, type PackLink, type PackUpdateMode} from "../../../assets/zyneon/scripts/packs";
import {resourcePath, SEARCH_SOURCES, type SearchSource, type SourceId} from "../../../assets/zyneon/scripts/search";

const props = defineProps<{
  /** The id of the instance. */
  instance: string;
}>();

const {t, d} = useI18n();
const {instances} = useInstances();
const router = useRouter();

/** The modes in the order they are offered. */
const MODES: PackUpdateMode[] = ["start", "ask", "background"];

/** What the instance was installed from, `null` if it isn't linked or while it loads. */
const link = ref<PackLink | null>(null);
/** `true` while the platform is asked. */
const checking = ref(false);
/** `true` while the update runs. */
const updating = ref(false);
/** `true` while the change to a newer Minecraft version is asked for. */
const confirmUpgrade = ref(false);
/** The outcome of the last action, `null` before one. */
const message = ref<{ text: string; error: boolean } | null>(null);

/** @returns the instance */
const selected = computed<LocalInstance | undefined>(() => instances.value.find((entry: LocalInstance) => entry.id === props.instance));

/** @returns the platform of the pack */
const source = computed<SearchSource | undefined>(() => SEARCH_SOURCES.find((entry: SearchSource) => entry.id === link.value?.source));

/** Loads the link and checks quietly for updates. */
/** Opens the page of the pack in the app. */
const showPage = (): void => {
  if (!link.value) return;
  const sources = [{id: link.value.source as SourceId, projectId: link.value.projectId, url: link.value.url ?? ""}];
  void router.push(showOrOpenTab(resourcePath(sources, {kind: "modpack"})).path);
};

const load = async (): Promise<void> => {
  message.value = null;
  try {
    link.value = await packInfo(props.instance);
    if (link.value) link.value = await checkPack(props.instance) ?? link.value;
  } catch {
    link.value = link.value ?? null;
  }
};

/** Asks the platform for a newer version. */
const check = async (): Promise<void> => {
  checking.value = true;
  message.value = null;
  try {
    link.value = await checkPack(props.instance, true);
    if (!link.value?.update && !link.value?.upgrade) message.value = {text: t("pages.library.instance.pack.upToDate"), error: false};
  } catch {
    message.value = {text: t("pages.library.instance.pack.checkError"), error: true};
  } finally {
    checking.value = false;
  }
};

/**
 * Installs the found update, or the version for a newer Minecraft version.
 *
 * @param versionId the version, the found update without it
 */
const update = async (versionId?: string): Promise<void> => {
  confirmUpgrade.value = false;
  updating.value = true;
  message.value = null;
  try {
    const result = await updatePack(props.instance, versionId);
    message.value = {text: result.blocked.length > 0 ? t("pages.library.instance.danger.repairedBlocked", result.blocked.length) : t("pages.library.instance.pack.updated"), error: false};
    await refreshInstances();
    link.value = await packInfo(props.instance);
  } catch (reason) {
    const running: boolean = reason instanceof IpcError && reason.status === 409;
    message.value = {text: t(running ? "pages.library.instance.danger.repairBusy" : "pages.library.instance.pack.updateError"), error: true};
  } finally {
    updating.value = false;
  }
};

/**
 * @param mode how new versions are installed
 */
const setMode = async (mode: PackUpdateMode): Promise<void> => {
  try {
    link.value = await setPackUpdateMode(props.instance, mode);
  } catch {
    message.value = {text: t("pages.library.instance.content.actionError"), error: true};
  }
};

watch(() => props.instance, () => {
  link.value = null;
  void load();
}, {immediate: true});
</script>

<template>
  <Card v-if="link" border-override="none" background-override="var(--zyn-ov-brighter-100)">
    <div class="flex flex-col gap-2 p-4">
      <div class="flex gap-4 items-center">
        <i class="bi bi-box-seam flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
        <span class="font-bold grow">{{ t('pages.library.instance.pack.title') }}</span>
      </div>
      <div class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-3">
        <span class="flex items-center gap-2 min-w-0"><span v-if="source" class="pack-badge" :style="{'--badge-color': source.color, '--badge-text': source.textColor}">{{ source.name }}</span><span class="truncate">{{ link.title }}</span><span class="text-xs opacity-50 truncate">{{ link.versionNumber }}</span></span>
        <button type="button" class="zyn-btn compact transparent shrink-0" v-tooltip="t('pages.library.instance.pack.showPage')" @click="showPage()"><i class="bi bi-box-arrow-up-right"></i></button>
      </div>
      <div class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-3">
        <span class="flex flex-col min-w-0">
          <span v-if="link.update">{{ t('pages.library.instance.pack.available', {version: link.update.versionNumber}) }}</span>
          <span v-else>{{ t('pages.library.instance.pack.current') }}</span>
          <span v-if="link.update" class="text-xs opacity-50">{{ t('pages.library.instance.pack.checked', {date: d(new Date(link.update.checked), {dateStyle: 'medium', timeStyle: 'short'})}) }}</span>
        </span>
        <span class="flex gap-1 shrink-0">
          <button type="button" class="zyn-btn compact darker" :disabled="checking || updating" v-tooltip="t('pages.library.instance.pack.check')" @click="check"><i class="bi" :class="checking ? 'bi-arrow-repeat pack-spin' : 'bi-cloud-arrow-down'"></i></button>
          <button v-if="link.update" type="button" class="zyn-btn compact accent" :disabled="updating" @click="update()"><i class="bi" :class="updating ? 'bi-arrow-repeat pack-spin' : 'bi-arrow-up-circle'"></i>{{ t('pages.library.instance.pack.updateNow') }}</button>
        </span>
      </div>
      <div v-if="link.upgrade" class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-3">
        <span class="flex flex-col min-w-0"><span>{{ t('pages.library.instance.pack.upgrade', {minecraft: link.upgrade.minecraftVersion, version: link.upgrade.versionNumber}) }}</span><span class="text-xs opacity-50">{{ t('pages.library.instance.pack.upgradeHint', {minecraft: selected?.minecraftVersion ?? ''}) }}</span></span>
        <button type="button" class="zyn-btn compact darker shrink-0" :disabled="updating" @click="confirmUpgrade = true"><i class="bi bi-arrow-up-right-circle"></i>{{ t('pages.library.instance.pack.upgradeNow') }}</button>
      </div>
      <label class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-3">
        <span class="flex flex-col min-w-0"><span>{{ t('pages.library.instance.pack.mode') }}</span><span class="text-xs opacity-50">{{ selected?.autoUpdate === false ? t('pages.library.instance.pack.autoUpdateOff') : t('pages.library.instance.pack.modeHint') }}</span></span>
        <select class="zyn-select pack-select" :value="link.updateMode ?? 'start'" @change="setMode(($event.target as HTMLSelectElement).value as PackUpdateMode)"><option v-for="mode in MODES" :key="mode" :value="mode">{{ t('pages.library.instance.pack.modes.' + mode) }}</option></select>
      </label>
      <p v-if="message" class="text-sm px-1" :class="message.error ? 'zyn-text-danger-alt' : 'opacity-70'" role="status">{{ message.text }}</p>
    </div>
    <ModalDialog v-if="confirmUpgrade && link.upgrade" icon="bi bi-arrow-up-right-circle" :title="t('pages.library.instance.pack.upgradeTitle')" width="min(30rem, 92vw)" :draggable="false" close-on-backdrop fixed @close="confirmUpgrade = false">
      <p class="py-2">{{ t('pages.library.instance.pack.upgradeMessage', {name: link.title, version: link.upgrade.versionNumber, minecraft: link.upgrade.minecraftVersion, current: selected?.minecraftVersion ?? ''}) }}</p>
      <template #footer>
        <div class="flex justify-end gap-2 w-full">
          <button type="button" class="zyn-btn compact darker" @click="confirmUpgrade = false">{{ t('pages.library.instance.pack.upgradeCancel') }}</button>
          <button type="button" class="zyn-btn compact accent" @click="update(link.upgrade.versionId)"><i class="bi bi-arrow-up-right-circle"></i>{{ t('pages.library.instance.pack.upgradeNow') }}</button>
        </div>
      </template>
    </ModalDialog>
  </Card>
</template>

<style scoped>
.pack-badge {
  flex: 0 0 auto;
  padding: 0 0.45rem;
  border-radius: 999px;
  background: var(--badge-color);
  color: var(--badge-text);
  font-size: 0.65rem;
  font-weight: 600;
  line-height: 1.15rem;
}

.pack-select {
  width: auto;
  min-width: 12rem;
}

.pack-spin {
  display: inline-block;
  animation: pack-spin 1s linear infinite;
}

@keyframes pack-spin {
  to {
    transform: rotate(360deg);
  }
}
</style>

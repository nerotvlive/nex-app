<script setup lang="ts">
import {computed, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import ModalDialog from "../../desktopelements/ModalDialog.vue";
import {contentVersions, type ContentCounterpart, type ContentFile, type ContentFileKind, type ContentVersion} from "../../../../assets/zyneon/scripts/content";

const props = defineProps<{
  /** The id of the instance. */
  instance: string;
  /** The kind of the file. */
  kind: ContentFileKind;
  /** The recognised file whose versions are shown. */
  file: ContentFile;
  /** A project on another platform to show the versions of instead, `null` for the one of the file. */
  project?: ContentCounterpart | null;
}>();

const emit = defineEmits<{
  /** The dialog was closed. */
  close: [];
  /** A version was chosen. */
  choose: [versionId: string];
}>();

const {t, d} = useI18n();

/** `true` to show every version, not only those that fit the instance. */
const all = ref(false);
/** The versions, `null` while they load. */
const versions = ref<ContentVersion[] | null>(null);
/** `true` if loading failed. */
const failed = ref(false);
/** Counts the loads, so a late answer is dropped. */
let round = 0;

/** @returns the version the file is now */
const current = computed<string | null>(() => props.project ? null : props.file.match?.versionId ?? null);

/** Loads the versions. */
const load = async (): Promise<void> => {
  const mine: number = ++round;
  versions.value = null;
  failed.value = false;
  try {
    const loaded: ContentVersion[] = await contentVersions(props.instance, props.kind, props.file.file, all.value, props.project ?? null);
    if (mine === round) versions.value = loaded;
  } catch {
    if (mine === round) failed.value = true;
  }
};

/**
 * @param date an ISO date
 * @returns the date in the language of the app
 */
const formatDate = (date: string): string => {
  const parsed = new Date(date);
  if (Number.isNaN(parsed.getTime())) return "";
  return d(parsed, {year: "numeric", month: "short", day: "numeric"});
};

/**
 * @param list Minecraft versions
 * @returns the first three and how many more there are
 */
const summary = (list: string[]): string => list.length > 3 ? `${list.slice(0, 3).join(", ")} +${list.length - 3}` : list.join(", ");

watch(all, () => void load(), {immediate: true});
</script>

<template>
  <ModalDialog icon="bi bi-clock-history" :title="project ? t('pages.library.instance.content.versionsOn', {name: project.title, source: project.source === 'modrinth' ? 'Modrinth' : 'CurseForge'}) : t('pages.library.instance.content.versionsTitle', {name: file.name})" width="min(44rem, 92vw)" max-height="80vh" :draggable="false" close-on-backdrop fixed @close="emit('close')">
    <div class="flex flex-col gap-2 py-2">
      <label class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-2"><span>{{ t('pages.library.instance.content.allVersions') }}</span><input v-model="all" type="checkbox" class="zyn-switch"></label>
      <div v-if="failed" class="flex flex-col items-start gap-2">
        <p class="text-sm zyn-text-danger-alt">{{ t('pages.library.instance.content.offline') }}</p>
        <button type="button" class="zyn-btn compact darker" @click="load"><i class="bi bi-arrow-clockwise"></i>{{ t('pages.library.instance.content.retry') }}</button>
      </div>
      <div v-else-if="!versions" class="flex justify-center p-6 opacity-50"><i class="bi bi-arrow-repeat version-spin text-xl"></i></div>
      <p v-else-if="versions.length === 0" class="text-sm opacity-50 p-2">{{ t('pages.library.instance.content.noVersions') }}</p>
      <div v-for="version in versions ?? []" :key="version.id" class="version-row zyn-ov-darker-200 zyn-br-md">
        <span class="version-type" :class="version.type" v-tooltip="t('pages.library.instance.content.types.' + version.type)">{{ t('pages.library.instance.content.types.' + version.type).charAt(0) }}</span>
        <div class="flex flex-col min-w-0 grow">
          <strong class="version-name">{{ version.name || version.number }}</strong>
          <span class="version-meta">{{ [version.number !== version.name ? version.number : '', summary(version.gameVersions), version.loaders.join(', '), formatDate(version.date)].filter(value => value).join(' · ') }}</span>
        </div>
        <span v-if="version.id === current" class="text-xs opacity-60 px-2">{{ t('pages.library.instance.content.current') }}</span>
        <button v-else type="button" class="zyn-btn compact darker" :disabled="!version.available" v-tooltip="version.available ? null : t('pages.library.instance.content.notDownloadable')" @click="emit('choose', version.id)"><i class="bi bi-download"></i>{{ t('pages.library.instance.content.install') }}</button>
      </div>
    </div>
  </ModalDialog>
</template>

<style scoped>
.version-row {
  display: flex;
  align-items: center;
  gap: 0.75rem;
  padding: 0.4rem 0.6rem;
  font-size: 0.85rem;
}

.version-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.version-meta {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 0.75rem;
  opacity: 0.6;
}

.version-type {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 1.25rem;
  height: 1.25rem;
  border-radius: var(--zyn-br-xs, 0.375rem);
  background: #1bab4f;
  color: #fff;
  font-size: 0.7rem;
  font-weight: 700;
}

.version-type.beta {
  background: #c98a11;
}

.version-type.alpha {
  background: #c9372c;
}

.version-spin {
  display: inline-block;
  animation: version-spin 1s linear infinite;
}

@keyframes version-spin {
  to {
    transform: rotate(360deg);
  }
}
</style>

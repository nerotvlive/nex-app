<script setup lang="ts">
import {computed, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import {openExternal} from "../../../assets/zyneon/scripts/shared";
import {openDownloadsFolder, packInfo, resolveBlockedFiles, type BlockedFile} from "../../../assets/zyneon/scripts/packs";

const props = defineProps<{
  /** The id of the instance. */
  instance: string;
  /** The folder in the game directory whose files are shown, for example `mods`. */
  folder: string;
}>();

const emit = defineEmits<{
  /** Files were taken over from the downloads folder. */
  resolved: [];
}>();

const {t} = useI18n();

/** The files of the pack the user still has to download by hand. */
const blocked = ref<BlockedFile[]>([]);
/** `true` while the list is unfolded. */
const open = ref(false);
/** `true` while the downloads folder is checked. */
const checking = ref(false);
/** The result of the last check, empty before one. */
const result = ref("");

/** @returns the files that belong into the folder */
const shown = computed<BlockedFile[]>(() => blocked.value.filter((file: BlockedFile) => file.target.startsWith(`${props.folder}/`)));

/** Loads the files that are still missing. */
const load = async (): Promise<void> => {
  try {
    blocked.value = (await packInfo(props.instance))?.blocked ?? [];
  } catch {
    blocked.value = [];
  }
};

/** Takes over the files the user downloaded by hand. */
const takeOver = async (): Promise<void> => {
  checking.value = true;
  const before: number = blocked.value.length;
  try {
    blocked.value = (await resolveBlockedFiles(props.instance)).remaining;
    result.value = t("install.tookOver", before - blocked.value.length);
    if (blocked.value.length < before) {
      emit("resolved");
    }
  } catch {
    result.value = t("install.failed");
  } finally {
    checking.value = false;
  }
};

watch(() => props.instance, () => void load(), {immediate: true});

defineExpose({load});
</script>

<template>
  <div v-if="shown.length > 0" class="blocked-banner zyn-br-md p-2 flex flex-col gap-2">
    <div class="flex items-center gap-2 flex-wrap">
      <i class="bi bi-exclamation-triangle"></i>
      <span class="grow text-sm">{{ t('install.blockedBanner', shown.length) }}</span>
      <button type="button" class="zyn-btn compact darker" @click="open = !open"><i class="bi" :class="open ? 'bi-chevron-up' : 'bi-chevron-down'"></i>{{ t('install.showFiles') }}</button>
      <button type="button" class="zyn-btn compact darker" @click="openDownloadsFolder()"><i class="bi bi-folder2-open"></i>{{ t('install.openDownloads') }}</button>
      <button type="button" class="zyn-btn compact darker" :disabled="checking" @click="takeOver"><i class="bi" :class="checking ? 'bi-arrow-repeat blocked-spin' : 'bi-arrow-down-circle'"></i>{{ t('install.takeOver') }}</button>
    </div>
    <p v-if="result" class="text-xs opacity-70" role="status">{{ result }}</p>
    <div v-if="open" class="flex flex-col gap-1">
      <div v-for="file in shown" :key="file.target" class="zyn-ov-darker-200 zyn-br-md p-1 px-2 flex justify-between items-center gap-2 text-sm">
        <span class="flex flex-col min-w-0"><strong class="truncate">{{ file.projectName }}</strong><span class="text-xs opacity-50 truncate">{{ file.fileName }}</span></span>
        <button v-if="file.url" type="button" class="zyn-btn compact darker" @click="openExternal(file.url)"><i class="bi bi-box-arrow-up-right"></i>{{ t('install.download') }}</button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.blocked-banner {
  border: 1px solid rgba(234, 179, 8, 0.45);
  background: rgba(234, 179, 8, 0.1);
}

.blocked-spin {
  display: inline-block;
  animation: blocked-spin 1s linear infinite;
}

@keyframes blocked-spin {
  to {
    transform: rotate(360deg);
  }
}
</style>

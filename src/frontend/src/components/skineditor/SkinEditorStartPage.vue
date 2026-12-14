<script setup lang="ts">
import {computed, onMounted, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import type {RecentSkin, SkinEditor, SkinFormat, SkinModel} from "../../assets/zyneon/scripts/skineditor";
import {forgetRecentSkin, hasRecentSkins, listRecentSkins, skinEditorSettings, skinHeight, skinWidth} from "../../assets/zyneon/scripts/skineditor";
import {getLogger} from "../../assets/zyneon/scripts/logger.ts";
import SkinEditorStartHero from "./SkinEditorStartHero.vue";
import {isApp} from "../../assets/zyneon/scripts";

const props = defineProps<{
  /** The editor in which skins are created and opened. */
  editor: SkinEditor
}>();
const emit = defineEmits<{
  (event: 'new'): void,
  (event: 'open'): void
}>();
const {t, locale} = useI18n();

/** A skin type that can be created with one click. */
interface Preset {
  id: string;
  icon: string;
  format: SkinFormat;
  model: SkinModel;
  scale: number;
}

const presets: Preset[] = [
  {id: 'classic', icon: 'icon-user', format: 'modern', model: 'classic', scale: 1},
  {id: 'slim', icon: 'icon-user-round', format: 'modern', model: 'slim', scale: 1},
  {id: 'classicHd', icon: 'icon-sparkles', format: 'modern', model: 'classic', scale: 4},
  {id: 'slimHd', icon: 'icon-sparkles', format: 'modern', model: 'slim', scale: 4},
  {id: 'legacy', icon: 'icon-history', format: 'legacy', model: 'classic', scale: 1}
];

/** The options of the last created skin as extra card, only if they differ from every preset. */
const lastPreset = computed<Preset | null>(() => {
  const last = skinEditorSettings.lastNew;
  if (!last) {
    return null;
  }
  const known = presets.some(preset => preset.format === last.format && preset.model === last.model && preset.scale === last.scale);
  return known ? null : {id: 'last', icon: 'icon-rotate-ccw', format: last.format, model: last.model, scale: last.scale};
});

const sizeOf = (preset: Preset): string => skinWidth(preset.scale) + '×' + skinHeight(preset.format, preset.scale);

const create = (preset: Preset) => {
  props.editor.newDocument(preset.format, preset.model, preset.scale, '', skinEditorSettings.defaultStorage);
};

const recentAvailable = isApp && hasRecentSkins();
const recent = ref<RecentSkin[]>([]);

const loadRecent = async () => {
  if (!recentAvailable) {
    return;
  }
  try {
    recent.value = await listRecentSkins();
  } catch (error) {
    getLogger('SkinEditor').warn('Could not list the recent skins', error);
  }
};

const openRecent = async (entry: RecentSkin) => {
  if (!entry.exists) {
    return;
  }
  await props.editor.openRecent(entry.path);
};

const removeRecent = async (entry: RecentSkin) => {
  await forgetRecentSkin(entry.path);
  await loadRecent();
};

const clearRecent = async () => {
  await forgetRecentSkin(null);
  await loadRecent();
};

const folderOf = (path: string): string => {
  const parts = path.split(/[\\/]/);
  return parts.length > 1 ? parts[parts.length - 2]! : '';
};

const dateOf = (time: number): string => time > 0 ? new Date(time).toLocaleDateString(locale.value) : '';

onMounted(loadRecent);
watch(() => props.editor.home, home => {
  if (home) {
    void loadRecent();
  }
});
</script>

<template>
  <div class="skin-editor-start-frame">
    <SkinEditorStartHero/>
    <div class="skin-editor-start flex flex-col min-h-0 h-full overflow-y-auto p-8 gap-8">
      <div class="flex flex-col gap-1">
        <h1 class="text-2xl font-bold">{{ t('pages.skineditor.start.title') }}</h1>
        <p class="opacity-70">{{ t('pages.skineditor.start.subtitle') }}</p>
      </div>

      <div class="flex gap-3">
        <button class="zyn-btn accent" @click="emit('new')">
          <i class="icon-file-plus"></i>
          <span>{{ t('pages.skineditor.start.new') }}</span>
        </button>
        <button class="zyn-btn darker" @click="emit('open')">
          <i class="icon-folder-open"></i>
          <span>{{ t('pages.skineditor.start.open') }}</span>
        </button>
      </div>

      <div class="flex flex-col gap-3">
        <span class="zyn-subtitle">{{ t('pages.skineditor.start.presets') }}</span>
        <div class="flex flex-wrap gap-3">
          <button v-for="preset in lastPreset ? [lastPreset, ...presets] : presets" :key="preset.id" class="skin-editor-start-card zyn-btn darker flex flex-col items-start gap-1 p-4" @click="create(preset)">
            <i :class="preset.icon" class="text-xl"></i>
            <strong class="truncate w-full">{{ t('pages.skineditor.start.preset.' + preset.id) }}</strong>
            <span class="text-xs opacity-60 truncate w-full">{{ sizeOf(preset) }}<template v-if="preset.id === 'last'"> · {{ t('pages.skineditor.model.' + preset.model) }}</template></span>
          </button>
        </div>
      </div>

      <div v-if="!isApp" class="flex flex-col gap-3">
        <span class="zyn-subtitle">{{ t('pages.skineditor.start.recent') }}</span>
        <p class="text-sm opacity-70">{{ t('pages.skineditor.start.appOnly') }}</p>
        <router-link to="/download" class="zyn-btn compact accent max-w-fit">
          <i class="icon-download max-w-fit"></i>
          <span class="max-w-fit">{{ t('menu.download') }}</span>
        </router-link>
      </div>
      <div v-else-if="recentAvailable" class="flex flex-col gap-3">
        <div class="flex items-center gap-3">
          <span class="zyn-subtitle grow">{{ t('pages.skineditor.start.recent') }}</span>
          <button v-if="recent.length" class="zyn-btn compact transparent" @click="clearRecent">
            <i class="icon-trash-2"></i>
            <span>{{ t('pages.skineditor.start.clearRecent') }}</span>
          </button>
        </div>
        <p v-if="!recent.length" class="text-sm opacity-60">{{ t('pages.skineditor.start.noRecent') }}</p>
        <div v-else class="skin-editor-start-recent">
          <div v-for="entry in recent" :key="entry.path" class="skin-editor-start-item" :class="{'missing': !entry.exists}" v-tooltip="entry.exists ? entry.path : t('pages.skineditor.start.missing')" @click="openRecent(entry)">
            <img v-if="entry.thumbnail" :src="entry.thumbnail" alt="">
            <i v-else class="icon-shirt text-4xl opacity-50" style="height: 6rem; display: flex; align-items: center;"></i>
            <strong class="text-sm truncate w-full">{{ entry.name.replace(/\.(nexskin|png)$/i, '') }}</strong>
            <span class="text-xs opacity-60 truncate w-full">{{ folderOf(entry.path) }}<template v-if="dateOf(entry.time)"> · {{ dateOf(entry.time) }}</template></span>
            <button class="skin-editor-start-remove zyn-icon-btn small" v-tooltip="t('pages.skineditor.start.removeRecent')" @click.stop="removeRecent(entry)">
              <i class="icon-x"></i>
            </button>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.skin-editor-start-card {
  width: 11rem;
  height: auto;
  text-align: left;
}
</style>

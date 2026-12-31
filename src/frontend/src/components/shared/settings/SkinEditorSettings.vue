<script setup lang="ts">
import {computed, onMounted, ref} from "vue";
import {useI18n} from "vue-i18n";
import {isApp, ZyneonSettings} from "../../../assets/zyneon/scripts";
import {ipcInvoke} from "../../../assets/zyneon/scripts/api";
import {
  describeWebgl,
  isSkinEditorSettingChanged,
  MAX_SKIN_SCALE,
  resetSkinEditorSettings,
  SKIN_EDITOR_SETTING_GROUPS,
  type SkinEditorSettings,
  skinEditorSettings,
  skinHeight,
  skinWidth
} from "../../../assets/zyneon/scripts/skineditor";
import Card from "../desktopelements/Card.vue";
import SettingResetButton from "./SettingResetButton.vue";

const {t} = useI18n();

/** A choice of a select row. */
interface Choice {
  value: string | number;
  label: string;
}

/** One preference in a card: a switch, a switch that follows the app until it is changed, a select or a number field. */
type Row =
    | { key: keyof SkinEditorSettings, kind: 'switch' }
    | { key: 'renderEffects', kind: 'app' }
    | { key: keyof SkinEditorSettings, kind: 'select', choices: Choice[] }
    | { key: keyof SkinEditorSettings, kind: 'number', min: number, max: number };

/** A card of the settings with the preferences of one group. */
interface Section {
  id: keyof typeof SKIN_EDITOR_SETTING_GROUPS;
  icon: string;
  rows: Row[];
}

const sizeLabel = (scale: number): string => skinWidth(scale) + '×' + skinHeight(skinEditorSettings.defaultFormat, scale);

const sections = computed<Section[]>(() => [
  {
    id: 'library', icon: 'icon-person', rows: [
      {key: 'libraryPose', kind: 'select', choices: [
        {value: 'stand', label: t('pages.settings.skineditor.libraryPose.stand')},
        {value: 'idle', label: t('pages.settings.skineditor.libraryPose.idle')},
        {value: 'walk', label: t('pages.settings.skineditor.libraryPose.walk')}
      ]},
      {key: 'libraryGestures', kind: 'switch'}
    ]
  },
  {
    id: 'tools', icon: 'icon-pencil', rows: [
      {key: 'returnFromPicker', kind: 'switch'},
      {key: 'middleClickFills', kind: 'switch'},
      {key: 'historySteps', kind: 'number', min: 10, max: 5000}
    ]
  },
  {
    id: 'view', icon: 'icon-eye', rows: [
      {key: 'grid2d', kind: 'switch'},
      {key: 'grid3dBase', kind: 'switch'},
      {key: 'grid3dOverlay', kind: 'switch'},
      {key: 'shading', kind: 'switch'},
      {key: 'renderEffects', kind: 'app'}
    ]
  },
  {
    id: 'project', icon: 'icon-file-plus', rows: [
      {key: 'autosaveDrafts', kind: 'switch'},
      {key: 'defaultFormat', kind: 'select', choices: [
        {value: 'modern', label: '64×64 (1.8+)'},
        {value: 'legacy', label: '64×32 (' + t('pages.skineditor.convert.legacy') + ')'}
      ]},
      {key: 'defaultModel', kind: 'select', choices: [
        {value: 'classic', label: t('pages.skineditor.model.classic')},
        {value: 'slim', label: t('pages.skineditor.model.slim')}
      ]},
      {key: 'defaultScale', kind: 'select', choices: Array.from({length: MAX_SKIN_SCALE}, (_, index) => ({value: index + 1, label: sizeLabel(index + 1)}))},
      ...(isApp ? [{key: 'defaultStorage', kind: 'select', choices: [
        {value: 'nex', label: t('pages.skineditor.storage.nex')},
        {value: 'custom', label: t('pages.skineditor.storage.custom')}
      ]} as Row] : [])
    ]
  },
  {
    id: 'performance', icon: 'icon-gauge', rows: [
      {key: 'enable3d', kind: 'switch'},
      {key: 'gpuPreference', kind: 'select', choices: [
        {value: 'default', label: t('pages.settings.skineditor.gpuPreference.default')},
        {value: 'high-performance', label: t('pages.settings.skineditor.gpuPreference.highPerformance')},
        {value: 'low-power', label: t('pages.settings.skineditor.gpuPreference.lowPower')}
      ]},
      {key: 'antialias', kind: 'switch'},
      {key: 'renderScale', kind: 'select', choices: [
        {value: 0, label: t('pages.settings.skineditor.renderScale.auto')},
        {value: 1, label: '100 %'},
        {value: 1.5, label: '150 %'},
        {value: 2, label: '200 %'}
      ]},
      {key: 'layerThumbnails', kind: 'switch'}
    ]
  }
]);

const values = skinEditorSettings as unknown as Record<string, unknown>;

const setValue = (key: keyof SkinEditorSettings, value: unknown) => {
  values[key] = value;
};

const setNumber = (key: keyof SkinEditorSettings, raw: string, min: number, max: number) => {
  const number = Number(raw);
  if (!Number.isFinite(number)) {
    return;
  }
  setValue(key, Math.max(min, Math.min(max, Math.round(number))));
};

/** @returns whether the editor shows render effects, its own choice or the one of the app */
const editorRenderEffects = computed<boolean>(() => skinEditorSettings.renderEffects ?? ZyneonSettings.appearance.renderEffects);

/**
 * Sets the render effects of the editor. The same value as the app counts as following the app again.
 *
 * @param on `true` to show the render effects in the editor
 */
const setRenderEffects = (on: boolean) => {
  skinEditorSettings.renderEffects = on === ZyneonSettings.appearance.renderEffects ? null : on;
};

const selectValue = (row: Row, raw: string): string | number => {
  if (row.kind !== 'select') {
    return raw;
  }
  const match = row.choices.find(choice => String(choice.value) === raw);
  return match ? match.value : raw;
};

const webgl = describeWebgl();

// the backend keeps this choice in its settings, it counts from the next time the skin editor window opens
const windowBridge = window as unknown as {
  getRememberSkinEditorWindow?: () => Promise<unknown>;
  setRememberSkinEditorWindow?: (remember: boolean) => Promise<unknown>;
};
const canRememberWindow = ref(false);
const rememberWindow = ref(true);

const setRememberWindow = (remember: boolean) => {
  rememberWindow.value = remember;
  void windowBridge.setRememberSkinEditorWindow?.(remember);
};

/** Which shortcuts of the skin editor exist, as the backend reports them. */
interface ShortcutStatus {
  supported: boolean;
  system: string;
  startMenu: boolean;
  desktop: boolean;
}

/** Where a shortcut is placed. */
type ShortcutPlace = 'startMenu' | 'desktop';

const SHORTCUT_PLACES: ShortcutPlace[] = ['startMenu', 'desktop'];

const shortcuts = ref<ShortcutStatus | null>(null);
const shortcutBusy = ref<ShortcutPlace | null>(null);
const shortcutError = ref(false);

const shortcutTitle = (place: ShortcutPlace): string => {
  if (place === 'desktop') {
    return t('pages.settings.skineditor.shortcuts.desktop');
  }
  const system = shortcuts.value?.system;
  return t('pages.settings.skineditor.shortcuts.startMenu.' + (system === 'macos' || system === 'linux' ? system : 'windows'));
};

const changeShortcut = async (place: ShortcutPlace, create: boolean) => {
  shortcutBusy.value = place;
  shortcutError.value = false;
  try {
    shortcuts.value = await ipcInvoke<ShortcutStatus>(create ? 'shortcuts.create' : 'shortcuts.remove', {place});
  } catch {
    shortcutError.value = true;
  } finally {
    shortcutBusy.value = null;
  }
};

onMounted(async () => {
  if (typeof windowBridge.getRememberSkinEditorWindow === "function") {
    try {
      rememberWindow.value = await windowBridge.getRememberSkinEditorWindow() === true;
      canRememberWindow.value = true;
    } catch {
      canRememberWindow.value = false;
    }
  }
  if (isApp) {
    try {
      shortcuts.value = await ipcInvoke<ShortcutStatus>('shortcuts.status');
    } catch {
      shortcuts.value = null;
    }
  }
});
</script>

<template>
  <div class="p-4 flex flex-col gap-4 w-full">
    <Card v-if="canRememberWindow || shortcuts" border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i class="icon-app-window flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.settings.skineditor.window.title') }}</span>
        </div>
        <div class="flex flex-col px-2 text-sm">
          <div v-if="canRememberWindow" class="flex justify-between py-2 gap-4">
            <p>
              <span class="text-base">{{ t('pages.settings.skineditor.rememberWindow.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.settings.skineditor.rememberWindow.description') }}</span>
            </p>
            <div class="flex items-center justify-center shrink-0">
              <input type="checkbox" class="zyn-switch" :checked="rememberWindow" @change="setRememberWindow(($event.target as HTMLInputElement).checked)">
            </div>
          </div>
          <template v-if="shortcuts">
            <div v-if="!shortcuts.supported" class="flex justify-between py-2 gap-4" :class="{'border-t': canRememberWindow}">
              <p>
                <span class="text-base">{{ t('pages.settings.skineditor.shortcuts.title') }}</span><br>
                <span class="opacity-50">{{ t('pages.settings.skineditor.shortcuts.unsupported') }}</span>
              </p>
            </div>
            <template v-else>
              <div v-for="(place, index) in SHORTCUT_PLACES" :key="place" class="flex justify-between py-2 gap-4" :class="{'border-t': canRememberWindow || index > 0}">
                <p>
                  <span class="text-base">{{ shortcutTitle(place) }}</span><br>
                  <span class="opacity-50">{{ t(shortcuts[place] ? 'pages.settings.skineditor.shortcuts.exists' : 'pages.settings.skineditor.shortcuts.missing') }}</span>
                </p>
                <div class="flex items-center justify-center gap-2 shrink-0">
                  <button v-if="shortcuts[place]" class="zyn-btn compact transparent" :disabled="shortcutBusy !== null" @click="changeShortcut(place, false)">
                    <i class="icon-trash-2"></i>
                    <span>{{ t('pages.settings.skineditor.shortcuts.remove') }}</span>
                  </button>
                  <button class="zyn-btn compact" :disabled="shortcutBusy !== null" @click="changeShortcut(place, true)">
                    <i :class="shortcuts[place] ? 'icon-refresh-cw' : 'icon-plus'"></i>
                    <span>{{ t(shortcuts[place] ? 'pages.settings.skineditor.shortcuts.recreate' : 'pages.settings.skineditor.shortcuts.create') }}</span>
                  </button>
                </div>
              </div>
              <p v-if="shortcutError" class="py-2 zyn-text-danger">{{ t('pages.settings.skineditor.shortcuts.failed') }}</p>
            </template>
          </template>
        </div>
      </div>
    </Card>
    <Card v-for="section in sections" :key="section.id" border-override="none" background-override="var(--zyn-ov-brighter-100)">
      <div class="flex flex-col gap-2 p-4">
        <div class="flex gap-4 items-center">
          <i :class="section.icon" class="flex justify-center items-center zyn-br-md text-xl w-10 h-10 zyn-bg-accent-trans"></i>
          <span class="font-bold grow">{{ t('pages.settings.skineditor.' + section.id + '.title') }}</span>
          <button v-if="isSkinEditorSettingChanged(...SKIN_EDITOR_SETTING_GROUPS[section.id])" class="zyn-btn compact transparent" @click="resetSkinEditorSettings(...SKIN_EDITOR_SETTING_GROUPS[section.id])">
            <i class="icon-rotate-ccw"></i>
            <span>{{ t('pages.settings.appearance.reset') }}</span>
          </button>
        </div>
        <div class="flex flex-col px-2 text-sm">
          <div v-for="(row, index) in section.rows" :key="row.key" class="flex justify-between py-2 gap-4" :class="{'border-t': index > 0}">
            <p>
              <span class="text-base">{{ t('pages.settings.skineditor.' + row.key + '.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.settings.skineditor.' + row.key + '.description') }}</span>
            </p>
            <div class="flex items-center justify-center shrink-0">
              <span v-if="row.kind === 'app'" class="flex items-center gap-1"><SettingResetButton :visible="skinEditorSettings.renderEffects !== null" label="pages.settings.skineditor.renderEffects.reset" @reset="skinEditorSettings.renderEffects = null"/><input type="checkbox" class="zyn-switch" :checked="editorRenderEffects" @change="setRenderEffects(($event.target as HTMLInputElement).checked)"></span>
              <input v-else-if="row.kind === 'switch'" type="checkbox" class="zyn-switch" :checked="values[row.key] === true" @change="setValue(row.key, ($event.target as HTMLInputElement).checked)">
              <select v-else-if="row.kind === 'select'" class="zyn-select" :value="String(values[row.key])" @change="setValue(row.key, selectValue(row, ($event.target as HTMLSelectElement).value))">
                <option v-for="choice in row.choices" :key="String(choice.value)" :value="String(choice.value)">{{ choice.label }}</option>
              </select>
              <input v-else type="number" :min="row.min" :max="row.max" class="zyn-input" style="width: 6rem;" :value="values[row.key]" @change="setNumber(row.key, ($event.target as HTMLInputElement).value, row.min, row.max)">
            </div>
          </div>
          <div v-if="section.id === 'performance'" class="flex justify-between py-2 gap-4 border-t">
            <p>
              <span class="text-base">{{ t('pages.settings.skineditor.webgl.title') }}</span><br>
              <span class="opacity-50">{{ t('pages.settings.skineditor.webgl.description') }}</span>
            </p>
            <div class="flex flex-col items-end justify-center text-xs opacity-75 select-text text-right">
              <span>{{ webgl.version ?? t('pages.settings.skineditor.webgl.unavailable') }}</span>
              <span v-if="webgl.renderer">{{ webgl.renderer }}</span>
            </div>
          </div>
        </div>
      </div>
    </Card>
  </div>
</template>

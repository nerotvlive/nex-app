<script setup lang="ts">
import '../../assets/zyneon/css/skineditor.css';
import {computed, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, watch} from "vue";
import {useI18n} from "vue-i18n";
import {useOwnTabShortcuts, useTabTitle, ZyneonSettings} from "../../assets/zyneon/scripts";
import {colorAt, createSkinEditor, type ViewMode} from "../../assets/zyneon/scripts/skineditor";
import {loadDraft} from "../../assets/zyneon/scripts/skineditor/draft.ts";
import {PART_IDS} from "../../assets/zyneon/scripts/skineditor";
import {alphaOf, skinEditorSettings, toCss, toHex} from "../../assets/zyneon/scripts/skineditor";
import SkinEditorTopbar from "./SkinEditorTopbar.vue";
import SkinEditorTabs from "./SkinEditorTabs.vue";
import SkinEditorToolOptions from "./SkinEditorToolOptions.vue";
import SkinEditorToolbar from "./SkinEditorToolbar.vue";
import SkinEditorViewport3D from "./SkinEditorViewport3D.vue";
import SkinEditorViewport2D from "./SkinEditorViewport2D.vue";
import SkinEditorParts from "./SkinEditorParts.vue";
import SkinEditorColors from "./SkinEditorColors.vue";
import SkinEditorLayers from "./SkinEditorLayers.vue";
import SkinEditorConvertDialog from "./SkinEditorConvertDialog.vue";
import SkinEditorNewDialog from "./SkinEditorNewDialog.vue";
import SkinEditorProjectDialog from "./SkinEditorProjectDialog.vue";
import SkinEditorStartPage from "./SkinEditorStartPage.vue";
import SkinEditorSettings from "../shared/settings/SkinEditorSettings.vue";
import SkinEditorAdjustDialog from "./SkinEditorAdjustDialog.vue";
import SkinEditorAutoShadeDialog from "./SkinEditorAutoShadeDialog.vue";
import SkinEditorPalette from "./SkinEditorPalette.vue";
import ModalDialog from "../shared/desktopelements/ModalDialog.vue";

import {useDiscordState} from "../../assets/zyneon/scripts/discord";

withDefaults(defineProps<{
  /** Shows a back button in the top bar and emits `back`, used when the editor is embedded in the skin library. */
  back?: boolean
}>(), {back: false});
const emit = defineEmits<{ (event: 'back'): void }>();

const {t} = useI18n();

const editor = createSkinEditor();
editor.translate = (key, params) => t(key, params ?? {});

useDiscordState(() => editor.home ? null : editor.tabList.find(tab => tab.active)?.name);
useTabTitle(() => editor.home ? 'Skin Editor' : editor.tabList.find(tab => tab.active)?.name || 'Skin Editor', () => 'icon-paintbrush');
useOwnTabShortcuts(() => editor.tabs.length > 0);

/** Changes when the 3D view has to be created again, its graphics context can't change while it runs. */
const restarts = ref(0);
/** Whether the editor shows render effects: its own choice, or the one of the app while it has none. */
const renderEffects = computed(() => skinEditorSettings.renderEffects ?? ZyneonSettings.appearance.renderEffects);
const opaque = computed(() => !renderEffects.value);
const viewport3dKey = computed(() => [skinEditorSettings.gpuPreference, skinEditorSettings.antialias, skinEditorSettings.renderScale, opaque.value, restarts.value].join('|'));
const restart3d = () => {
  restarts.value++;
};

const viewKey = 'nexapp.neo.skineditor.view';
const savedView = localStorage.getItem(viewKey) as ViewMode | null;
if (savedView === '3d' || savedView === 'split' || savedView === '2d') editor.viewMode = savedView;
watch(() => editor.viewMode, view => localStorage.setItem(viewKey, view));
const keepFlatWithout3d = () => {
  if (!skinEditorSettings.enable3d && editor.viewMode !== '2d') editor.viewMode = '2d';
};
keepFlatWithout3d();
watch(() => skinEditorSettings.enable3d, keepFlatWithout3d);
watch(() => editor.viewMode, keepFlatWithout3d);

const colorKey = 'nexapp.neo.skineditor.colors';
try {
  const saved = JSON.parse(localStorage.getItem(colorKey) ?? 'null');
  const valid = (value: unknown): value is number => Number.isInteger(value) && (value as number) >= 0 && (value as number) <= 0xffffffff;
  if (valid(saved?.primary)) editor.primaryColor = saved.primary;
  if (valid(saved?.secondary)) editor.secondaryColor = saved.secondary;
  if (Array.isArray(saved?.recent)) editor.recentColors = saved.recent.filter(valid).slice(0, 16);
} catch {
  localStorage.removeItem(colorKey);
}
watch(() => [editor.primaryColor, editor.secondaryColor, editor.recentColors], () => {
  localStorage.setItem(colorKey, JSON.stringify({primary: editor.primaryColor >>> 0, secondary: editor.secondaryColor >>> 0, recent: editor.recentColors.map(color => color >>> 0)}));
});

const showHelp = ref(false);
const draftInfo = ref<{ count: number, names: string, savedAt: number } | null>(null);
const confirmState = ref<{ message: string, confirm: string, resolve: (value: boolean) => void } | null>(null);
const dropZone = ref<'layer' | 'tab' | null>(null);

const askConfirm = (message: string, confirm: string) => new Promise<boolean>(resolve => {
  confirmState.value = {message, confirm, resolve};
});

const answerConfirm = (value: boolean) => {
  confirmState.value?.resolve(value);
  confirmState.value = null;
};

const onNew = () => editor.openDialog({kind: 'new'});

const onOpen = () => editor.open();

const closeTab = async (id: string) => {
  if (editor.isTabDirty(id)) {
    const ok = await askConfirm(t('pages.skineditor.dialog.closeTab', {name: editor.tabName(id)}), t('pages.skineditor.dialog.closeConfirm'));
    if (!ok) return;
  }
  editor.closeTab(id);
};

/**
 * Asks before the embedded editor is closed (its back button, back in the history of the tab) while a skin has
 * unsaved changes, closing drops them.
 *
 * @returns `true` if the editor may close
 */
const confirmLeave = async (): Promise<boolean> => {
  const names = editor.tabList.filter(tab => tab.dirty).map(tab => tab.name);
  if (names.length === 0) return true;
  return askConfirm(t('pages.skineditor.dialog.leave', {names: names.join(', ')}), t('pages.skineditor.dialog.closeConfirm'));
};

defineExpose({confirmLeave});

const restoreDraft = async () => {
  draftInfo.value = null;
  if (await editor.restoreDraft()) editor.notify('pages.skineditor.messages.draftRestored', 'success');
};

const discardDraft = () => {
  draftInfo.value = null;
  editor.discardDraft();
};

const zoneOf = (event: DragEvent): 'layer' | 'tab' => {
  const target = event.target as HTMLElement | null;
  if (target?.closest('.skin-editor-tabs')) return 'tab';
  if (target?.closest('.skin-editor-views')) return 'layer';
  return 'tab';
};

const onDragOver = (event: DragEvent) => {
  if (!event.dataTransfer?.types.includes('Files')) return;
  event.preventDefault();
  dropZone.value = zoneOf(event);
};

const onDragLeave = (event: DragEvent) => {
  if (!(event.relatedTarget as HTMLElement | null)?.closest?.('.skin-editor')) dropZone.value = null;
};

const onDrop = async (event: DragEvent) => {
  const zone = editor.home ? 'tab' : zoneOf(event);
  dropZone.value = null;
  const files = Array.from(event.dataTransfer?.files ?? []);
  if (!files.length) return;
  event.preventDefault();
  for (const file of files) {
    try {
      const bytes = new Uint8Array(await file.arrayBuffer());
      if (zone === 'layer') await editor.importAsLayers(file.name, bytes);
      else await editor.openBytes(file.name, null, bytes);
    } catch (error) {
      editor.notify('pages.skineditor.messages.openFailed', 'error', {error: String((error as Error)?.message ?? error)});
    }
  }
};

const isTyping = (event: KeyboardEvent) => {
  const target = event.target as HTMLElement | null;
  return !!target && (target.tagName === 'INPUT' || target.tagName === 'TEXTAREA' || target.tagName === 'SELECT' || target.isContentEditable);
};

const onKeyDown = (event: KeyboardEvent) => {
  if (confirmState.value) {
    if (event.key === 'Escape') answerConfirm(false);
    if (event.key === 'Enter') answerConfirm(true);
    return;
  }
  if (editor.dialog || isTyping(event)) return;
  if (event.key === ' ') {
    editor.navigationHeld = true;
    event.preventDefault();
    return;
  }
  const ctrl = event.ctrlKey || event.metaKey;
  const key = event.key.toLowerCase();
  if (ctrl && !event.shiftKey && !event.altKey && key === 'n') {
    event.preventDefault();
    onNew();
    return;
  }
  if (ctrl && !event.shiftKey && !event.altKey && key === 'w') {
    event.preventDefault();
    if (!editor.home) void closeTab(editor.activeTabId);
    return;
  }
  if (ctrl && key === 'tab') {
    event.preventDefault();
    editor.cycleTab(event.shiftKey ? -1 : 1);
    return;
  }
  if (event.key === 'F1' || (event.key === '?' && !ctrl)) {
    event.preventDefault();
    showHelp.value = !showHelp.value;
    return;
  }
  if (editor.home) {
    if (ctrl && key === 'o') {
      event.preventDefault();
      void editor.open();
    }
    return;
  }
  if (editor.handleKey(event)) event.preventDefault();
};

const onKeyUp = (event: KeyboardEvent) => {
  if (event.key === ' ') editor.navigationHeld = false;
};

const onBlur = () => {
  editor.navigationHeld = false;
};

const hoverInfo = computed(() => {
  void editor.version;
  const hover = editor.hover;
  if (!hover) return null;
  const layout = editor.layout;
  const index = hover.y * layout.width + hover.x;
  if (index < 0 || index >= layout.width * layout.height) return null;
  const partIndex = layout.pixelPart[index] ?? -1;
  const part = hover.part ?? (partIndex >= 0 ? PART_IDS[partIndex] : undefined);
  const kind = layout.pixelKind[index] === 2 ? 'overlay' : layout.pixelKind[index] === 1 ? 'base' : null;
  const color = colorAt(editor, hover.x, hover.y);
  return {x: hover.x, y: hover.y, part, kind, color};
});

const activeLayerInfo = computed(() => {
  void editor.version;
  const layer = editor.activeLayer;
  return layer ? {name: layer.name, target: layer.target, opacity: Math.round(layer.opacity * 100)} : null;
});

const messageText = computed(() => editor.message ? t(editor.message.key, editor.message.params ?? {}) : '');

const shortcuts: { title: string, keys: [string, string][] }[] = [
  {
    title: 'pages.skineditor.help.groups.tools', keys: [
      ['B / Shift+B', 'pages.skineditor.help.keys.brush'],
      ['L', 'pages.skineditor.tools.lasso.name'],
      ['W', 'pages.skineditor.tools.wand.name'],
      ['E', 'pages.skineditor.tools.eraser.name'],
      ['G / Shift+G', 'pages.skineditor.help.keys.fillGradient'],
      ['I / Alt', 'pages.skineditor.tools.picker.name'],
      ['O', 'pages.skineditor.tools.shade.name'],
      ['M', 'pages.skineditor.tools.select.name'],
      ['V', 'pages.skineditor.tools.move.name'],
      ['U / Shift+U', 'pages.skineditor.help.keys.shapes'],
      ['H / Space', 'pages.skineditor.help.keys.navigate'],
      ['[ / ]', 'pages.skineditor.help.keys.size'],
      ['X / D', 'pages.skineditor.help.keys.colors'],
      ['Alt+S', 'pages.skineditor.help.keys.mirror']
    ]
  },
  {
    title: 'pages.skineditor.help.groups.layers', keys: [
      ['Ctrl+Click / Shift+Click', 'pages.skineditor.help.keys.multiSelect'],
      ['Ctrl+Shift+N', 'pages.skineditor.layers.add'],
      ['Ctrl+J / Ctrl+Shift+J', 'pages.skineditor.help.keys.layerVia'],
      ['Ctrl+E / Ctrl+Shift+E', 'pages.skineditor.help.keys.merge'],
      ['Ctrl+G / Ctrl+Shift+G', 'pages.skineditor.help.keys.group'],
      ['Ctrl+[ / Ctrl+]', 'pages.skineditor.help.keys.order'],
      ['Alt+[ / Alt+]', 'pages.skineditor.help.keys.selectLayer'],
      ['1 … 9 / 0', 'pages.skineditor.help.keys.opacity'],
      ['Alt+⌫ / Ctrl+⌫', 'pages.skineditor.help.keys.fill'],
      ['Ctrl+Alt+G', 'pages.skineditor.layers.clip'],
      ['Ctrl+U / Ctrl+Shift+U', 'pages.skineditor.help.keys.hue'],
      ['Ctrl+I', 'pages.skineditor.adjust.invert']
    ]
  },
  {
    title: 'pages.skineditor.help.groups.document', keys: [
      ['Ctrl+N / Ctrl+O', 'pages.skineditor.help.keys.newOpen'],
      ['Ctrl+S / Ctrl+Shift+S', 'pages.skineditor.help.keys.save'],
      ['Ctrl+P / Ctrl+Shift+Alt+W', 'pages.skineditor.menu.export'],
      ['Ctrl+W / Ctrl+Tab', 'pages.skineditor.help.keys.tabs'],
      ['Ctrl+Z / Ctrl+Shift+Z', 'pages.skineditor.help.keys.undo'],
      ['Ctrl+A / Ctrl+D', 'pages.skineditor.help.keys.select'],
      ['Ctrl+Shift+I', 'pages.skineditor.menu.invertSelection'],
      ['Shift / Alt', 'pages.skineditor.help.keys.selectModes'],
      ['Ctrl+C / X / V', 'pages.skineditor.help.keys.clipboard']
    ]
  },
  {
    title: 'pages.skineditor.help.groups.view', keys: [
      ['Tab', 'pages.skineditor.help.keys.panels'],
      ['F', 'pages.skineditor.help.keys.view'],
      ['Ctrl++ / Ctrl+- / Ctrl+0', 'pages.skineditor.help.keys.zoom'],
      ["Ctrl+' / Ctrl+H", 'pages.skineditor.help.keys.grid'],
      ['Alt+1 … 6 / Alt+0', 'pages.skineditor.help.keys.parts']
    ]
  }
];

onMounted(async () => {
  ZyneonSettings.setMenuExpanded(localStorage.getItem("nexapp.neo.settings.view.menu") === "true");
  window.addEventListener('keydown', onKeyDown);
  window.addEventListener('keyup', onKeyUp);
  window.addEventListener('blur', onBlur);
  window.nexSkinEditorFilesAvailable = () => void editor.openPendingFiles();
  const draft = await loadDraft();
  if (draft) draftInfo.value = {count: draft.tabs.length, names: draft.tabs.map(tab => tab.name).join(', '), savedAt: draft.savedAt};
  await editor.openPendingFiles();
});

onBeforeUnmount(() => {
  delete window.nexSkinEditorFilesAvailable;
  window.removeEventListener('keydown', onKeyDown);
  window.removeEventListener('keyup', onKeyUp);
  window.removeEventListener('blur', onBlur);
  editor.dispose();
});

onDeactivated(() => {
  delete window.nexSkinEditorFilesAvailable;
  window.removeEventListener('keydown', onKeyDown);
  window.removeEventListener('keyup', onKeyUp);
  window.removeEventListener('blur', onBlur);
});

onActivated(() => {
  window.addEventListener('keydown', onKeyDown);
  window.addEventListener('keyup', onKeyUp);
  window.addEventListener('blur', onBlur);
  window.nexSkinEditorFilesAvailable = () => void editor.openPendingFiles();
});
</script>

<template>
  <div class="skin-editor flex flex-col w-full h-full overflow-hidden" :class="{'panels-hidden': editor.panelsHidden, 'zyn-no-render-effects': !renderEffects, 'zyn-render-effects': renderEffects && !ZyneonSettings.appearance.renderEffects, 'se-opaque': opaque}" @dragover="onDragOver" @dragleave="onDragLeave" @drop="onDrop">
    <SkinEditorTopbar data-tauri-drag-region :editor="editor" :back="back" @back="emit('back')" @new="onNew" @open="onOpen" @help="showHelp = true"/>

    <div v-if="draftInfo" class="skin-editor-banner flex items-center gap-3 px-3 py-1.5 text-sm">
      <i class="icon-info"></i>
      <span class="grow">{{ t('pages.skineditor.draft.found', {count: draftInfo.count, names: draftInfo.names, time: new Date(draftInfo.savedAt).toLocaleString()}) }}</span>
      <button class="zyn-btn compact accent" @click="restoreDraft">{{ t('pages.skineditor.draft.restore') }}</button>
      <button class="zyn-btn compact darker" @click="discardDraft">{{ t('pages.skineditor.draft.discard') }}</button>
    </div>

    <SkinEditorToolOptions v-show="!editor.panelsHidden" :class="{'skin-editor-inert': editor.home}" :inert="editor.home" :editor="editor"/>
    <div class="flex flex-1 min-h-0">
      <SkinEditorToolbar v-show="!editor.panelsHidden" :class="{'skin-editor-inert': editor.home}" :inert="editor.home" :editor="editor"/>
      <div class="flex flex-col flex-1 min-w-0">
        <SkinEditorTabs :editor="editor" :drop-active="dropZone === 'tab'" @close="closeTab" @new="onNew"/>
        <SkinEditorStartPage v-if="editor.home" :editor="editor" @new="onNew" @open="onOpen"/>
        <div v-show="!editor.home" class="skin-editor-views flex flex-1 min-h-0" :class="['mode-' + editor.viewMode, {'drop-target': dropZone === 'layer'}]">
          <div v-if="skinEditorSettings.enable3d" v-show="editor.viewMode !== '2d'" class="skin-editor-view flex-1 min-w-0">
            <SkinEditorViewport3D :key="viewport3dKey" :editor="editor" :opaque="opaque" @restart="restart3d"/>
          </div>
          <div v-show="editor.viewMode !== '3d'" class="skin-editor-view flex-1 min-w-0">
            <SkinEditorViewport2D :editor="editor"/>
          </div>
          <div v-if="dropZone === 'layer'" class="skin-editor-drop">
            <i class="icon-layers-plus text-3xl"></i>
            <span>{{ t('pages.skineditor.document.dropLayer') }}</span>
          </div>
        </div>
      </div>
      <aside v-show="!editor.panelsHidden && !editor.home" class="skin-editor-sidebar flex flex-col overflow-y-auto">
        <SkinEditorParts :editor="editor"/>
        <SkinEditorColors :editor="editor"/>
        <SkinEditorPalette :editor="editor"/>
        <SkinEditorLayers :editor="editor" class="grow borderless"/>
      </aside>
    </div>

    <footer class="skin-editor-status flex items-center gap-4 px-3 py-1 text-xs">
      <template v-if="hoverInfo">
        <span class="font-mono">{{ hoverInfo.x }}, {{ hoverInfo.y }}</span>
        <span v-if="hoverInfo.part">{{ t('pages.skineditor.parts.' + hoverInfo.part) }}<template v-if="hoverInfo.kind"> · {{ t('pages.skineditor.layers.target.' + hoverInfo.kind) }}</template></span>
        <span class="flex items-center gap-1">
          <span class="skin-editor-status-swatch checker"><span :style="{background: toCss(hoverInfo.color)}"></span></span>
          <span class="font-mono">{{ alphaOf(hoverInfo.color) ? toHex(hoverInfo.color) : '—' }}</span>
        </span>
      </template>
      <span v-else class="opacity-60">{{ t('pages.skineditor.status.hint') }}</span>
      <div class="grow"></div>
      <span v-if="activeLayerInfo" class="opacity-80">
        {{ activeLayerInfo.name }} → {{ t('pages.skineditor.layers.target.' + activeLayerInfo.target) }} · {{ activeLayerInfo.opacity }}%
      </span>
      <span v-if="editor.mirror" class="zyn-text-accent-alt">{{ t('pages.skineditor.tools.mirror') }}</span>
    </footer>

    <transition name="zyn-fade">
      <div v-if="editor.message" class="zyn-toast" :class="editor.message.kind">{{ messageText }}</div>
    </transition>

    <ModalDialog v-if="editor.dialog?.kind === 'settings'" wide icon="icon-settings" :title="t('pages.skineditor.menu.settings')" @close="editor.dialog = null">
      <SkinEditorSettings/>
    </ModalDialog>
    <SkinEditorProjectDialog v-if="editor.dialog?.kind === 'project'" :editor="editor" @close="editor.dialog = null"/>
    <SkinEditorNewDialog v-if="editor.dialog?.kind === 'new'" :editor="editor" @close="editor.dialog = null"/>
    <SkinEditorConvertDialog v-if="editor.dialog?.kind === 'convert'" :editor="editor" @close="editor.dialog = null"/>
    <SkinEditorAdjustDialog v-if="editor.dialog?.kind === 'adjust'" :key="editor.dialog.adjustment" :editor="editor" :kind="editor.dialog.adjustment" :scope="editor.dialog.scope" :colors="editor.dialog.colors" @close="editor.dialog = null"/>
    <SkinEditorAutoShadeDialog v-if="editor.dialog?.kind === 'autoShade'" :editor="editor" @close="editor.dialog = null"/>

    <ModalDialog v-if="showHelp" wide icon="icon-info" :title="t('pages.skineditor.help.title')" @close="showHelp = false">
      <p class="text-sm opacity-80">{{ t('pages.skineditor.help.layers') }}</p>
      <p class="text-sm opacity-80">{{ t('pages.skineditor.help.mouse') }}</p>
      <div class="grid grid-cols-2 gap-x-6 gap-y-4">
        <div v-for="group in shortcuts" :key="group.title" class="flex flex-col gap-1">
          <span class="zyn-subtitle">{{ t(group.title) }}</span>
          <div class="grid grid-cols-[auto_1fr] gap-x-3 gap-y-1 text-sm">
            <template v-for="[keys, label] in group.keys" :key="keys">
              <kbd class="self-start justify-self-start">{{ keys }}</kbd>
              <span class="leading-snug">{{ t(label) }}</span>
            </template>
          </div>
        </div>
      </div>
    </ModalDialog>

    <ModalDialog v-if="confirmState" :closable="false" :close-on-backdrop="false">
      <p class="text-sm">{{ confirmState.message }}</p>
      <template #footer>
        <button class="zyn-btn compact darker" @click="answerConfirm(false)">{{ t('pages.skineditor.dialog.cancel') }}</button>
        <button class="zyn-btn compact danger" @click="answerConfirm(true)">{{ confirmState.confirm }}</button>
      </template>
    </ModalDialog>
  </div>
</template>

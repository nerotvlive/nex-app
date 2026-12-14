<script setup lang="ts">
import {computed} from "vue";
import {useI18n} from "vue-i18n";
import type {SkinEditor, ViewMode} from "../../assets/zyneon/scripts/skineditor";
import {skinEditorSettings} from "../../assets/zyneon/scripts/skineditor";
import SkinEditorMenuBar from "./SkinEditorMenuBar.vue";
import {WindowControls, ZyneonSettings} from "../../assets/zyneon/scripts";

const props = withDefaults(defineProps<{
  /** The editor whose state is shown and changed. */
  editor: SkinEditor
  /** Shows a button that emits `back`, used when the editor is embedded in the skin library. */
  back?: boolean
}>(), {back: false});
const emit = defineEmits<{
  (event: 'back'): void,
  (event: 'new'): void,
  (event: 'open'): void,
  (event: 'help'): void
}>();
const {t} = useI18n();

const views: { id: ViewMode, icon: string }[] = [
  {id: '3d', icon: 'icon-rotate-3d'},
  {id: 'split', icon: 'icon-columns-2'},
  {id: '2d', icon: 'icon-grid-3x3'}
];

const model = computed(() => {
  void props.editor.version;
  return props.editor.doc.model;
});
</script>

<template>
  <div class="skin-editor-topbar flex items-center gap-2 px-2 py-1.5">
    <button v-if="back" class="zyn-icon-btn shrink-0" type="button" v-tooltip="t('pages.skins.library.backToLibrary')" @click="emit('back')"><i class="icon-arrow-left"></i></button>
    <SkinEditorMenuBar :editor="editor" @new="emit('new')" @open="emit('open')" @help="emit('help')"/>

    <div class="grow"></div>

    <div class="zyn-segmented shrink-0" v-tooltip="t('pages.skineditor.view.modeHint')">
      <button v-for="view in views" :key="view.id" :class="{'active': editor.viewMode === view.id}" :disabled="!skinEditorSettings.enable3d && view.id !== '2d'" @click="editor.viewMode = view.id"><i :class="view.icon"></i><span class="hidden xl:inline">{{ t('pages.skineditor.view.' + view.id) }}</span></button>
    </div>

    <div class="zyn-segmented shrink-0" :class="{'skin-editor-inert': editor.home}" :inert="editor.home" v-tooltip="t('pages.skineditor.model.hint')">
      <button :class="{'active': model === 'classic'}" @click="editor.setModel('classic')">{{ t('pages.skineditor.model.classic') }}</button>
      <button :class="{'active': model === 'slim'}" @click="editor.setModel('slim')">{{ t('pages.skineditor.model.slim') }}</button>
    </div>

    <div v-if="ZyneonSettings.isSecondaryFrame" class="flex">
        <button class="w-8 h-8 flex justify-center items-center zyn-br-sm hover:bg-zinc-100/20" type="button" v-tooltip="t('titlebar.minimize')" @click="WindowControls.minimize()" id="titlebar-button-minimize"><i class="icon-minus"></i></button>
        <button class="w-8 h-8 flex justify-center items-center zyn-br-sm hover:bg-zinc-100/20" type="button" v-tooltip="t('titlebar.maximize')" @click="WindowControls.toggleMaximize()" id="titlebar-button-maximize"><i class="icon-square scale-75"></i></button>
        <button class="w-8 h-8 flex justify-center items-center zyn-br-sm hover:bg-red-600" type="button" v-tooltip="t('titlebar.close')" @click="WindowControls.close()" id="titlebar-button-close"><i class="icon-x"></i></button>
    </div>
  </div>
</template>

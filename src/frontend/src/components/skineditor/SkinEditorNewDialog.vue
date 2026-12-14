<script setup lang="ts">
import {onMounted, ref} from "vue";
import {useI18n} from "vue-i18n";
import type {SkinEditor, SkinFormat, SkinModel, SkinStorageMode} from "../../assets/zyneon/scripts/skineditor";
import {hasNativeSkinLibrary, MAX_SKIN_SCALE, skinEditorSettings, skinHeight, skinWidth} from "../../assets/zyneon/scripts/skineditor";
import ModalDialog from "../shared/desktopelements/ModalDialog.vue";

const props = defineProps<{
  /** The editor that opens the new skin. */
  editor: SkinEditor
}>();
const emit = defineEmits<{ (event: 'close'): void }>();
const {t} = useI18n();

const name = ref<string>('');
const format = ref<SkinFormat>(skinEditorSettings.defaultFormat);
const model = ref<SkinModel>(skinEditorSettings.defaultModel);
const scale = ref<number>(skinEditorSettings.defaultScale);
const storage = ref<SkinStorageMode>(skinEditorSettings.defaultStorage);
const nameInput = ref<HTMLInputElement | null>(null);
const scales = Array.from({length: MAX_SKIN_SCALE}, (_, index) => index + 1);
const hasStorageChoice = hasNativeSkinLibrary();

const sizeLabel = (value: number): string => skinWidth(value) + '×' + skinHeight(format.value, value);

const create = () => {
  props.editor.newDocument(format.value, model.value, scale.value, name.value, storage.value);
  skinEditorSettings.lastNew = {format: format.value, model: model.value, scale: scale.value};
  emit('close');
};

onMounted(() => nameInput.value?.focus());
</script>

<template>
  <ModalDialog icon="icon-file-plus" :title="t('pages.skineditor.new.title')" @close="emit('close')">
    <div class="flex flex-col gap-1">
      <span class="zyn-subtitle">{{ t('pages.skineditor.new.name') }}</span>
      <input ref="nameInput" v-model="name" class="zyn-input" spellcheck="false" maxlength="64" :placeholder="t('pages.skineditor.document.untitled')" @keydown.enter="create">
    </div>
    <div class="flex flex-col gap-1">
      <span class="zyn-subtitle">{{ t('pages.skineditor.convert.format') }}</span>
      <div class="zyn-segmented">
        <button class="grow" :class="{'active': format === 'modern'}" @click="format = 'modern'">64×64 (1.8+)</button>
        <button class="grow" :class="{'active': format === 'legacy'}" @click="format = 'legacy'">64×32 ({{ t('pages.skineditor.convert.legacy') }})</button>
      </div>
    </div>
    <div class="flex flex-col gap-1">
      <span class="zyn-subtitle">{{ t('pages.skineditor.convert.resolution') }}</span>
      <select class="zyn-select" v-model.number="scale">
        <option v-for="value in scales" :key="value" :value="value">{{ sizeLabel(value) }}</option>
      </select>
    </div>
    <div class="flex flex-col gap-1">
      <span class="zyn-subtitle">{{ t('pages.skineditor.convert.model') }}</span>
      <div class="zyn-segmented">
        <button class="grow" :class="{'active': model === 'classic'}" @click="model = 'classic'">{{ t('pages.skineditor.model.classic') }}</button>
        <button class="grow" :class="{'active': model === 'slim'}" @click="model = 'slim'">{{ t('pages.skineditor.model.slim') }}</button>
      </div>
    </div>
    <div v-if="hasStorageChoice" class="flex flex-col gap-1">
      <span class="zyn-subtitle">{{ t('pages.skineditor.storage.title') }}</span>
      <div class="zyn-segmented">
        <button class="grow" :class="{'active': storage === 'nex'}" @click="storage = 'nex'">{{ t('pages.skineditor.storage.nex') }}</button>
        <button class="grow" :class="{'active': storage === 'custom'}" @click="storage = 'custom'">{{ t('pages.skineditor.storage.custom') }}</button>
      </div>
      <p class="text-xs opacity-60">{{ t('pages.skineditor.storage.' + storage + 'Hint') }}</p>
    </div>

    <template #footer>
      <button class="zyn-btn compact darker" @click="emit('close')">{{ t('pages.skineditor.dialog.cancel') }}</button>
      <button class="zyn-btn compact accent" @click="create">{{ t('pages.skineditor.new.create') }}</button>
    </template>
  </ModalDialog>
</template>

<script setup lang="ts">
import {computed, ref} from "vue";
import {useI18n} from "vue-i18n";
import type {SkinEditor, SkinFormat, SkinModel, SkinStorageMode} from "../../assets/zyneon/scripts/skineditor";
import {hasNativeSkinLibrary, MAX_SKIN_SCALE, skinHeight, skinWidth} from "../../assets/zyneon/scripts/skineditor";
import ModalDialog from "../shared/desktopelements/ModalDialog.vue";

const props = defineProps<{
  /** The editor whose open skin is changed. */
  editor: SkinEditor
}>();
const emit = defineEmits<{ (event: 'close'): void }>();
const {t} = useI18n();

const name = ref<string>(props.editor.doc.name);
const format = ref<SkinFormat>(props.editor.doc.format);
const model = ref<SkinModel>(props.editor.doc.model);
const scale = ref<number>(props.editor.doc.scale);
const storage = ref<SkinStorageMode>(props.editor.storage);
const scales = Array.from({length: MAX_SKIN_SCALE}, (_, index) => index + 1);
const hasStorageChoice = hasNativeSkinLibrary();

const sizeLabel = (value: number): string => skinWidth(value) + '×' + skinHeight(format.value, value);

const lossy = computed(() => (props.editor.doc.format === 'modern' && format.value === 'legacy') || (props.editor.doc.model === 'classic' && model.value === 'slim'));
const lossyResolution = computed(() => scale.value < props.editor.doc.scale);
const moves = computed(() => storage.value !== props.editor.storage && !!props.editor.filePath);

const apply = () => {
  props.editor.applyProject(name.value, format.value, model.value, scale.value, storage.value);
  emit('close');
};
</script>

<template>
  <ModalDialog icon="icon-sliders-horizontal" :title="t('pages.skineditor.project.title')" @close="emit('close')">
    <div class="flex flex-col gap-1">
      <span class="zyn-subtitle">{{ t('pages.skineditor.new.name') }}</span>
      <input v-model="name" class="zyn-input" spellcheck="false" maxlength="64" @keydown.enter="apply">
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
      <p v-if="moves" class="text-sm zyn-text-warning flex gap-2"><i class="icon-triangle-alert"></i>{{ t('pages.skineditor.storage.moveHint') }}</p>
    </div>

    <p v-if="lossy" class="text-sm zyn-text-warning flex gap-2"><i class="icon-triangle-alert"></i>{{ t('pages.skineditor.convert.lossy') }}</p>
    <p v-if="lossyResolution" class="text-sm zyn-text-warning flex gap-2"><i class="icon-triangle-alert"></i>{{ t('pages.skineditor.convert.lossyResolution') }}</p>
    <p class="text-xs opacity-60">{{ t('pages.skineditor.convert.undoHint') }}</p>

    <template #footer>
      <button class="zyn-btn compact darker" @click="emit('close')">{{ t('pages.skineditor.dialog.cancel') }}</button>
      <button class="zyn-btn compact accent" @click="apply">{{ t('pages.skineditor.project.apply') }}</button>
    </template>
  </ModalDialog>
</template>

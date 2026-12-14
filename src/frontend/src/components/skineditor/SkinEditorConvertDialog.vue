<script setup lang="ts">
import {computed, ref} from "vue";
import {useI18n} from "vue-i18n";
import type {SkinEditor} from "../../assets/zyneon/scripts/skineditor";
import type {SkinFormat, SkinModel} from "../../assets/zyneon/scripts/skineditor";
import {MAX_SKIN_SCALE, skinHeight, skinWidth} from "../../assets/zyneon/scripts/skineditor";
import ModalDialog from "../shared/desktopelements/ModalDialog.vue";

const props = defineProps<{
  /** The editor whose state is shown and changed. */
  editor: SkinEditor
}>();
const emit = defineEmits<{ (event: 'close'): void }>();
const {t} = useI18n();

const format = ref<SkinFormat>(props.editor.doc.format === 'legacy' ? 'modern' : props.editor.doc.format);
const model = ref<SkinModel>(props.editor.doc.model);

const scale = ref<number>(props.editor.doc.scale);
const scales = Array.from({length: MAX_SKIN_SCALE}, (_, index) => index + 1);

const sizeLabel = (value: number, skinFormat: SkinFormat): string => skinWidth(value) + '×' + skinHeight(skinFormat, value);

const unchanged = computed(() => format.value === props.editor.doc.format && model.value === props.editor.doc.model && scale.value === props.editor.doc.scale);
const lossy = computed(() => (props.editor.doc.format === 'modern' && format.value === 'legacy') || (props.editor.doc.model === 'classic' && model.value === 'slim'));
const lossyResolution = computed(() => scale.value < props.editor.doc.scale);

const apply = () => {
  props.editor.convert(format.value, model.value, scale.value);
  emit('close');
};
</script>

<template>
  <ModalDialog icon="icon-refresh-cw" :title="t('pages.skineditor.convert.title')" @close="emit('close')">
    <p class="text-sm opacity-80">{{ t('pages.skineditor.convert.description') }}</p>
    <p class="text-sm">
      {{ t('pages.skineditor.convert.current') }}:
      <strong class="zyn-foreground-alt">{{ sizeLabel(editor.doc.scale, editor.doc.format) }}, {{ t('pages.skineditor.model.' + editor.doc.model) }}</strong>
    </p>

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
        <option v-for="value in scales" :key="value" :value="value">{{ sizeLabel(value, format) }}</option>
      </select>
    </div>
    <div class="flex flex-col gap-1">
      <span class="zyn-subtitle">{{ t('pages.skineditor.convert.model') }}</span>
      <div class="zyn-segmented">
        <button class="grow" :class="{'active': model === 'classic'}" @click="model = 'classic'">{{ t('pages.skineditor.model.classic') }}</button>
        <button class="grow" :class="{'active': model === 'slim'}" @click="model = 'slim'">{{ t('pages.skineditor.model.slim') }}</button>
      </div>
    </div>

    <p v-if="lossy" class="text-sm zyn-text-warning flex gap-2"><i class="icon-triangle-alert"></i>{{ t('pages.skineditor.convert.lossy') }}</p>
    <p v-if="lossyResolution" class="text-sm zyn-text-warning flex gap-2"><i class="icon-triangle-alert"></i>{{ t('pages.skineditor.convert.lossyResolution') }}</p>
    <p class="text-xs opacity-60">{{ t('pages.skineditor.convert.undoHint') }}</p>

    <template #footer>
      <button class="zyn-btn compact darker" @click="emit('close')">{{ t('pages.skineditor.dialog.cancel') }}</button>
      <button class="zyn-btn compact accent" :class="{'disabled': unchanged}" :disabled="unchanged" @click="apply">{{ t('pages.skineditor.convert.apply') }}</button>
    </template>
  </ModalDialog>
</template>

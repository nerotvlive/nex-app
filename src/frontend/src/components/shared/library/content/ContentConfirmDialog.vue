<script setup lang="ts">
import {useI18n} from "vue-i18n";
import ModalDialog from "../../desktopelements/ModalDialog.vue";

defineProps<{
  /** The title of the dialog. */
  title: string;
  /** What is asked. */
  message: string;
  /** The label of the confirming button. */
  confirm: string;
}>();

const emit = defineEmits<{
  /** The dialog was closed without confirming. */
  close: [];
  /** The user confirmed. */
  confirm: [];
}>();

const {t} = useI18n();
</script>

<template>
  <ModalDialog icon="bi bi-exclamation-triangle" :title="title" :draggable="false" close-on-backdrop fixed @close="emit('close')">
    <p class="py-2">{{ message }}</p>
    <template #footer>
      <div class="flex justify-end gap-2 w-full">
        <button type="button" class="zyn-btn compact darker" @click="emit('close')">{{ t('pages.library.instance.content.cancel') }}</button>
        <button type="button" class="zyn-btn compact danger" @click="emit('confirm')"><i class="bi bi-trash3"></i>{{ confirm }}</button>
      </div>
    </template>
  </ModalDialog>
</template>
